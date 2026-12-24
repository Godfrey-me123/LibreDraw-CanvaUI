package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import com.example.model.ElementOrigin
import com.example.model.ImageFitMode
import com.example.model.LayerCategory
import com.example.model.PdfImageElement
import com.example.model.PdfRect
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class SelectionToolType {
    RECT_MARQUEE,
    FREEHAND_LASSO,
    POLYGON_LASSO,
    SELECTION_BRUSH
}

enum class SelectionCombineMode {
    NEW,
    ADD,
    SUBTRACT,
    INTERSECT
}

data class SelectionState(
    val toolType: SelectionToolType = SelectionToolType.RECT_MARQUEE,
    val combineMode: SelectionCombineMode = SelectionCombineMode.NEW,
    val activeBoundsPdf: PdfRect? = null,
    val polygonVerticesPdf: List<Pair<Float, Float>> = emptyList(),
    val freehandPointsPdf: List<Pair<Float, Float>> = emptyList(),
    val maskBitmap: Bitmap? = null,
    val featherRadiusPt: Float = 0f,
    val isClosed: Boolean = false,
    val brushRadiusPt: Float = 16f,
    val brushHardness: Float = 0.85f
) {
    fun withUndoLastPolygonVertex(): SelectionState =
        if (polygonVerticesPdf.isEmpty()) this else copy(polygonVerticesPdf = polygonVerticesPdf.dropLast(1))

    fun withClearedDraft(): SelectionState =
        copy(polygonVerticesPdf = emptyList(), freehandPointsPdf = emptyList(), isClosed = false)
}

/**
 * Photoshop-grade raster pixel-mask selection engine stored in original image coordinates.
 * Supports:
 * - Rect Marquee with handle bounds & resize/move helpers
 * - Freehand Lasso with Chaikin curve smoothing
 * - Polygon Lasso with vertex undo & close
 * - Selection Brush with adjustable radius, hardness (soft radial falloff), add/erase
 * - Mask ops: NEW, ADD, SUBTRACT, INTERSECT, INVERT, CLEAR, SELECT_ALL, FEATHER, EXPAND, CONTRACT
 * - Tight PDF-coordinate bounds computation & lift to transparent image layer
 */
object SelectionEngine {

    fun pdfPointToImagePixel(
        pdfX: Float,
        pdfY: Float,
        pageWidthPt: Float,
        pageHeightPt: Float,
        imageWidthPx: Int,
        imageHeightPx: Int
    ): Pair<Int, Int> {
        val sx = imageWidthPx.toFloat() / pageWidthPt.coerceAtLeast(1f)
        val sy = imageHeightPx.toFloat() / pageHeightPt.coerceAtLeast(1f)
        val px = (pdfX * sx).roundToInt().coerceIn(0, (imageWidthPx - 1).coerceAtLeast(0))
        val py = (pdfY * sy).roundToInt().coerceIn(0, (imageHeightPx - 1).coerceAtLeast(0))
        return px to py
    }

    fun smoothFreehandPoints(
        points: List<Pair<Float, Float>>,
        passes: Int = 1
    ): List<Pair<Float, Float>> {
        if (points.size < 3 || passes <= 0) return points
        var cur = points
        repeat(passes.coerceAtMost(3)) {
            val next = ArrayList<Pair<Float, Float>>(cur.size * 2)
            next.add(cur.first())
            for (i in 0 until cur.size - 1) {
                val (x0, y0) = cur[i]
                val (x1, y1) = cur[i + 1]
                next.add((0.75f * x0 + 0.25f * x1) to (0.75f * y0 + 0.25f * y1))
                next.add((0.25f * x0 + 0.75f * x1) to (0.25f * y0 + 0.75f * y1))
            }
            next.add(cur.last())
            cur = next
        }
        return cur
    }

