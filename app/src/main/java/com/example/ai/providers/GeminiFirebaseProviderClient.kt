package com.example.ai.providers

import android.os.Build
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

/**
 * Wraps LibreDraw's existing Firebase AI Logic Gemini integration (`gemini-4-hydrogen` primary
 * with `gemini-3.5-flash-lite` internal fallback) into the unified [AiProviderClient] contract
 * so [AiProviderRouter] preserves Gemini as primary and cleanly fails over to Groq when needed.
 */
class GeminiFirebaseProviderClient(
    private val planResponseSchema: Schema
) : AiProviderClient {

    override val providerId: AiProviderId = AiProviderId.GEMINI
    override val supportsVision: Boolean = true
    override val supportsStreaming: Boolean = true

    private fun buildConfig(level: ThinkingLevel, jsonMode: Boolean, maxTokens: Int) = generationConfig {
        if (jsonMode) {
            responseMimeType = "application/json"
            responseSchema = planResponseSchema
        }
        maxOutputTokens = maxTokens.coerceIn(512, 8192)
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryJsonModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(ThinkingLevel.LOW, jsonMode = true, maxTokens = 8192)
        )
    }

    private val fallbackJsonModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildConfig(ThinkingLevel.MINIMAL, jsonMode = true, maxTokens = 8192)
        )
    }

    private val primaryTextModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(ThinkingLevel.LOW, jsonMode = false, maxTokens = 4096)
        )
    }

    override suspend fun send(request: AiProviderRequest, config: AiProviderConfig): AiProviderResponse {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            throw AiProviderException(
                providerId = providerId,
                kind = AiProviderErrorKind.NETWORK,
                message = "Gemini AI requires an Android device with network access."
            )
        }
        val combinedPrompt = if (request.systemInstruction.isNotBlank() && !request.jsonMode) {
            "${request.systemInstruction}\n\n${request.prompt}"
        } else {
            request.prompt
        }
        val inputContent = content {
            request.attachedImage?.let { image(it) }
            text(combinedPrompt)
        }

        val (text, modelUsed) = if (request.jsonMode) {
            invokeWithInternalFallback(inputContent, request.onPartialText)
        } else {
            val out = streamOnce(primaryTextModel, inputContent, request.onPartialText, PRIMARY_TIMEOUT_MS)
            out to PRIMARY_MODEL
        }

        if (text.isBlank()) {
            throw AiProviderException(
                providerId = providerId,
                kind = AiProviderErrorKind.EMPTY_RESPONSE,
                message = "Gemini returned an empty response."
            )
        }
        return AiProviderResponse(
            providerId = providerId,
            modelUsed = modelUsed,
            text = text
        )
    }

    override suspend fun listModels(config: AiProviderConfig): Result<List<String>> =
        Result.success(listOf(PRIMARY_MODEL, FALLBACK_MODEL))

    override suspend fun testConnection(config: AiProviderConfig): Result<String> = runCatching {
        val resp = send(
            request = AiProviderRequest(prompt = "Reply with OK.", jsonMode = false, maxTokens = 64),
            config = config
        )
        "Gemini reachable via ${resp.modelUsed}: ${resp.text.take(40)}"
    }

    private suspend fun invokeWithInternalFallback(
        inputContent: Content,
        onPartial: ((String) -> Unit)?
    ): Pair<String, String> {
        try {
            return streamOnce(primaryJsonModel, inputContent, onPartial, PRIMARY_TIMEOUT_MS) to PRIMARY_MODEL
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val mapped = mapGeminiException(e)
            if (!mapped.kind.shouldFallback) throw mapped
            Log.w(TAG, "Primary Gemini model transient failure; trying $FALLBACK_MODEL", e)
        }
        return try {
            streamOnce(fallbackJsonModel, inputContent, onPartial, FALLBACK_TIMEOUT_MS) to FALLBACK_MODEL
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            throw mapGeminiException(e)
        }
    }

    private suspend fun streamOnce(
        model: GenerativeModel,
        inputContent: Content,
        onPartial: ((String) -> Unit)?,
        timeoutMs: Long
    ): String = withTimeout(timeoutMs) {
        val buffer = StringBuilder()
        model.generateContentStream(inputContent).collect { chunk ->
            currentCoroutineContext().ensureActive()
            chunk.text?.let {
                buffer.append(it)
                onPartial?.invoke(it)
            }
        }
        buffer.toString()
    }

    private fun mapGeminiException(e: Exception): AiProviderException {
        if (e is AiProviderException) return e
        val msg = e.message.orEmpty()
        val lower = msg.lowercase()
        val kind = when {
            e is TimeoutCancellationException || e is RequestTimeoutException -> AiProviderErrorKind.TIMEOUT
            e is QuotaExceededException || "429" in lower || "quota" in lower || "resource_exhausted" in lower ->
                AiProviderErrorKind.RATE_LIMIT_429
            e is ServerException -> when {
                "app check" in lower || "401" in lower || "403" in lower -> AiProviderErrorKind.AUTH_FAILURE
                "400" in lower -> AiProviderErrorKind.INVALID_REQUEST
                else -> AiProviderErrorKind.SERVER_ERROR
            }
            "unable to resolve host" in lower || "failed to connect" in lower || "network" in lower ->
                AiProviderErrorKind.NETWORK
            else -> AiProviderErrorKind.SERVER_ERROR
        }
        return AiProviderException(providerId, kind, msg.ifBlank { e.javaClass.simpleName }, cause = e)
    }

    companion object {
        private const val TAG = "GeminiProviderClient"
        const val PRIMARY_MODEL = "gemini-4-hydrogen"
        const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
    }
}
