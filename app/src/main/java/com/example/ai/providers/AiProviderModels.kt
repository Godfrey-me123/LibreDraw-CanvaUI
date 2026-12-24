package com.example.ai.providers

import android.graphics.Bitmap

enum class AiProviderId(
    val displayName: String,
    val defaultEndpoint: String,
    val requiresApiKey: Boolean,
    val supportTier: AiProviderSupportTier,
    val description: String,
    val docsUrl: String
) {
    GEMINI(
        displayName = "Gemini (Primary)",
        defaultEndpoint = "Firebase AI Logic (built-in)",
        requiresApiKey = false,
        supportTier = AiProviderSupportTier.ACTIVE_PRIMARY,
        description = "Existing Firebase AI Logic multimodal integration with streaming and vision.",
        docsUrl = "https://firebase.google.com/docs/ai-logic"
    ),
    GROQ(
        displayName = "Groq",
        defaultEndpoint = "https://api.groq.com/openai/v1",
        requiresApiKey = true,
        supportTier = AiProviderSupportTier.ACTIVE_SECONDARY,
        description = "Fast OpenAI-compatible inference for chat, coding, and structured JSON planning.",
        docsUrl = "https://console.groq.com/docs/openai"
    ),
    BGNINJA(
        displayName = "BGNinja",
        defaultEndpoint = "https://bgninja.com/api/remove",
        requiresApiKey = false,
        supportTier = AiProviderSupportTier.ACTIVE_BG_REMOVAL,
        description = "No-key background removal API returning transparent PNG (requires attribution & consent).",
        docsUrl = "https://bgninja.com/api.html"
    ),
    XAI_GROK(
        displayName = "xAI Grok",
        defaultEndpoint = "https://api.x.ai/v1",
        requiresApiKey = true,
        supportTier = AiProviderSupportTier.ACTIVE_SECONDARY,
        description = "xAI Grok OpenAI-compatible inference API with secure key storage and automatic failover.",
        docsUrl = "https://docs.x.ai/docs/overview"
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultEndpoint = "https://openrouter.ai/api/v1",
        requiresApiKey = true,
        supportTier = AiProviderSupportTier.ACTIVE_SECONDARY,
        description = "OpenRouter multi-model gateway supporting top frontier models with automatic routing failover.",
        docsUrl = "https://openrouter.ai/docs"
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultEndpoint = "https://api.openai.com/v1",
        requiresApiKey = true,
        supportTier = AiProviderSupportTier.ACTIVE_SECONDARY,
        description = "OpenAI GPT-4o and GPT-4o-mini chat inference with encrypted key storage and failover.",
        docsUrl = "https://platform.openai.com/docs"
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        defaultEndpoint = "https://api.anthropic.com/v1",
        requiresApiKey = true,
        supportTier = AiProviderSupportTier.ACTIVE_SECONDARY,
        description = "Anthropic Claude 3.5 Sonnet / Haiku messages API integration with secure key and failover.",
        docsUrl = "https://docs.anthropic.com"
    ),
    HUGGINGFACE(
        displayName = "Hugging Face",
        defaultEndpoint = "https://api-inference.huggingface.co/v1",
        requiresApiKey = true,
        supportTier = AiProviderSupportTier.ACTIVE_SECONDARY,
        description = "Hugging Face OpenAI-compatible serverless inference API with automatic routing fallback.",
        docsUrl = "https://huggingface.co/docs/api-inference"
    );

    val isActiveChatProvider: Boolean
        get() = supportTier == AiProviderSupportTier.ACTIVE_PRIMARY ||
            supportTier == AiProviderSupportTier.ACTIVE_SECONDARY
}

enum class AiProviderSupportTier(val badge: String) {
    ACTIVE_PRIMARY("Primary • Active"),
    ACTIVE_SECONDARY("Secondary • Active"),
    ACTIVE_BG_REMOVAL("Service • Active (No Key)"),
    CONFIG_ONLY("Config Only — Not Active")
}

enum class AiProviderErrorKind(val label: String, val shouldFallback: Boolean) {
    TIMEOUT("Connection timeout", true),
    NETWORK("Network failure", true),
    RATE_LIMIT_429("Rate limit (HTTP 429)", true),
    SERVER_ERROR("Provider server error", true),
    AUTH_FAILURE("Authentication failure", true),
    UNSUPPORTED_MODEL("Unsupported model", true),
    EMPTY_RESPONSE("Empty response", true),
    INVALID_STRUCTURED_RESPONSE("Invalid structured response", true),
    INVALID_REQUEST("Invalid request", false),
    TOOL_EXECUTION_FAILURE("Tool execution failure", false),
    NOT_CONFIGURED("Not configured", true),
    CONFIG_ONLY("Configuration-only provider", false),
    CANCELLED("Request cancelled", false)
}

class AiProviderException(
    val providerId: AiProviderId,
    val kind: AiProviderErrorKind,
    override val message: String,
    val retryAfterSeconds: Long? = null,
    cause: Throwable? = null
) : RuntimeException(message, cause)

data class AiProviderConfig(
    val id: AiProviderId,
    val enabled: Boolean,
    val priority: Int,
    val endpointUrl: String = id.defaultEndpoint,
    val selectedModel: String = "",
    val availableModels: List<String> = emptyList(),
    val userConsentGranted: Boolean = false
)

enum class ProviderConnectionState(val label: String) {
    READY("Ready"),
    DEGRADED_COOLDOWN("Cooldown"),
    ERROR("Error"),
    DISABLED("Disabled"),
    NOT_CONFIGURED("Key Needed"),
    CONFIG_ONLY("Config Only")
}

data class AiProviderHealth(
    val id: AiProviderId,
    val state: ProviderConnectionState,
    val lastSuccessMs: Long? = null,
    val lastErrorMessage: String? = null,
    val lastErrorKind: AiProviderErrorKind? = null,
    val cooldownUntilMs: Long = 0L,
    val rateLimitStatus: String? = null,
    val consecutiveFailures: Int = 0
)

data class AiProviderRequest(
    val prompt: String,
    val systemInstruction: String = "",
    val jsonMode: Boolean = false,
    val attachedImage: Bitmap? = null,
    val maxTokens: Int = 4096,
    val temperature: Float = 0.4f,
    val onPartialText: ((String) -> Unit)? = null
)

data class AiProviderResponse(
    val providerId: AiProviderId,
    val modelUsed: String,
    val text: String,
    val usedFallback: Boolean = false,
    val usageSummary: String? = null
)

/**
 * Shared contract implemented by every active chat AI provider so the central
 * [AiProviderRouter] handles routing, retries, cooldowns, and failover uniformly.
 */
interface AiProviderClient {
    val providerId: AiProviderId
    val supportsVision: Boolean
    val supportsStreaming: Boolean
    suspend fun send(request: AiProviderRequest, config: AiProviderConfig): AiProviderResponse
    suspend fun listModels(config: AiProviderConfig): Result<List<String>> = Result.success(config.availableModels)
    suspend fun testConnection(config: AiProviderConfig): Result<String>
}
