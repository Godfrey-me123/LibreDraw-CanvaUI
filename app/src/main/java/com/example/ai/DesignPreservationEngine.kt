package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.PdfRect
import com.example.model.TextAlignment
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DualModeColorSample(
    val foregroundColorArgb: Long,
    val backgroundColorArgb: Long,
    val contrastRatio: Float,
    val backgroundStdDev: Float
)

data class TypographyEstimate(
    val fontFamily: String,
    val fontSizePt: Float,
    val isBold: Boolean,
    val isItalic: Boolean,
    val lineSpacingMultiplier: Float,
    val alignment: TextAlignment,
    val strokeWidthRatio: Float
)

data class PosterBackgroundStyle(
    val type: String, // SOLID, GRADIENT, MULTI_PANEL, TEXTURED_PHOTO
    val primaryColorArgb: Long,
    val secondaryColorArgb: Long? = null,
    val gradientAngleDeg: Float = 90f,
    val isMultiPanel: Boolean = false,
    val variance: Float = 0f
)

/**
 * Dual-mode design preservation engine.
 * Preserves authentic ink colors (including light/white text on dark/gradient backgrounds),
 * measures real glyph stroke thickness to infer font weight/family instead of naive size thresholds,
 * and produces pixel-accurate foreground stroke masks so flat poster layers isolate cleanly.
 */
object DesignPreservationEngine {

    /**
     * Samples the local perimeter immediately around/inside [boxPdfRect] to determine the true local
     * background color, then clusters interior pixels that contrast strongly with that local background
     * to recover the authentic foreground ink color (works identically for black-on-white,
     * white-on-navy, gold-on-crimson, etc.).
     */
    fun sampleDualModeColors(
        bitmap: Bitmap,
        boxPdfRect: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): DualModeColorSample {
        if (bitmap.width <= 2 || bitmap.height <= 2 || pageWidthPt <= 0f || pageHeightPt <= 0f) {
            return DualModeColorSample(0xFF0F172AL, 0xFFFFFFFFL, 16f, 0f)
        }

        val sx = bitmap.width.toFloat() / pageWidthPt
        val sy = bitmap.height.toFloat() / pageHeightPt

        val l = (boxPdfRect.left * sx).roundToInt().coerceIn(0, bitmap.width - 1)
        val t = (boxPdfRect.top * sy).roundToInt().coerceIn(0, bitmap.height - 1)
        val r = (boxPdfRect.right * sx).roundToInt().coerceIn(l + 1, bitmap.width)
        val b = (boxPdfRect.bottom * sy).roundToInt().coerceIn(t + 1, bitmap.height)

        // 1. Sample 2px ring around perimeter edges to estimate local background
        val ringSamples = mutableListOf<Int>()
        val outerL = (l - 2).coerceAtLeast(0)
        val outerR = (r + 1).coerceAtMost(bitmap.width - 1)
        val outerT = (t - 2).coerceAtLeast(0)
        val outerB = (b + 1).coerceAtMost(bitmap.height - 1)
        val stepX = ((outerR - outerL) / 20).coerceAtLeast(1)
        val stepY = ((outerB - outerT) / 14).coerceAtLeast(1)

        for (x in outerL..outerR step stepX) {
            ringSamples.add(bitmap.getPixel(x, outerT))
            ringSamples.add(bitmap.getPixel(x, outerB))
        }
        for (y in outerT..outerB step stepY) {
            ringSamples.add(bitmap.getPixel(outerL, y))
            ringSamples.add(bitmap.getPixel(outerR, y))
        }

        val bgArgb = medianRgb(ringSamples)
        val bgStd = rgbStdDev(ringSamples, bgArgb)

        // 2. Collect interior pixels sorted by distance from local background
        val bw = (r - l).coerceAtLeast(1)
        val bh = (b - t).coerceAtLeast(1)
        val inStepX = (bw / 36).coerceAtLeast(1)
        val inStepY = (bh / 20).coerceAtLeast(1)

        val candidates = ArrayList<Pair<Int, Float>>()
        val distThreshold = max(24f, bgStd * 2.2f)

        var y = t
        while (y < b) {
            var x = l
            while (x < r) {
                val px = bitmap.getPixel(x, y)
                if (Color.alpha(px) > 64) {
                    val dist = rgbDist(px, bgArgb)
                    if (dist >= distThreshold) {
                        candidates.add(px to dist)
                    }
                }
                x += inStepX
            }
            y += inStepY
        }

        if (candidates.isEmpty()) {
            // Fallback: pick interior pixel with maximum distance from local background
            var bestPx = bgArgb.toInt()
            var maxDist = 0f
            y = t
            while (y < b) {
                var x = l
                while (x < r) {
                    val px = bitmap.getPixel(x, y)
                    val d = rgbDist(px, bgArgb)
                    if (d > maxDist) {
                        maxDist = d
                        bestPx = px
                    }
                    x += inStepX
                }
                y += inStepY
            }
            val fg = if (maxDist > 14f) (0xFFL shl 24) or (bestPx.toLong() and 0xFFFFFFL) else contrastingFallback(bgArgb)
            return DualModeColorSample(
                foregroundColorArgb = fg,
                backgroundColorArgb = bgArgb,
                contrastRatio = contrastRatio(fg, bgArgb),
                backgroundStdDev = bgStd
            )
        }

        // Take top 45% strongest contrasting interior pixels (core glyph strokes, ignoring anti-aliased fringes)
        candidates.sortByDescending { it.second }
        val coreCount = (candidates.size * 0.45f).roundToInt().coerceIn(1, candidates.size)
        val corePixels = candidates.take(coreCount).map { it.first }
        val fgArgb = medianRgb(corePixels)

        return DualModeColorSample(
            foregroundColorArgb = fgArgb,
            backgroundColorArgb = bgArgb,
            contrastRatio = contrastRatio(fgArgb, bgArgb),
            backgroundStdDev = bgStd
        )
    }

