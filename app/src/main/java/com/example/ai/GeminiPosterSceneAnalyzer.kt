package com.example.ai

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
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
import kotlin.math.roundToInt

/**
 * Free, zero-API-key on-phone cloud Gemini Vision scene analyzer powered by Firebase AI Logic.
 * Uses `gemini-4-hydrogen` (ThinkingLevel.LOW) with automatic split-timeout failover to
 * `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL) to decompose any poster, flyer, or flattened
 * document into a structured JSON layer graph (`SceneJsonDocument`).
 */
object GeminiPosterSceneAnalyzer {

    private const val TAG = "GeminiPosterAnalyzer"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L

    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded"
    )

    private val sceneResponseSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "sourceKind" to Schema.string(description = "Document type such as FLATTENED_POSTER, FLYER, DOCUMENT_SCAN, or PHOTO"),
                "background" to Schema.obj(
                    properties = mapOf(
                        "type" to Schema.enumeration(listOf("SOLID", "GRADIENT", "TEXTURED_PHOTO", "MULTI_PANEL")),
                        "primaryColorHex" to Schema.string(description = "Dominant background hex color like #FFFFFF or #1E293B"),
                        "secondaryColorHex" to Schema.string(description = "Secondary gradient color hex if GRADIENT", nullable = true),
                        "gradientAngleDeg" to Schema.double(description = "Gradient angle in degrees, e.g. 90.0"),
                        "description" to Schema.string(description = "Brief description of the background behind foreground layers")
                    ),
                    optionalProperties = listOf("secondaryColorHex", "gradientAngleDeg")
                ),
                "layers" to Schema.array(
                    description = "All foreground visual elements ordered back-to-front by zIndex",
                    items = Schema.obj(
                        properties = mapOf(
                            "id" to Schema.string(description = "Short unique identifier like layer_1"),
                            "role" to Schema.enumeration(
                                listOf(
                                    "HEADLINE_TEXT",
                                    "BODY_TEXT",
                                    "BADGE_TEXT",
                                    "PERSON",
                                    "LOGO",
                                    "ICON",
                                    "SHAPE",
                                    "DECORATION",
                                    "PHOTO_OBJECT",
                                    "STAMP",
                                    "SIGNATURE",
                                    "TABLE",
                                    "BACKGROUND_PANEL"
                                )
                            ),
                            "label" to Schema.string(description = "Short descriptive name for this layer"),
                            "text" to Schema.string(description = "Exact visible text if this is a text layer, otherwise null", nullable = true),
                            "xNorm" to Schema.double(description = "Left edge normalized 0.0 to 1.0"),
                            "yNorm" to Schema.double(description = "Top edge normalized 0.0 to 1.0"),
                            "wNorm" to Schema.double(description = "Width normalized 0.0 to 1.0"),
                            "hNorm" to Schema.double(description = "Height normalized 0.0 to 1.0"),
                            "zIndex" to Schema.integer(description = "Layer stacking order starting at 1"),
                            "textColorHex" to Schema.string(description = "Hex color of text if text layer", nullable = true),
                            "fillColorHex" to Schema.string(description = "Fill hex color for cards, badges, or shapes", nullable = true),
                            "strokeColorHex" to Schema.string(description = "Border hex color if visible", nullable = true),
                            "fontSizeRatio" to Schema.double(description = "Approximate font size divided by image height", nullable = true),
                            "isBold" to Schema.boolean(description = "True if bold/heavy weight typography"),
                            "alignment" to Schema.enumeration(listOf("LEFT", "CENTER", "RIGHT")),
                            "shapeKind" to Schema.enumeration(listOf("RECTANGLE", "ROUNDED_RECT", "CIRCLE", "LINE")),
                            "eraseFromBackground" to Schema.boolean(description = "True to isolate/erase this element from the background bitmap"),
                            "confidence" to Schema.double(description = "Confidence score from 0.0 to 1.0")
                        ),
                        optionalProperties = listOf(
                            "text",
                            "textColorHex",
                            "fillColorHex",
                            "strokeColorHex",
                            "fontSizeRatio",
                            "isBold",
                            "alignment",
                            "shapeKind",
                            "eraseFromBackground",
                            "confidence"
                        )
                    )
                )
            )
        )
    }

    private fun buildSceneConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = sceneResponseSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildSceneConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildSceneConfig(ThinkingLevel.MINIMAL)
        )
    }

    /**
     * Analyzes [bitmap] via free on-phone Firebase AI Logic (`gemini-4-hydrogen` with
     * `gemini-3.5-flash-lite` failover) and returns a parsed [SceneJsonDocument].
     */
    suspend fun analyzePosterToSceneJson(
        bitmap: Bitmap,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Result<SceneJsonDocument> {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return Result.failure(IllegalStateException("Firebase AI Logic requires an Android device with network access."))
        }

        val scaled = scaleForVision(bitmap, maxEdge = 1280)
        val promptInput = content {
            image(scaled)
            text(
                "Decompose this poster/document image into editable isolated layers in JSON. " +
                    "1) Identify the background type (SOLID, GRADIENT, TEXTURED_PHOTO, MULTI_PANEL) and its hex color(s). " +
                    "2) List every distinct foreground layer back-to-front (BACKGROUND_PANEL, SHAPE, PERSON, LOGO, PHOTO_OBJECT, ICON, HEADLINE_TEXT, BODY_TEXT, BADGE_TEXT, TABLE). " +
                    "3) For every text layer include exact visible text, textColorHex, isBold, alignment, and tight normalized bounds (xNorm, yNorm, wNorm, hNorm in 0..1). " +
                    "4) Set eraseFromBackground=true for every foreground object or text that should be lifted off the background so layers edit independently."
            )
        }

        return try {
            val rawJson = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(promptInput).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Gemini Vision returned an empty JSON response."))
            }
            val parsed = JsonSceneReconstructor.parseFromJson(
                rawJson = rawJson,
                fallbackWidthPt = pageWidthPt,
                fallbackHeightPt = pageHeightPt
            ) ?: return Result.failure(IllegalStateException("Failed to parse Gemini Vision JSON output."))

            Result.success(
                parsed.copy(
                    pageWidthPt = pageWidthPt,
                    pageHeightPt = pageHeightPt
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: TimeoutCancellationException) {
            Log.e(TAG, "Gemini poster analysis timed out", t)
            Result.failure(IllegalStateException("Gemini Vision analysis timed out. Please try again."))
        } catch (e: Exception) {
            Log.e(TAG, "Gemini poster analysis failed", e)
            Result.failure(e)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model timed out; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary Gemini model hit transient failure; failing over to gemini-3.5-flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun scaleForVision(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / longest.toFloat()
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
