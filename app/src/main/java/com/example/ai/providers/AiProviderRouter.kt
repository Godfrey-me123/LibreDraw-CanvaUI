package com.example.ai.providers

import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * Central AI Provider Router connecting Gemini (primary, existing Firebase AI Logic)
 * with Groq (secondary) and any future active providers.
 * - Bounded retries + per-provider cooldowns (never loops forever).
 * - Automatic failover on timeout, network, HTTP 429, server errors, auth failure,
 *   empty response, or invalid structured response.
 * - Automatically recovers once a provider's cooldown window expires.
 * - Does NOT switch providers for valid responses that simply ask for clarification.
 */
class AiProviderRouter(
    private val configManager: AiProviderConfigManager,
    clients: List<AiProviderClient>,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val clientMap = clients.associateBy { it.providerId }
    private val healthMap = ConcurrentHashMap<AiProviderId, AiProviderHealth>()

    @Volatile
    var lastActiveProvider: AiProviderId? = null
        private set

    @Volatile
    var lastFallbackProvider: AiProviderId? = null
        private set

    fun getHealthSnapshot(): List<AiProviderHealth> {
        val now = clockMs()
        return configManager.getAllConfigs().map { cfg ->
            val current = healthMap[cfg.id]
            val state = when {
                cfg.id.supportTier == AiProviderSupportTier.CONFIG_ONLY -> ProviderConnectionState.CONFIG_ONLY
                !cfg.enabled -> ProviderConnectionState.DISABLED
                cfg.id.requiresApiKey && !configManager.keyStore.hasKey(cfg.id) -> ProviderConnectionState.NOT_CONFIGURED
                current != null && current.cooldownUntilMs > now -> ProviderConnectionState.DEGRADED_COOLDOWN
                current != null && current.lastErrorKind != null && current.lastSuccessMs == null -> ProviderConnectionState.ERROR
                else -> ProviderConnectionState.READY
            }
            (current ?: AiProviderHealth(id = cfg.id, state = state)).copy(state = state)
        }
    }

    fun resetProviderCooldown(providerId: AiProviderId) {
        val prev = healthMap[providerId]
        if (prev != null) {
            healthMap[providerId] = prev.copy(cooldownUntilMs = 0L, consecutiveFailures = 0)
        }
    }

    suspend fun routeRequest(
        request: AiProviderRequest,
        overrideProvider: AiProviderId? = configManager.getPreferredChatProvider()
    ): Result<AiProviderResponse> {
        val now = clockMs()
        val orderedCandidates = buildCandidateList(overrideProvider, needsVision = request.attachedImage != null, nowMs = now)
        if (orderedCandidates.isEmpty()) {
            return Result.failure(
                AiProviderException(
                    providerId = overrideProvider ?: AiProviderId.GEMINI,
                    kind = AiProviderErrorKind.NOT_CONFIGURED,
                    message = "No active AI provider is available right now. Check Settings → AI Agents & Providers."
                )
            )
        }

        val errors = mutableListOf<String>()
        var firstProvider: AiProviderId? = null

        for (candidate in orderedCandidates) {
            val client = clientMap[candidate.id] ?: continue
            if (firstProvider == null) firstProvider = candidate.id
            val isFallback = candidate.id != firstProvider
            try {
                val resp = client.send(request, candidate)
                recordSuccess(candidate.id, now)
                lastActiveProvider = candidate.id
                lastFallbackProvider = if (isFallback) candidate.id else null
                return Result.success(resp.copy(usedFallback = isFallback))
            } catch (ce: CancellationException) {
                throw ce
            } catch (pe: AiProviderException) {
                recordFailure(candidate.id, pe.kind, pe.message, pe.retryAfterSeconds, now)
                errors.add("${candidate.id.displayName}: ${pe.message}")
                if (!pe.kind.shouldFallback) {
                    return Result.failure(pe)
                }
            } catch (t: Throwable) {
                val wrapped = AiProviderException(
                    providerId = candidate.id,
                    kind = AiProviderErrorKind.SERVER_ERROR,
                    message = t.message ?: t.javaClass.simpleName,
                    cause = t
                )
                recordFailure(candidate.id, wrapped.kind, wrapped.message, null, now)
                errors.add("${candidate.id.displayName}: ${wrapped.message}")
            }
        }

        return Result.failure(
            AiProviderException(
                providerId = orderedCandidates.last().id,
                kind = AiProviderErrorKind.SERVER_ERROR,
                message = "All eligible AI providers failed:\n" + errors.joinToString("\n")
            )
        )
    }

    suspend fun testProvider(providerId: AiProviderId): Result<String> {
        val cfg = configManager.getConfig(providerId)
        if (providerId.supportTier == AiProviderSupportTier.CONFIG_ONLY) {
            return Result.failure(IllegalStateException("${providerId.displayName} is configuration-only and not yet active."))
        }
        val client = clientMap[providerId]
            ?: return Result.failure(IllegalStateException("No runtime client registered for ${providerId.displayName}."))
        val res = client.testConnection(cfg)
        val now = clockMs()
        if (res.isSuccess) {
            recordSuccess(providerId, now)
        } else {
            val msg = res.exceptionOrNull()?.message ?: "Connection test failed"
            recordFailure(providerId, AiProviderErrorKind.NETWORK, msg, null, now)
        }
        return res
    }

    suspend fun refreshModels(providerId: AiProviderId): Result<List<String>> {
        val cfg = configManager.getConfig(providerId)
        val client = clientMap[providerId]
            ?: return Result.failure(IllegalStateException("Model listing unavailable for ${providerId.displayName}."))
        val res = client.listModels(cfg)
        res.onSuccess { models ->
            val selected = if (cfg.selectedModel in models) cfg.selectedModel else models.first()
            configManager.updateConfig(cfg.copy(availableModels = models, selectedModel = selected))
        }
        return res
    }

    private fun buildCandidateList(
        overrideProvider: AiProviderId?,
        needsVision: Boolean,
        nowMs: Long
    ): List<AiProviderConfig> {
        val eligible = configManager.getAllConfigs()
            .filter { it.id.isActiveChatProvider && configManager.isProviderReadyToUse(it) && clientMap.containsKey(it.id) }
            .sortedWith(compareBy<AiProviderConfig> { if (it.id == overrideProvider) -1 else it.priority })

        // Prefer non-cooled providers first; if all are in cooldown, still allow trying the earliest expiry
        // if an override was explicitly requested.
        val ready = eligible.filter { cfg ->
            val h = healthMap[cfg.id]
            h == null || h.cooldownUntilMs <= nowMs
        }
        val pool = ready.ifEmpty {
            if (overrideProvider != null) eligible.filter { it.id == overrideProvider } else emptyList()
        }
        if (!needsVision) return pool
        val visionCapable = pool.filter { clientMap[it.id]?.supportsVision == true }
        return visionCapable.ifEmpty { pool }
    }

    private fun recordSuccess(id: AiProviderId, nowMs: Long) {
        healthMap[id] = AiProviderHealth(
            id = id,
            state = ProviderConnectionState.READY,
            lastSuccessMs = nowMs,
            lastErrorMessage = null,
            lastErrorKind = null,
            cooldownUntilMs = 0L,
            rateLimitStatus = null,
            consecutiveFailures = 0
        )
    }

    private fun recordFailure(
        id: AiProviderId,
        kind: AiProviderErrorKind,
        message: String,
        retryAfterSec: Long?,
        nowMs: Long
    ) {
        val prev = healthMap[id]
        val failures = (prev?.consecutiveFailures ?: 0) + 1
        val baseCooldownMs = when (kind) {
            AiProviderErrorKind.RATE_LIMIT_429 -> (retryAfterSec?.coerceIn(5, 300) ?: 60L) * 1000L
            AiProviderErrorKind.AUTH_FAILURE -> 5 * 60_000L
            AiProviderErrorKind.TIMEOUT, AiProviderErrorKind.NETWORK, AiProviderErrorKind.SERVER_ERROR ->
                (minOf(failures * 20L, 120L)) * 1000L
            else -> 15_000L
        }
        healthMap[id] = AiProviderHealth(
            id = id,
            state = ProviderConnectionState.DEGRADED_COOLDOWN,
            lastSuccessMs = prev?.lastSuccessMs,
            lastErrorMessage = message.take(240),
            lastErrorKind = kind,
            cooldownUntilMs = nowMs + baseCooldownMs,
            rateLimitStatus = if (kind == AiProviderErrorKind.RATE_LIMIT_429) "Rate limited (${baseCooldownMs / 1000}s cooldown)" else prev?.rateLimitStatus,
            consecutiveFailures = failures
        )
    }
}