    /**
     * Estimates authentic typography properties using real glyph stroke thickness inside [boxPdfRect].
     */
    fun estimateTypography(
        bitmap: Bitmap,
        boxPdfRect: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float,
        text: String,
        preferredAlignment: TextAlignment? = null
    ): TypographyEstimate {
        val lineCount = text.lines().count { it.isNotBlank() }.coerceAtLeast(1)
        val rawLineH = (boxPdfRect.height / lineCount.toFloat()).coerceAtLeast(6f)
        val fontSizePt = (rawLineH * 0.78f).coerceIn(6.5f, 72f)

        val sx = bitmap.width.toFloat() / pageWidthPt.coerceAtLeast(1f)
        val sy = bitmap.height.toFloat() / pageHeightPt.coerceAtLeast(1f)
        val l = (boxPdfRect.left * sx).roundToInt().coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
        val t = (boxPdfRect.top * sy).roundToInt().coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
        val r = (boxPdfRect.right * sx).roundToInt().coerceIn(l + 1, bitmap.width.coerceAtLeast(1))
        val b = (boxPdfRect.bottom * sy).roundToInt().coerceIn(t + 1, bitmap.height.coerceAtLeast(1))

        val colors = sampleDualModeColors(bitmap, boxPdfRect, pageWidthPt, pageHeightPt)
        val lineHpx = max(4f, (b - t).toFloat() / lineCount.toFloat())

        // Measure horizontal ink stroke run-lengths in pixels relative to line height
        val runLengths = mutableListOf<Int>()
        var foregroundCount = 0
        var totalSamples = 0
        var leftInkCol = r
        var rightInkCol = l
        val stepY = max(1, ((b - t) / (lineCount * 8).coerceAtLeast(8)))

        var y = t
        while (y < b) {
            var curRun = 0
            for (x in l until r) {
                val px = bitmap.getPixel(x, y)
                val isFg = rgbDist(px, colors.foregroundColorArgb) < rgbDist(px, colors.backgroundColorArgb) * 0.92f
                totalSamples++
                if (isFg) {
                    foregroundCount++
                    curRun++
                    if (x < leftInkCol) leftInkCol = x
                    if (x > rightInkCol) rightInkCol = x
                } else if (curRun > 0) {
                    runLengths.add(curRun)
                    curRun = 0
                }
            }
            if (curRun > 0) runLengths.add(curRun)
            y += stepY
        }

        val sortedRuns = runLengths.sorted()
        val medianStrokePx = if (sortedRuns.isNotEmpty()) {
            sortedRuns[(sortedRuns.size * 0.50f).toInt().coerceIn(0, sortedRuns.lastIndex)].toFloat()
        } else {
            1.5f
        }
        val strokeRatio = (medianStrokePx / lineHpx).coerceIn(0.03f, 0.45f)
        val inkDensity = foregroundCount.toFloat() / totalSamples.coerceAtLeast(1)

        // True bold check based on actual stroke weight & ink density, NOT naive size heuristics
        val isBold = strokeRatio >= 0.145f || (strokeRatio >= 0.115f && inkDensity >= 0.28f)

        // Check variance of stroke runs to distinguish Sans-Serif vs Serif vs Monospace
        val runVariance = if (sortedRuns.size >= 4) {
            val meanRun = sortedRuns.average()
            sqrt(sortedRuns.map { (it - meanRun) * (it - meanRun) }.average()).toFloat() / max(1f, meanRun.toFloat())
        } else 0.35f

        val fontFamily = when {
            isLikelyMonospace(text, boxPdfRect, fontSizePt) -> "Monospace"
            runVariance > 0.68f && fontSizePt >= 10f -> "Serif"
            else -> "Sans-Serif"
        }

        val alignment = preferredAlignment ?: when {
            boxPdfRect.centerX in (pageWidthPt * 0.40f)..(pageWidthPt * 0.60f) &&
                boxPdfRect.width < pageWidthPt * 0.72f -> TextAlignment.CENTER
            boxPdfRect.left > pageWidthPt * 0.60f && boxPdfRect.right > pageWidthPt * 0.85f -> TextAlignment.RIGHT
            else -> TextAlignment.LEFT
        }

        return TypographyEstimate(
            fontFamily = fontFamily,
            fontSizePt = fontSizePt,
            isBold = isBold,
            isItalic = false,
            lineSpacingMultiplier = if (lineCount > 1) 1.2f else 1.15f,
            alignment = alignment,
            strokeWidthRatio = strokeRatio
        )
    }