    fun rasterizePolygonToMask(
        verticesPdf: List<Pair<Float, Float>>,
        widthPx: Int,
        heightPx: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        smoothFreehand: Boolean = false
    ): Bitmap {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pts = if (smoothFreehand) smoothFreehandPoints(verticesPdf, passes = 1) else verticesPdf
        if (pts.size < 3 || pageWidthPt <= 0f || pageHeightPt <= 0f) return mask

        val sx = w.toFloat() / pageWidthPt
        val sy = h.toFloat() / pageHeightPt
        val xs = FloatArray(pts.size) { pts[it].first * sx }
        val ys = FloatArray(pts.size) { pts[it].second * sy }
        val minY = ys.minOrNull()!!.toInt().coerceIn(0, h - 1)
        val maxY = ys.maxOrNull()!!.toInt().coerceIn(0, h - 1)

        val pixels = IntArray(w * h)
        val nodes = FloatArray(pts.size)
        for (y in minY..maxY) {
            val scanY = y + 0.5f
            var nodeCount = 0
            var j = pts.size - 1
            for (i in pts.indices) {
                if ((ys[i] < scanY && ys[j] >= scanY) || (ys[j] < scanY && ys[i] >= scanY)) {
                    nodes[nodeCount++] = xs[i] + (scanY - ys[i]) / (ys[j] - ys[i]) * (xs[j] - xs[i])
                }
                j = i
            }
            java.util.Arrays.sort(nodes, 0, nodeCount)
            val row = y * w
            var i = 0
            while (i + 1 < nodeCount) {
                val x0 = nodes[i].toInt().coerceIn(0, w - 1)
                val x1 = nodes[i + 1].toInt().coerceIn(0, w - 1)
                for (x in x0..x1) {
                    pixels[row + x] = Color.WHITE
                }
                i += 2
            }
        }
        mask.setPixels(pixels, 0, w, 0, 0, w, h)
        return mask
    }

