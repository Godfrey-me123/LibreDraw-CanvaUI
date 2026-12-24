package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.LayerCategory
import com.example.model.PdfRect
import kotlin.math.abs

data class ClassificationResult(
    val category: LayerCategory,
    val label: String,
    val confidence: Float,
    val needsManualReview: Boolean,
    val reasoning: String
)

/**
 * Classifies extracted/segmented PDF objects using structural geometry and visual ink features.
 * Never claims certainty on ambiguous objects; flags low-confidence classifications for manual review.
 */
object ObjectClassificationEngine {

    fun classify(
        bitmap: Bitmap?,
        boundsPdf: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float,
        hasTextContent: Boolean = false,
        isVectorShape: Boolean = false,
        textSample: String? = null,
        textOpacity: Float = 1f,
        textRotationDeg: Float = 0f,
        textFontSizePt: Float = 12f
    ): ClassificationResult {
        if (hasTextContent) {
            val isWatermarkKeyword = textSample != null && (
                textSample.contains("CONFIDENTIAL", ignoreCase = true) ||
                    textSample.contains("DRAFT", ignoreCase = true) ||
                    textSample.contains("WATERMARK", ignoreCase = true) ||
                    textSample.contains("SAMPLE", ignoreCase = true)
                )
            val isLowOpacityOrDiagonal = textOpacity < 0.62f || abs(textRotationDeg) in 12f..78f || (textFontSizePt >= 28f && textOpacity < 0.80f)
            if (isWatermarkKeyword && isLowOpacityOrDiagonal) {
                return ClassificationResult(
                    category = LayerCategory.WATERMARK,
                    label = "Watermark",
                    confidence = 0.78f,
                    needsManualReview = false,
                    reasoning = "Large/angled/low-opacity watermark keyword text."
                )
            }
            if (isLowOpacityOrDiagonal && textFontSizePt >= 28f) {
                return ClassificationResult(
                    category = LayerCategory.WATERMARK,
                    label = "Possible Watermark",
                    confidence = 0.62f,
                    needsManualReview = true,
                    reasoning = "Large angled or faint text; review whether Watermark or Heading."
                )
            }
            return ClassificationResult(
                category = LayerCategory.TEXT,
                label = "Text",
                confidence = 0.90f,
                needsManualReview = false,
                reasoning = "Contains recognized text glyphs."
            )
        }
        val aspect = boundsPdf.width / boundsPdf.height.coerceAtLeast(1f)
        val areaFrac = (boundsPdf.width * boundsPdf.height) / (pageWidthPt * pageHeightPt).coerceAtLeast(1f)

        if (isVectorShape) {
            val isThinLine = boundsPdf.height <= 6f || boundsPdf.width <= 6f
            val isCompactSquare = boundsPdf.width in 8f..28f && boundsPdf.height in 8f..28f && aspect in 0.75f..1.35f
            return when {
                isThinLine -> ClassificationResult(LayerCategory.LINE, "Line / Divider", 0.88f, false, "High aspect-ratio vector stroke.")
                isCompactSquare -> ClassificationResult(LayerCategory.CHECKBOX, "Checkbox / Field", 0.74f, false, "Compact square vector outline.")
                else -> ClassificationResult(LayerCategory.VECTOR_GRAPHICS, "Vector Shape", 0.82f, false, "Vector path primitive.")
            }
        }

        if (bitmap == null || bitmap.width < 2 || bitmap.height < 2) {
            return ClassificationResult(
                category = LayerCategory.IMAGES,
                label = "Graphic",
                confidence = 0.45f,
                needsManualReview = true,
                reasoning = "Insufficient pixel data to classify accurately."
            )
        }

        // Compute foreground pixel density, color saturation, and dominant ink hue
        var opaqueCount = 0
        var colorfulCount = 0
        var darkInkCount = 0
        var redOrBlueStampPixels = 0
        val stepX = (bitmap.width / 32).coerceAtLeast(1)
        val stepY = (bitmap.height / 32).coerceAtLeast(1)
        var totalSamples = 0
        val hsv = FloatArray(3)

        for (y in 0 until bitmap.height step stepY) {
            for (x in 0 until bitmap.width step stepX) {
                val px = bitmap.getPixel(x, y)
                totalSamples++
                val a = Color.alpha(px)
                if (a > 64) {
                    opaqueCount++
                    Color.colorToHSV(px, hsv)
                    if (hsv[1] > 0.30f) colorfulCount++
                    if (hsv[2] < 0.45f) darkInkCount++
                    val isStampHue = (hsv[0] < 22f || hsv[0] > 335f || hsv[0] in 200f..255f) && hsv[1] > 0.35f
                    if (isStampHue) redOrBlueStampPixels++
                }
            }
        }

        val density = opaqueCount.toFloat() / totalSamples.coerceAtLeast(1)
        val colorFrac = colorfulCount.toFloat() / opaqueCount.coerceAtLeast(1)
        val darkFrac = darkInkCount.toFloat() / opaqueCount.coerceAtLeast(1)
        val stampFrac = redOrBlueStampPixels.toFloat() / opaqueCount.coerceAtLeast(1)

        // 1. Thin horizontal or vertical line
        if (boundsPdf.height <= 8f || boundsPdf.width <= 8f) {
            return ClassificationResult(LayerCategory.LINE, "Line", 0.85f, false, "Narrow elongated stroke.")
        }

        // 2. Signature heuristic: sparse dark ink, wide aspect ratio, typically lower half or small-medium area
        val isLowerRegion = boundsPdf.centerY >= pageHeightPt * 0.45f
        if (aspect in 1.6f..6.5f && density in 0.04f..0.48f && darkFrac > 0.45f && colorFrac < 0.25f && areaFrac < 0.14f) {
            val conf = if (isLowerRegion) 0.78f else 0.64f
            return ClassificationResult(
                category = LayerCategory.SIGNATURE,
                label = "Signature",
                confidence = conf,
                needsManualReview = conf < 0.72f,
                reasoning = "Sparse dark handwritten-like ink strokes with wide aspect ratio."
            )
        }

        // 3. Stamp / Seal heuristic: roughly square/circular, colorful red/blue ink, moderate density
        if (aspect in 0.65f..1.55f && stampFrac > 0.45f && density in 0.08f..0.72f && areaFrac < 0.15f) {
            return ClassificationResult(
                category = LayerCategory.STAMP,
                label = "Stamp / Seal",
                confidence = 0.76f,
                needsManualReview = false,
                reasoning = "Compact square/circular region dominated by stamp-colored ink."
            )
        }

        // 4. Upright person / silhouette visual cue (no face recognition; flagged for manual review)
        val personCue = DocumentStructureEngine.estimatePersonRegionHeuristic(bitmap, boundsPdf, pageWidthPt, pageHeightPt)
        if (personCue.matchesPersonSilhouette && density in 0.22f..0.92f) {
            return ClassificationResult(
                category = LayerCategory.PERSON,
                label = "Person Region",
                confidence = personCue.confidence,
                needsManualReview = true,
                reasoning = personCue.reasoning
            )
        }

        // 5. Logo heuristic: small-to-medium, distinct colors, non-photo density
        if (areaFrac < 0.16f && colorFrac in 0.18f..0.95f && density in 0.12f..0.88f) {
            return ClassificationResult(
                category = LayerCategory.LOGO,
                label = "Logo / Graphic",
                confidence = 0.68f,
                needsManualReview = true,
                reasoning = "Compact multi-color graphic mark; verify whether Logo or Photo."
            )
        }

        // 6. Dense high-coverage area -> Photograph / Raster Image
        if (density > 0.78f) {
            return ClassificationResult(
                category = LayerCategory.IMAGES,
                label = "Photo / Image",
                confidence = 0.80f,
                needsManualReview = false,
                reasoning = "High opaque pixel coverage consistent with photographic imagery."
            )
        }

        return ClassificationResult(
            category = LayerCategory.RECONSTRUCTED,
            label = "Detected Object",
            confidence = 0.52f,
            needsManualReview = true,
            reasoning = "Ambiguous visual signature; please review and assign category if desired."
        )
    }
}