    /**
     * Extracts a binary/soft foreground mask only for pixels inside [boxPdfRect] that differ from
     * local border background (prevents blind rectangular wipes on gradients, lines, or textured posters).
     */
    fun extractForegroundInkMaskInBox(
        sourceBitmap: Bitmap,
        targetMask: Bitmap,
        boxPdfRect: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float,
        padPx: Int = 2
    ) {
        if (sourceBitmap.width != targetMask.width || sourceBitmap.height != targetMask.height) return
        if (pageWidthPt <= 0f || pageHeightPt <= 0f) return

        val sx = sourceBitmap.width.toFloat() / pageWidthPt
        val sy = sourceBitmap.height.toFloat() / pageHeightPt
        val l = ((boxPdfRect.left * sx).roundToInt() - padPx).coerceIn(0, sourceBitmap.width - 1)
        val t = ((boxPdfRect.top * sy).roundToInt() - padPx).coerceIn(0, sourceBitmap.height - 1)
        val r = ((boxPdfRect.right * sx).roundToInt() + padPx).coerceIn(l + 1, sourceBitmap.width)
        val b = ((boxPdfRect.bottom * sy).roundToInt() + padPx).coerceIn(t + 1, sourceBitmap.height)

        val colors = sampleDualModeColors(sourceBitmap, boxPdfRect, pageWidthPt, pageHeightPt)
        val bgThreshold = max(22f, colors.backgroundStdDev * 2.0f)

        var anyForeground = false
        for (y in t until b) {
            for (x in l until r) {
                val px = sourceBitmap.getPixel(x, y)
                val distBg = rgbDist(px, colors.backgroundColorArgb)
                if (distBg >= bgThreshold) {
                    targetMask.setPixel(x, y, Color.WHITE)
                    anyForeground = true
                }
            }
        }
        // If anti-aliasing left very sparse detection, mark center band softly so text never ghosts
        if (!anyForeground) {
            for (y in t until b) {
                for (x in l until r) {
                    targetMask.setPixel(x, y, Color.WHITE)
                }
            }
        }
    }

