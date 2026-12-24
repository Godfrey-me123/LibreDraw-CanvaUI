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
import java.util.concurrent.TimeUnit

/**
 * Active OpenAI-compatible REST/SSE client (used for Groq at `https://api.groq.com/openai/v1`).
 * - Fetches live model IDs via `GET /models`.
 * - Enforces HTTPS-only connections, `n = 1`, safe non-zero temperature, and no `logprobs`/`name`.
 * - Never prints or exposes API keys in logs or error messages.
 */
class OpenAiCompatibleProviderClient(
    override val providerId: AiProviderId,
    private val keyStore: EncryptedKeyStore,
    private val client: OkHttpClient = defaultHttpClient()
) : AiProviderClient {

    override val supportsVision: Boolean = false
    override val supportsStreaming: Boolean = true

    override suspend fun send(request: AiProviderRequest, config: AiProviderConfig): AiProviderResponse =
        withContext(Dispatchers.IO) {
            val apiKey = keyStore.getKey(providerId)?.takeIf { it.isNotBlank() }
                ?: throw AiProviderException(
                    providerId,
                    AiProviderErrorKind.NOT_CONFIGURED,
                    "No API key saved for ${providerId.displayName}. Add one in Settings → AI Agents & Providers."
                )

            val base = validateHttpsBaseUrl(config.endpointUrl)
            val model = config.selectedModel.trim().ifBlank {
                config.availableModels.firstOrNull().orEmpty()
            }
            if (model.isBlank()) {
                throw AiProviderException(
                    providerId,
                    AiProviderErrorKind.UNSUPPORTED_MODEL,
                    "No model selected for ${providerId.displayName}. Refresh models in Settings → AI Agents & Providers."
                )
            }

            val messages = JSONArray()
            if (request.systemInstruction.isNotBlank()) {
                messages.put(JSONObject().apply {
                    put("role", "system")
                    put("content", request.systemInstruction)
                })
            }
            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", request.prompt)
            })

            val streamWanted = request.onPartialText != null
            val bodyJson = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("n", 1)
                put("temperature", request.temperature.coerceIn(0.01f, 2.0f).toDouble())
                put("max_tokens", request.maxTokens.coerceIn(128, 8192))
                put("stream", streamWanted)
                if (request.jsonMode) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
            }

            val httpReq = Request.Builder()
                .url("$base/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            try {
                client.newCall(httpReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errSnippet = resp.body?.string().orEmpty().take(280)
                        val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                        throw mapHttpError(resp.code, errSnippet, retryAfter)
                    }

                    val rawText = if (streamWanted) {
                        val bodyStream = resp.body?.byteStream()
                            ?: throw AiProviderException(providerId, AiProviderErrorKind.EMPTY_RESPONSE, "Empty stream from ${providerId.displayName}.")
                        val assembled = StringBuilder()
                        bodyStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                            for (line in lines) {
                                val trimmed = line.trim()
                                if (!trimmed.startsWith("data:")) continue
                                val payload = trimmed.removePrefix("data:").trim()
                                if (payload == "[DONE]") break
                                val delta = extractSseDelta(payload)
                                if (delta.isNotEmpty()) {
                                    assembled.append(delta)
                                    request.onPartialText?.invoke(assembled.toString())
                                }
                            }
                        }
                        assembled.toString()
                    } else {
                        val fullBody = resp.body?.string().orEmpty()
                        val root = JSONObject(fullBody)
                        val content = root.optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("message")
                            ?.optString("content")
                            .orEmpty()
                        content
                    }

                    if (rawText.isBlank()) {
                        throw AiProviderException(
                            providerId,
                            AiProviderErrorKind.EMPTY_RESPONSE,
                            "${providerId.displayName} returned an empty response."
                        )
                    }

                    AiProviderResponse(
                        providerId = providerId,
                        modelUsed = model,
                        text = rawText
                    )
                }
            } catch (e: AiProviderException) {
                throw e
            } catch (e: SocketTimeoutException) {
                throw AiProviderException(providerId, AiProviderErrorKind.TIMEOUT, "${providerId.displayName} request timed out.", cause = e)
            } catch (e: IOException) {
                throw AiProviderException(providerId, AiProviderErrorKind.NETWORK, "Network error reaching ${providerId.displayName}: ${e.message}", cause = e)
            } catch (e: Exception) {
                throw AiProviderException(providerId, AiProviderErrorKind.INVALID_STRUCTURED_RESPONSE, "Failed parsing ${providerId.displayName} response: ${e.message}", cause = e)
            }
        }

    override suspend fun listModels(config: AiProviderConfig): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = keyStore.getKey(providerId)?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Save an API key for ${providerId.displayName} first.")
            val base = validateHttpsBaseUrl(config.endpointUrl)
            val req = Request.Builder()
                .url("$base/models")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw mapHttpError(resp.code, resp.body?.string().orEmpty().take(200), resp.header("Retry-After")?.toLongOrNull())
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("data") ?: JSONArray()
                val ids = (0 until arr.length())
                    .mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf(String::isNotBlank) }
                    .filterNot { id -> id.contains("whisper", true) || id.contains("guard", true) }
                    .sorted()
                if (ids.isEmpty()) throw IllegalStateException("No chat models returned by ${providerId.displayName}.")
                ids
            }
        }
    }

    override suspend fun testConnection(config: AiProviderConfig): Result<String> =
        listModels(config).map { models ->
            "Connected to ${providerId.displayName} — ${models.size} model(s) available."
        }

    internal fun extractSseDelta(jsonPayload: String): String = runCatching {
        val obj = JSONObject(jsonPayload)
        obj.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("delta")
            ?.optString("content")
            .orEmpty()
    }.getOrDefault("")

    private fun mapHttpError(code: Int, snippet: String, retryAfterSec: Long?): AiProviderException {
        val cleanSnippet = snippet.replace(Regex("gsk_[A-Za-z0-9_\\-]+"), "[redacted]")
            .replace(Regex("sk-[A-Za-z0-9_\\-]+"), "[redacted]")
        val kind = when (code) {
            401, 403 -> AiProviderErrorKind.AUTH_FAILURE
            404 -> AiProviderErrorKind.UNSUPPORTED_MODEL
            429 -> AiProviderErrorKind.RATE_LIMIT_429
            400, 422 -> if ("model" in cleanSnippet.lowercase()) AiProviderErrorKind.UNSUPPORTED_MODEL else AiProviderErrorKind.INVALID_REQUEST
            in 500..599 -> AiProviderErrorKind.SERVER_ERROR
            else -> AiProviderErrorKind.SERVER_ERROR
        }
        return AiProviderException(
            providerId = providerId,
            kind = kind,
            message = "${providerId.displayName} HTTP $code (${kind.label}): ${cleanSnippet.take(160)}",
            retryAfterSeconds = retryAfterSec
        )
    }

    private fun validateHttpsBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val url = URL(trimmed)
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw AiProviderException(
                providerId,
                AiProviderErrorKind.INVALID_REQUEST,
                "Only HTTPS provider endpoints are permitted."
            )
        }
        val host = url.host.lowercase()
        if (host !in ALLOWED_PROVIDER_HOSTS) {
            throw AiProviderException(
                providerId,
                AiProviderErrorKind.INVALID_REQUEST,
                "Provider host '$host' is not in the trusted HTTPS allowlist."
            )
        }
        return trimmed
    }

    companion object {
        private val ALLOWED_PROVIDER_HOSTS = setOf(
            "api.groq.com",
            "api.x.ai",
            "openrouter.ai",
            "api.openai.com",
            "api.anthropic.com",
            "api-inference.huggingface.co"
        )

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
}
