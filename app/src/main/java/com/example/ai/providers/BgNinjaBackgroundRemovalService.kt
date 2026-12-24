package com.example.ai.providers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.TimeUnit

sealed class BgNinjaResult {
    data class Success(
        val transparentPngBytes: ByteArray,
        val bitmap: Bitmap?,
        val attributionText: String = BgNinjaBackgroundRemovalService.ATTRIBUTION_TEXT,
        val attributionUrl: String = BgNinjaBackgroundRemovalService.ATTRIBUTION_URL
    ) : BgNinjaResult()

    data class Failure(
        val reason: String,
        val isQuotaOrRateLimit: Boolean = false
    ) : BgNinjaResult()
}

/**
 * BGNinja no-key background removal API client.
 * - Docs: https://bgninja.com/api.html
 * - Endpoint: POST https://bgninja.com/api/remove with multipart form field named `file`.
 * - Optional `bg` parameter for background fill color.
 * - Never sends images without explicit user consent, preserves original bitmap,
 *   and never claims success on API or decoding errors.
 */
class BgNinjaBackgroundRemovalService(
    private val client: OkHttpClient = defaultClient()
) {
    suspend fun removeBackground(
        sourceBitmap: Bitmap,
        endpointUrl: String = DEFAULT_ENDPOINT,
        bgColorHex: String? = null
    ): BgNinjaResult = withContext(Dispatchers.IO) {
        if (sourceBitmap.isRecycled || sourceBitmap.width <= 0 || sourceBitmap.height <= 0) {
            return@withContext BgNinjaResult.Failure("Source image is empty or recycled.")
        }
        val pngBytes = ByteArrayOutputStream().use { out ->
            val ok = sourceBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            if (!ok) return@withContext BgNinjaResult.Failure("Could not encode source image as PNG.")
            out.toByteArray()
        }
        removeBackgroundBytes(
            imageBytes = pngBytes,
            filename = "image.png",
            mimeType = "image/png",
            endpointUrl = endpointUrl,
            bgColorHex = bgColorHex
        )
    }

    suspend fun removeBackgroundBytes(
        imageBytes: ByteArray,
        filename: String,
        mimeType: String,
        endpointUrl: String = DEFAULT_ENDPOINT,
        bgColorHex: String? = null
    ): BgNinjaResult = withContext(Dispatchers.IO) {
        val validationError = validateImagePayload(imageBytes, mimeType)
        if (validationError != null) {
            return@withContext BgNinjaResult.Failure(validationError)
        }
        val safeEndpoint = runCatching {
            val u = URL(endpointUrl.trim())
            if (!u.protocol.equals("https", true) || u.host.lowercase() != "bgninja.com") {
                throw SecurityException("BGNinja endpoint must be HTTPS on bgninja.com.")
            }
            endpointUrl.trim()
        }.getOrElse { err ->
            return@withContext BgNinjaResult.Failure(err.message ?: "Invalid BGNinja endpoint.")
        }

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                filename.ifBlank { "image.png" },
                imageBytes.toRequestBody(mimeType.toMediaType())
            )
        if (!bgColorHex.isNullOrBlank()) {
            multipartBuilder.addFormDataPart("bg", bgColorHex.trim())
        }

        val request = Request.Builder()
            .url(safeEndpoint)
            .header("User-Agent", "LibreDraw-Android/1.0")
            .post(multipartBuilder.build())
            .build()

        try {
            client.newCall(request).execute().use { resp ->
                when {
                    resp.code == 429 -> return@withContext BgNinjaResult.Failure(
                        reason = "BGNinja daily/concurrency rate limit reached (HTTP 429). Try again later or use local OpenCV/MobileSAM removal.",
                        isQuotaOrRateLimit = true
                    )
                    !resp.isSuccessful -> {
                        val msg = resp.body?.string().orEmpty().take(160)
                        return@withContext BgNinjaResult.Failure(
                            reason = "BGNinja returned HTTP ${resp.code}: ${msg.ifBlank { resp.message }}"
                        )
                    }
                }
                val outBytes = resp.body?.bytes() ?: ByteArray(0)
                if (!looksLikePng(outBytes)) {
                    return@withContext BgNinjaResult.Failure(
                        reason = "BGNinja did not return a valid PNG image."
                    )
                }
                val decoded = BitmapFactory.decodeByteArray(outBytes, 0, outBytes.size)
                    ?: return@withContext BgNinjaResult.Failure("Failed to decode returned transparent PNG.")
                BgNinjaResult.Success(transparentPngBytes = outBytes, bitmap = decoded)
            }
        } catch (e: SocketTimeoutException) {
            BgNinjaResult.Failure("BGNinja request timed out. Check your connection or use local background removal.")
        } catch (e: IOException) {
            BgNinjaResult.Failure("Network error reaching BGNinja: ${e.message}")
        } catch (e: Exception) {
            BgNinjaResult.Failure("BGNinja failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    internal fun validateImagePayload(bytes: ByteArray, mimeType: String): String? {
        if (bytes.isEmpty()) return "Image data is empty."
        if (bytes.size > MAX_IMAGE_BYTES) return "Image exceeds ${MAX_IMAGE_BYTES / (1024 * 1024)} MB upload limit."
        val normMime = mimeType.lowercase()
        if (normMime !in ALLOWED_MIME_TYPES) {
            return "Unsupported image type '$mimeType'. Use PNG, JPEG, or WebP."
        }
        return null
    }

    private fun looksLikePng(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()

    companion object {
        const val DEFAULT_ENDPOINT = "https://bgninja.com/api/remove"
        const val ATTRIBUTION_TEXT = "Background removal by BGNinja"
        const val ATTRIBUTION_URL = "https://bgninja.com"
        private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
        private val ALLOWED_MIME_TYPES = setOf("image/png", "image/jpeg", "image/jpg", "image/webp")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
}