    /**
     * Classifies poster/document background style accurately:
     * SOLID, GRADIENT (with primary/secondary color & direction), MULTI_PANEL, or TEXTURED_PHOTO.
     */
    fun detectPosterBackgroundStyle(bitmap: Bitmap): PosterBackgroundStyle {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return PosterBackgroundStyle("SOLID", 0xFFFFFFFFL)

        // Sample top band, bottom band, left band, right band (outer margin strips)
        val topPx = sampleBandColor(bitmap, 0, 0, w, (h * 0.08f).roundToInt().coerceAtLeast(1))
        val botPx = sampleBandColor(bitmap, 0, (h * 0.92f).roundToInt().coerceAtMost(h - 1), w, h)
        val leftPx = sampleBandColor(bitmap, 0, 0, (w * 0.08f).roundToInt().coerceAtLeast(1), h)
        val rightPx = sampleBandColor(bitmap, (w * 0.92f).roundToInt().coerceAtMost(w - 1), 0, w, h)

        val vDist = rgbDistLong(topPx, botPx)
        val hDist = rgbDistLong(leftPx, rightPx)

        // Check interior texture variance
        val samples = mutableListOf<Int>()
        val sx = (w / 18).coerceAtLeast(1)
        val sy = (h / 18).coerceAtLeast(1)
        for (y in 0 until h step sy) {
            for (x in 0 until w step sx) {
                samples.add(bitmap.getPixel(x, y))
            }
        }
        val medianBg = medianRgb(samples)
        val std = rgbStdDev(samples, medianBg)

        return when {
            vDist > 28f && vDist >= hDist * 1.15f -> PosterBackgroundStyle(
                type = "GRADIENT",
                primaryColorArgb = topPx,
                secondaryColorArgb = botPx,
                gradientAngleDeg = 90f,
                variance = std
            )
            hDist > 28f && hDist > vDist * 1.15f -> PosterBackgroundStyle(
                type = "GRADIENT",
                primaryColorArgb = leftPx,
                secondaryColorArgb = rightPx,
                gradientAngleDeg = 0f,
                variance = std
            )
            vDist > 28f && hDist > 28f -> PosterBackgroundStyle(
                type = "GRADIENT",
                primaryColorArgb = topPx,
                secondaryColorArgb = botPx,
                gradientAngleDeg = 45f,
                variance = std
            )
            std < 12f -> PosterBackgroundStyle(
                type = "SOLID",
                primaryColorArgb = topPx,
                variance = std
            )
            std < 40f -> PosterBackgroundStyle(
                type = "MULTI_PANEL",
                primaryColorArgb = topPx,
                secondaryColorArgb = botPx,
                isMultiPanel = true,
                variance = std
            )
            else -> PosterBackgroundStyle(
                type = "TEXTURED_PHOTO",
                primaryColorArgb = medianBg,
                variance = std
            )
        }
    }

    private fun isLikelyMonospace(text: String, bounds: PdfRect, fontSizePt: Float): Boolean {
        val len = text.trim().length
        if (len < 6) return false
        val charWidthRatio = (bounds.width / len.toFloat()) / fontSizePt.coerceAtLeast(1f)
        // Monospace glyphs average ~0.58–0.65em per character across uppercase/lowercase/digits
        return charWidthRatio in 0.56f..0.68f && text.any { it.isDigit() } && text.count { it == ':' || it == '-' || it == '/' } >= 1
    }

    private fun sampleBandColor(bitmap: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int): Long {
        val sx = max(1, (x1 - x0) / 16)
        val sy = max(1, (y1 - y0) / 6)
        val list = mutableListOf<Int>()
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                list.add(bitmap.getPixel(x, y))
                x += sx
            }
            y += sy
        }
        return if (list.isEmpty()) 0xFFFFFFFFL else medianRgb(list)
    }

    fun medianRgb(pixels: List<Int>): Long {
        if (pixels.isEmpty()) return 0xFFFFFFFFL
        val rs = IntArray(pixels.size)
        val gs = IntArray(pixels.size)
        val bs = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            rs[i] = Color.red(p)
            gs[i] = Color.green(p)
            bs[i] = Color.blue(p)
        }
        rs.sort(); gs.sort(); bs.sort()
        val mid = pixels.size / 2
        return (0xFFL shl 24) or
            (rs[mid].toLong() shl 16) or
            (gs[mid].toLong() shl 8) or
            bs[mid].toLong()
    }

    fun rgbDist(a: Int, bArgb: Long): Float {
        val ar = Color.red(a); val ag = Color.green(a); val ab = Color.blue(a)
        val br = ((bArgb shr 16) and 0xFF).toInt()
        val bg = ((bArgb shr 8) and 0xFF).toInt()
        val bb = (bArgb and 0xFF).toInt()
        val dr = (ar - br).toFloat()
        val dg = (ag - bg).toFloat()
        val db = (ab - bb).toFloat()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    fun rgbDistLong(aArgb: Long, bArgb: Long): Float = rgbDist(aArgb.toInt(), bArgb)

    private fun rgbStdDev(pixels: List<Int>, meanArgb: Long): Float {
        if (pixels.isEmpty()) return 0f
        var sumSq = 0.0
        for (p in pixels) {
            val d = rgbDist(p, meanArgb)
            sumSq += d * d
        }
        return sqrt(sumSq / pixels.size).toFloat()
    }

    private fun contrastingFallback(bgArgb: Long): Long {
        val lum = luminance(bgArgb)
        return if (lum < 128) 0xFFFFFFFFL else 0xFF0F172AL
    }

    fun luminance(argb: Long): Int {
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    fun contrastRatio(fgArgb: Long, bgArgb: Long): Float {
        val l1 = luminance(fgArgb) / 255f
        val l2 = luminance(bgArgb) / 255f
        val hi = max(l1, l2) + 0.05f
        val lo = min(l1, l2) + 0.05f
        return hi / lo
    }
}