    fun rasterizeRectToMask(
        rectPdf: PdfRect,
        widthPx: Int,
        heightPx: Int,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Bitmap {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (pageWidthPt <= 0f || pageHeightPt <= 0f) return mask

        val sx = w.toFloat() / pageWidthPt
        val sy = h.toFloat() / pageHeightPt

        val left = (min(rectPdf.left, rectPdf.right) * sx).roundToInt().coerceIn(0, w)
        val top = (min(rectPdf.top, rectPdf.bottom) * sy).roundToInt().coerceIn(0, h)
        val right = (max(rectPdf.left, rectPdf.right) * sx).roundToInt().coerceIn(left, w)
        val bottom = (max(rectPdf.top, rectPdf.bottom) * sy).roundToInt().coerceIn(top, h)

        val pixels = IntArray(w * h)
        for (y in top until bottom) {
            val row = y * w
            for (x in left until right) {
                pixels[row + x] = Color.WHITE
            }
        }
        mask.setPixels(pixels, 0, w, 0, 0, w, h)
        return mask
    }

    fun selectAllMask(widthPx: Int, heightPx: Int): Bitmap {
        return Bitmap.createBitmap(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
    }

    fun clearMask(widthPx: Int, heightPx: Int): Bitmap {
        return Bitmap.createBitmap(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
        }
    }

    fun invertMask(mask: Bitmap): Bitmap {
        val w = mask.width
        val h = mask.height
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val a = 255 - ((pixels[i] ushr 24) and 0xFF)
            pixels[i] = (a shl 24) or 0x00FFFFFF
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    fun expandOrContractMask(mask: Bitmap, deltaPx: Int): Bitmap {
        if (deltaPx == 0) return mask.copy(Bitmap.Config.ARGB_8888, true)
        val w = mask.width
        val h = mask.height
        val radius = abs(deltaPx).coerceIn(1, 24)
        val isExpand = deltaPx > 0
        val src = IntArray(w * h)
        mask.getPixels(src, 0, w, 0, 0, w, h)
        val dst = IntArray(w * h)
        val rSq = radius * radius

        for (y in 0 until h) {
            for (x in 0 until w) {
                var acc = if (isExpand) 0 else 255
                for (dy in -radius..radius) {
                    val ny = y + dy
                    if (ny !in 0 until h) {
                        if (!isExpand) acc = 0
                        continue
                    }
                    val row = ny * w
                    for (dx in -radius..radius) {
                        if (dx * dx + dy * dy > rSq) continue
                        val nx = x + dx
                        val a = if (nx in 0 until w) (src[row + nx] ushr 24) and 0xFF else 0
                        acc = if (isExpand) max(acc, a) else min(acc, a)
                    }
                }
                dst[y * w + x] = (acc shl 24) or 0x00FFFFFF
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(dst, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Separable horizontal + vertical box blur applied strictly to the alpha channel for fast,
     * high-quality feathering without border color bleeding.
     */
    fun featherMask(mask: Bitmap, radiusPx: Int): Bitmap {
        val r = radiusPx.coerceIn(0, 32)
        if (r == 0) return mask.copy(Bitmap.Config.ARGB_8888, true)
        val w = mask.width
        val h = mask.height
        val src = IntArray(w * h)
        mask.getPixels(src, 0, w, 0, 0, w, h)
        val alphaIn = IntArray(w * h) { (src[it] ushr 24) and 0xFF }
        val tmp = IntArray(w * h)
        val alphaOut = IntArray(w * h)
        val window = r * 2 + 1

        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (dx in -r..r) {
                sum += alphaIn[row + dx.coerceIn(0, w - 1)]
            }
            for (x in 0 until w) {
                tmp[row + x] = sum / window
                val outX = (x - r).coerceIn(0, w - 1)
                val inX = (x + r + 1).coerceIn(0, w - 1)
                sum += alphaIn[row + inX] - alphaIn[row + outX]
            }
        }

        // Vertical pass
        for (x in 0 until w) {
            var sum = 0
            for (dy in -r..r) {
                sum += tmp[dy.coerceIn(0, h - 1) * w + x]
            }
            for (y in 0 until h) {
                alphaOut[y * w + x] = (sum / window).coerceIn(0, 255)
                val outY = (y - r).coerceIn(0, h - 1)
                val inY = (y + r + 1).coerceIn(0, h - 1)
                sum += tmp[inY * w + x] - tmp[outY * w + x]
            }
        }

        val outPixels = IntArray(w * h) { (alphaOut[it] shl 24) or 0x00FFFFFF }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPixels, 0, w, 0, 0, w, h)
        }
    }

    fun combineMasks(
        baseMask: Bitmap,
        newMask: Bitmap,
        mode: SelectionCombineMode
    ): Bitmap {
        val w = baseMask.width
        val h = baseMask.height
        if (newMask.width != w || newMask.height != h) return baseMask

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val basePixels = IntArray(w * h)
        val newPixels = IntArray(w * h)
        baseMask.getPixels(basePixels, 0, w, 0, 0, w, h)
        newMask.getPixels(newPixels, 0, w, 0, 0, w, h)

        for (i in 0 until w * h) {
            val aBase = (basePixels[i] ushr 24) and 0xFF
            val aNew = (newPixels[i] ushr 24) and 0xFF
            val resultA = when (mode) {
                SelectionCombineMode.NEW -> aNew
                SelectionCombineMode.ADD -> max(aBase, aNew)
                SelectionCombineMode.SUBTRACT -> (aBase - aNew).coerceIn(0, 255)
                SelectionCombineMode.INTERSECT -> (aBase * aNew) / 255
            }
            basePixels[i] = (resultA shl 24) or 0x00FFFFFF
        }
        out.setPixels(basePixels, 0, w, 0, 0, w, h)
        return out
    }

    fun applyBrushStroke(
        mask: Bitmap,
        centerPdfX: Float,
        centerPdfY: Float,
        radiusPdf: Float,
        isErase: Boolean,
        pageWidthPt: Float,
        pageHeightPt: Float,
        hardness: Float = 1.0f
    ): Bitmap {
        val sx = mask.width.toFloat() / pageWidthPt.coerceAtLeast(1f)
        val sy = mask.height.toFloat() / pageHeightPt.coerceAtLeast(1f)
        val cx = centerPdfX * sx
        val cy = centerPdfY * sy
        val rPx = (radiusPdf * sx).coerceAtLeast(2f)
        val clampedHardness = hardness.coerceIn(0.05f, 1.0f)

        val out = mask.copy(Bitmap.Config.ARGB_8888, true)
        val w = out.width
        val h = out.height
        val minX = (cx - rPx).toInt().coerceIn(0, w - 1)
        val maxX = (cx + rPx).toInt().coerceIn(0, w - 1)
        val minY = (cy - rPx).toInt().coerceIn(0, h - 1)
        val maxY = (cy + rPx).toInt().coerceIn(0, h - 1)
        val bw = maxX - minX + 1
        val bh = maxY - minY + 1
        val region = IntArray(bw * bh)
        out.getPixels(region, 0, bw, minX, minY, bw, bh)
        val innerR = rPx * clampedHardness
        val featherSpan = (rPx - innerR).coerceAtLeast(1f)
        for (py in 0 until bh) {
            val dy = (minY + py) - cy
            val row = py * bw
            for (px in 0 until bw) {
                val dx = (minX + px) - cx
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                if (dist <= rPx) {
                    val strength = when {
                        clampedHardness >= 0.98f -> 1f
                        dist <= innerR -> 1f
                        else -> (1f - (dist - innerR) / featherSpan).coerceIn(0f, 1f)
                    }
                    val oldA = (region[row + px] ushr 24) and 0xFF
                    val newA = if (isErase) {
                        (oldA * (1f - strength)).roundToInt().coerceIn(0, 255)
                    } else {
                        max(oldA, (strength * 255f).roundToInt()).coerceIn(0, 255)
                    }
                    region[row + px] = (newA shl 24) or 0x00FFFFFF
                }
            }
        }
        out.setPixels(region, 0, bw, minX, minY, bw, bh)
        return out
    }

    fun computeMaskBoundsPdf(
        mask: Bitmap,
        pageWidthPt: Float,
        pageHeightPt: Float,
        alphaThreshold: Int = 16
    ): PdfRect? {
        val w = mask.width
        val h = mask.height
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val a = (pixels[row + x] ushr 24) and 0xFF
                if (a >= alphaThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return null
        val sx = pageWidthPt / w.coerceAtLeast(1).toFloat()
        val sy = pageHeightPt / h.coerceAtLeast(1).toFloat()
        return PdfRect(
            left = minX * sx,
            top = minY * sy,
            right = (maxX + 1) * sx,
            bottom = (maxY + 1) * sy
        )
    }

    fun isSelectionEmpty(mask: Bitmap?, alphaThreshold: Int = 16): Boolean {
        if (mask == null) return true
        val pixels = IntArray(mask.width * mask.height)
        mask.getPixels(pixels, 0, mask.width, 0, 0, mask.width, mask.height)
        return pixels.none { ((it ushr 24) and 0xFF) >= alphaThreshold }
    }

    /**
     * Lifts the selected mask region into a new transparent [PdfImageElement].
     * Automatically computes tight mask bounds if [boundsPdf] is null.
     */
    fun liftSelectionToTransparentElement(
        sourceBitmap: Bitmap,
        maskBitmap: Bitmap,
        pageIndex: Int,
        boundsPdf: PdfRect?,
        pageWidthPt: Float,
        pageHeightPt: Float,
        zIndex: Int
    ): PdfImageElement? {
        val effectiveBounds = boundsPdf ?: computeMaskBoundsPdf(maskBitmap, pageWidthPt, pageHeightPt) ?: return null
        val sx = sourceBitmap.width.toFloat() / pageWidthPt.coerceAtLeast(1f)
        val sy = sourceBitmap.height.toFloat() / pageHeightPt.coerceAtLeast(1f)
        val left = (effectiveBounds.left * sx).roundToInt().coerceIn(0, sourceBitmap.width - 1)
        val top = (effectiveBounds.top * sy).roundToInt().coerceIn(0, sourceBitmap.height - 1)
        val right = (effectiveBounds.right * sx).roundToInt().coerceIn(left + 1, sourceBitmap.width)
        val bottom = (effectiveBounds.bottom * sy).roundToInt().coerceIn(top + 1, sourceBitmap.height)
        val w = right - left
        val h = bottom - top
        if (w < 2 || h < 2) return null

        val cutout = ObjectSegmentationEngine.extractMaskedCutout(sourceBitmap, maskBitmap, left, top, w, h)
        val elemId = UUID.randomUUID().toString()

        return PdfImageElement(
            id = elemId,
            pageIndex = pageIndex,
            bounds = effectiveBounds,
            bitmap = cutout,
            name = "Lifted Selection",
            fitMode = ImageFitMode.FIT_CENTER,
            zIndex = zIndex,
            origin = ElementOrigin.AI_SEGMENTED,
            categoryOverride = LayerCategory.RECONSTRUCTED
        )
    }
}
