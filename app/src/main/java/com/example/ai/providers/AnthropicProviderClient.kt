package com.example.ai.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Active Anthropic Claude Messages API client (`https://api.anthropic.com/v1`).
 * - Enforces HTTPS, `x-api-key`, `anthropic-version: 2023-06-01`, and secure error redaction.
 */
class AnthropicProviderClient(
    override val providerId: AiProviderId = AiProviderId.ANTHROPIC,
    private val keyStore: EncryptedKeyStore,
    private val client: OkHttpClient = OpenAiCompatibleProviderClient.defaultHttpClient()
) : AiProviderClient {

    override val supportsVision: Boolean = false
    override val supportsStreaming: Boolean = false

    override suspend fun send(request: AiProviderRequest, config: AiProviderConfig): AiProviderResponse =
        withContext(Dispatchers.IO) {
            val apiKey = keyStore.getKey(providerId)?.takeIf { it.isNotBlank() }
                ?: throw AiProviderException(
                    providerId,
                    AiProviderErrorKind.NOT_CONFIGURED,
                    "No API key saved for Anthropic Claude. Add one in Settings → AI Agents & Providers."
                )

            val base = validateHttpsBaseUrl(config.endpointUrl)
            val model = config.selectedModel.trim().ifBlank {
                config.availableModels.firstOrNull().orEmpty().ifBlank { "claude-3-5-sonnet-20241022" }
            }

            val bodyJson = JSONObject().apply {
                put("model", model)
                put("max_tokens", request.maxTokens.coerceIn(128, 8192))
                put("temperature", request.temperature.coerceIn(0.01f, 1.0f).toDouble())
                if (request.systemInstruction.isNotBlank()) {
                    put("system", request.systemInstruction)
                }
                val messages = JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", request.prompt)
                    })
                }
                put("messages", messages)
            }

            val httpReq = Request.Builder()
                .url("$base/messages")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            try {
                client.newCall(httpReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errSnippet = resp.body?.string().orEmpty().take(280)
                        throw mapHttpError(resp.code, errSnippet, resp.header("Retry-After")?.toLongOrNull())
                    }
                    val fullBody = resp.body?.string().orEmpty()
                    val root = JSONObject(fullBody)
                    val contentArr = root.optJSONArray("content")
                    val text = StringBuilder()
                    if (contentArr != null) {
                        for (i in 0 until contentArr.length()) {
                            val part = contentArr.optJSONObject(i)
                            if (part?.optString("type") == "text") {
                                text.append(part.optString("text"))
                            }
                        }
                    }
                    val assembled = text.toString().ifBlank {
                        root.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()
                    }
                    if (assembled.isBlank()) {
                        throw AiProviderException(providerId, AiProviderErrorKind.EMPTY_RESPONSE, "Anthropic returned an empty response.")
                    }
                    AiProviderResponse(
                        providerId = providerId,
                        modelUsed = model,
                        text = assembled
                    )
                }
            } catch (e: AiProviderException) {
                throw e
            } catch (e: SocketTimeoutException) {
                throw AiProviderException(providerId, AiProviderErrorKind.TIMEOUT, "Anthropic request timed out.", cause = e)
            } catch (e: IOException) {
                throw AiProviderException(providerId, AiProviderErrorKind.NETWORK, "Network error reaching Anthropic: ${e.message}", cause = e)
            } catch (e: Exception) {
                throw AiProviderException(providerId, AiProviderErrorKind.INVALID_STRUCTURED_RESPONSE, "Failed parsing Anthropic response: ${e.message}", cause = e)
            }
        }

    override suspend fun listModels(config: AiProviderConfig): Result<List<String>> = Result.success(
        listOf(
            "claude-3-5-sonnet-20241022",
            "claude-3-5-haiku-20241031",
            "claude-3-opus-20240229",
            "claude-3-sonnet-20240229"
        )
    )

    override suspend fun testConnection(config: AiProviderConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = keyStore.getKey(providerId)?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Save an API key for Anthropic Claude first.")
            val base = validateHttpsBaseUrl(config.endpointUrl)
            val bodyJson = JSONObject().apply {
                put("model", "claude-3-5-haiku-20241031")
                put("max_tokens", 10)
                val messages = JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", "ping")
                    })
                }
                put("messages", messages)
            }
            val req = Request.Builder()
                .url("$base/messages")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw mapHttpError(resp.code, resp.body?.string().orEmpty().take(200), null)
                }
                "Connected to Anthropic Claude successfully."
            }
        }
    }

    private fun mapHttpError(code: Int, snippet: String, retryAfterSec: Long?): AiProviderException {
        val cleanSnippet = snippet.replace(Regex("sk-ant-[A-Za-z0-9_\\-]+"), "[redacted]")
        val kind = when (code) {
            401, 403 -> AiProviderErrorKind.AUTH_FAILURE
            404 -> AiProviderErrorKind.UNSUPPORTED_MODEL
            429 -> AiProviderErrorKind.RATE_LIMIT_429
            400, 422 -> AiProviderErrorKind.INVALID_REQUEST
            in 500..599 -> AiProviderErrorKind.SERVER_ERROR
            else -> AiProviderErrorKind.SERVER_ERROR
        }
        return AiProviderException(
            providerId = providerId,
            kind = kind,
            message = "Anthropic Claude HTTP $code (${kind.label}): ${cleanSnippet.take(160)}",
            retryAfterSeconds = retryAfterSec
        )
    }

    private fun validateHttpsBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val url = URL(trimmed)
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw AiProviderException(providerId, AiProviderErrorKind.INVALID_REQUEST, "Only HTTPS provider endpoints permitted.")
        }
        val host = url.host.lowercase()
        if (host != "api.anthropic.com") {
            throw AiProviderException(providerId, AiProviderErrorKind.INVALID_REQUEST, "Anthropic host '$host' not allowed.")
        }
        return trimmed
    }
}
