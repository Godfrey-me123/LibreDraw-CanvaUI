package com.example.ai.providers

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persists non-secret AI provider configurations (enabled state, priority order, selected model,
 * endpoint, consent flag, and preferred active provider override). API keys are stored strictly
 * in [EncryptedKeyStore] and never written into this JSON file.
 */
class AiProviderConfigManager(
    private val configFile: File,
    val keyStore: EncryptedKeyStore
) {
    private val lock = Any()

    init {
        configFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
    }

    fun getAllConfigs(): List<AiProviderConfig> = synchronized(lock) {
        val saved = loadRawMapUnlocked()
        AiProviderId.entries.map { id ->
            saved[id] ?: defaultConfigFor(id)
        }.sortedBy { it.priority }
    }

    fun getConfig(id: AiProviderId): AiProviderConfig = synchronized(lock) {
        loadRawMapUnlocked()[id] ?: defaultConfigFor(id)
    }

    fun updateConfig(config: AiProviderConfig) = synchronized(lock) {
        val map = loadRawMapUnlocked().toMutableMap()
        map[config.id] = config
        saveRawMapUnlocked(map, loadPreferredOverrideUnlocked())
    }

    fun getPreferredChatProvider(): AiProviderId? = synchronized(lock) {
        loadPreferredOverrideUnlocked()
    }

    fun setPreferredChatProvider(id: AiProviderId?) = synchronized(lock) {
        val valid = id?.takeIf { it.isActiveChatProvider }
        saveRawMapUnlocked(loadRawMapUnlocked(), valid)
    }

    fun isProviderReadyToUse(config: AiProviderConfig): Boolean {
        if (!config.enabled) return false
        return when (config.id.supportTier) {
            AiProviderSupportTier.CONFIG_ONLY -> false
            AiProviderSupportTier.ACTIVE_PRIMARY -> true
            AiProviderSupportTier.ACTIVE_SECONDARY -> keyStore.hasKey(config.id)
            AiProviderSupportTier.ACTIVE_BG_REMOVAL -> true
        }
    }

    private fun defaultConfigFor(id: AiProviderId): AiProviderConfig = when (id) {
        AiProviderId.GEMINI -> AiProviderConfig(
            id = id,
            enabled = true,
            priority = 0,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "gemini-4-hydrogen",
            availableModels = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite")
        )
        AiProviderId.GROQ -> AiProviderConfig(
            id = id,
            enabled = false,
            priority = 1,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "",
            availableModels = listOf(
                "llama-3.3-70b-versatile",
                "llama-3.1-8b-instant",
                "mixtral-8x7b-32768"
            )
        )
        AiProviderId.BGNINJA -> AiProviderConfig(
            id = id,
            enabled = true,
            priority = 2,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "bgninja-remove-bg",
            availableModels = emptyList(),
            userConsentGranted = false // Requires explicit user approval before uploading images
        )
        AiProviderId.XAI_GROK -> AiProviderConfig(
            id = id,
            enabled = false,
            priority = 3,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "grok-2-1212",
            availableModels = listOf("grok-2-1212", "grok-beta")
        )
        AiProviderId.OPENROUTER -> AiProviderConfig(
            id = id,
            enabled = false,
            priority = 4,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "anthropic/claude-3.5-sonnet",
            availableModels = listOf("anthropic/claude-3.5-sonnet", "openai/gpt-4o", "deepseek/deepseek-chat")
        )
        AiProviderId.OPENAI -> AiProviderConfig(
            id = id,
            enabled = false,
            priority = 5,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "gpt-4o",
            availableModels = listOf("gpt-4o", "gpt-4o-mini", "gpt-4-turbo")
        )
        AiProviderId.ANTHROPIC -> AiProviderConfig(
            id = id,
            enabled = false,
            priority = 6,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "claude-3-5-sonnet-20241022",
            availableModels = listOf("claude-3-5-sonnet-20241022", "claude-3-5-haiku-20241031", "claude-3-opus-20240229")
        )
        AiProviderId.HUGGINGFACE -> AiProviderConfig(
            id = id,
            enabled = false,
            priority = 7,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "meta-llama/Llama-3.3-70B-Instruct",
            availableModels = listOf("meta-llama/Llama-3.3-70B-Instruct", "mistralai/Mistral-7B-Instruct-v0.3")
        )
        else -> AiProviderConfig(
            id = id,
            enabled = false,
            priority = 10 + id.ordinal,
            endpointUrl = id.defaultEndpoint,
            selectedModel = "",
            availableModels = emptyList()
        )
    }

    private fun loadPreferredOverrideUnlocked(): AiProviderId? {
        if (!configFile.exists()) return null
        return runCatching {
            val root = JSONObject(configFile.readText(Charsets.UTF_8))
            val name = root.optString("preferredChatProvider", "")
            AiProviderId.entries.firstOrNull { it.name == name && it.isActiveChatProvider }
        }.getOrNull()
    }

    private fun loadRawMapUnlocked(): Map<AiProviderId, AiProviderConfig> {
        if (!configFile.exists()) return emptyMap()
        return runCatching {
            val root = JSONObject(configFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("providers") ?: return@runCatching emptyMap()
            val out = mutableMapOf<AiProviderId, AiProviderConfig>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = AiProviderId.entries.firstOrNull { it.name == o.optString("id") } ?: continue
                val modelsArr = o.optJSONArray("availableModels") ?: JSONArray()
                val models = (0 until modelsArr.length()).map { modelsArr.optString(it) }.filter { it.isNotBlank() }
                val defaults = defaultConfigFor(id)
                out[id] = AiProviderConfig(
                    id = id,
                    enabled = o.optBoolean("enabled", defaults.enabled),
                    priority = o.optInt("priority", defaults.priority),
                    endpointUrl = o.optString("endpointUrl", defaults.endpointUrl).ifBlank { defaults.endpointUrl },
                    selectedModel = o.optString("selectedModel", defaults.selectedModel),
                    availableModels = models.ifEmpty { defaults.availableModels },
                    userConsentGranted = o.optBoolean("userConsentGranted", defaults.userConsentGranted)
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun saveRawMapUnlocked(map: Map<AiProviderId, AiProviderConfig>, preferred: AiProviderId?) {
        val arr = JSONArray()
        for (id in AiProviderId.entries) {
            val cfg = map[id] ?: defaultConfigFor(id)
            arr.put(JSONObject().apply {
                put("id", cfg.id.name)
                put("enabled", cfg.enabled)
                put("priority", cfg.priority)
                put("endpointUrl", cfg.endpointUrl)
                put("selectedModel", cfg.selectedModel)
                put("availableModels", JSONArray(cfg.availableModels))
                put("userConsentGranted", cfg.userConsentGranted)
            })
        }
        val root = JSONObject().apply {
            put("preferredChatProvider", preferred?.name.orEmpty())
            put("providers", arr)
        }
        runCatching {
            val tmp = File(configFile.parentFile, "${configFile.name}.tmp")
            tmp.writeText(root.toString(2), Charsets.UTF_8)
            if (configFile.exists()) configFile.delete()
            if (!tmp.renameTo(configFile)) {
                configFile.writeText(root.toString(2), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
