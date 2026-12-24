package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class CloneDeltaPixel(
    val x: Int,
    val y: Int,
    val originalColor: Int,
    val newColor: Int
)

data class CloneDeltaStroke(
    val strokeId: String = java.util.UUID.randomUUID().toString(),
    val sourceCenter: Pair<Float, Float>,
    val targetCenter: Pair<Float, Float>,
    val radiusPx: Float,
    val pixels: List<CloneDeltaPixel>
)

data class CloneBrushConfig(
    val radiusPt: Float = 18f,
    val hardness: Float = 0.75f,
    val opacity: Float = 1.0f,
    val isAligned: Boolean = true
)

/**
 * Pure offline Photoshop-grade Clone Stamp Engine.
 * Features:
 * - Source marker tracking with aligned vs fixed sampling
 * - Soft brush feathering (hardness 0.05 - 1.0) and opacity blending
 * - Proper ARGB transparency preservation (never flattens PNG alpha to opaque)
 * - Bulk IntArray patch reads/writes with strict source/target boundary clamping
 * - Local delta tracking for exact stroke-level undo & redo
 * - Pure pixel manipulation: 0 network latency, 0 AI calls, 0 token consumption
 */
object CloneBrushEngine {

    /**
     * Resolves the active source sampling coordinate for a clone dab:
     * - Aligned mode shifts source by `(currentTarget - strokeStartTarget)`.
     * - Fixed mode keeps sampling directly at [initialSourcePdf].
     */
    fun computeSampleSourcePoint(
        initialSourcePdf: Pair<Float, Float>,
        strokeStartTargetPdf: Pair<Float, Float>,
        currentTargetPdf: Pair<Float, Float>,
        isAligned: Boolean
    ): Pair<Float, Float> {
        return if (isAligned) {
            val dx = currentTargetPdf.first - strokeStartTargetPdf.first
            val dy = currentTargetPdf.second - strokeStartTargetPdf.second
            (initialSourcePdf.first + dx) to (initialSourcePdf.second + dy)
        } else {
            initialSourcePdf
        }
    }

    fun applyCloneStamp(
        canvasBitmap: Bitmap,
        sourceBitmap: Bitmap,
        sourcePdfX: Float,
        sourcePdfY: Float,
        targetPdfX: Float,
        targetPdfY: Float,
        pageWidthPt: Float,
        pageHeightPt: Float,
        config: CloneBrushConfig
    ): CloneDeltaStroke? {
        val w = canvasBitmap.width
        val h = canvasBitmap.height
        val sw = sourceBitmap.width
        val sh = sourceBitmap.height
        if (w < 2 || h < 2 || sw < 2 || sh < 2 || pageWidthPt <= 0f || pageHeightPt <= 0f) return null

        val sx = w.toFloat() / pageWidthPt
        val sy = h.toFloat() / pageHeightPt

        val srcCenterX = (sourcePdfX * sx).roundToInt()
        val srcCenterY = (sourcePdfY * sy).roundToInt()
        val dstCenterX = (targetPdfX * sx).roundToInt()
        val dstCenterY = (targetPdfY * sy).roundToInt()
        val radiusPx = (config.radiusPt * sx).coerceAtLeast(2f)
        val rInt = radiusPx.roundToInt()

        val dstMinX = (dstCenterX - rInt).coerceIn(0, w - 1)
        val dstMaxX = (dstCenterX + rInt).coerceIn(0, w - 1)
        val dstMinY = (dstCenterY - rInt).coerceIn(0, h - 1)
        val dstMaxY = (dstCenterY + rInt).coerceIn(0, h - 1)
        if (dstMaxX < dstMinX || dstMaxY < dstMinY) return null

        val patchW = dstMaxX - dstMinX + 1
        val patchH = dstMaxY - dstMinY + 1
        val dstPatch = IntArray(patchW * patchH)
        canvasBitmap.getPixels(dstPatch, 0, patchW, dstMinX, dstMinY, patchW, patchH)

        // Snapshot source patch mapped into the exact offset (handles self-cloning safely!)
        val offsetX = srcCenterX - dstCenterX
        val offsetY = srcCenterY - dstCenterY
        val srcMinX = (dstMinX + offsetX).coerceIn(0, sw - 1)
        val srcMaxX = (dstMaxX + offsetX).coerceIn(0, sw - 1)
        val srcMinY = (dstMinY + offsetY).coerceIn(0, sh - 1)
        val srcMaxY = (dstMaxY + offsetY).coerceIn(0, sh - 1)
        val srcPatchW = (srcMaxX - srcMinX + 1).coerceAtLeast(1)
        val srcPatchH = (srcMaxY - srcMinY + 1).coerceAtLeast(1)
        val srcPatch = IntArray(srcPatchW * srcPatchH)
        sourceBitmap.getPixels(srcPatch, 0, srcPatchW, srcMinX, srcMinY, srcPatchW, srcPatchH)

        val changedPixels = mutableListOf<CloneDeltaPixel>()
        val hardness = config.hardness.coerceIn(0.05f, 1.0f)
        val opacity = config.opacity.coerceIn(0f, 1.0f)
        val innerRadius = radiusPx * hardness
        val featherSpan = (radiusPx - innerRadius).coerceAtLeast(1e-4f)

        var modified = false
        for (py in 0 until patchH) {
            val dstY = dstMinY + py
            val dy = dstY - dstCenterY
            val srcY = dstY + offsetY
            if (srcY !in srcMinY..srcMaxY) continue
            val dstRow = py * patchW
            val srcRow = (srcY - srcMinY) * srcPatchW

            for (px in 0 until patchW) {
                val dstX = dstMinX + px
                val dx = dstX - dstCenterX
                val srcX = dstX + offsetX
                if (srcX !in srcMinX..srcMaxX) continue

                val dist = sqrt((dx * dx + dy * dy).toFloat())
                if (dist > radiusPx) continue

                val edgeAlpha = if (dist <= innerRadius) {
                    1.0f
                } else {
                    ((radiusPx - dist) / featherSpan).coerceIn(0f, 1f)
                }
                val blend = (edgeAlpha * opacity).coerceIn(0f, 1f)
                if (blend <= 0f) continue

                val origDst = dstPatch[dstRow + px]
                val srcPixel = srcPatch[srcRow + (srcX - srcMinX)]

                val aOrig = Color.alpha(origDst)
                val rOrig = Color.red(origDst)
                val gOrig = Color.green(origDst)
                val bOrig = Color.blue(origDst)

                val aSrc = Color.alpha(srcPixel)
                val rSrc = Color.red(srcPixel)
                val gSrc = Color.green(srcPixel)
                val bSrc = Color.blue(srcPixel)

                val aFinal = (aOrig + (aSrc - aOrig) * blend).roundToInt().coerceIn(0, 255)
                val rFinal = (rOrig + (rSrc - rOrig) * blend).roundToInt().coerceIn(0, 255)
                val gFinal = (gOrig + (gSrc - gOrig) * blend).roundToInt().coerceIn(0, 255)
                val bFinal = (bOrig + (bSrc - bOrig) * blend).roundToInt().coerceIn(0, 255)

                val finalColor = Color.argb(aFinal, rFinal, gFinal, bFinal)
                if (finalColor != origDst) {
                    changedPixels.add(CloneDeltaPixel(dstX, dstY, origDst, finalColor))
                    dstPatch[dstRow + px] = finalColor
                    modified = true
                }
            }
        }

        if (!modified) return null
        canvasBitmap.setPixels(dstPatch, 0, patchW, dstMinX, dstMinY, patchW, patchH)
        return CloneDeltaStroke(
            sourceCenter = sourcePdfX to sourcePdfY,
            targetCenter = targetPdfX to targetPdfY,
            radiusPx = radiusPx,
            pixels = changedPixels
        )
    }

    fun undoCloneDelta(canvasBitmap: Bitmap, stroke: CloneDeltaStroke) {
        val w = canvasBitmap.width
        val h = canvasBitmap.height
        val buf = IntArray(w * h)
        canvasBitmap.getPixels(buf, 0, w, 0, 0, w, h)
        for (p in stroke.pixels) {
            if (p.x in 0 until w && p.y in 0 until h) {
                buf[p.y * w + p.x] = p.originalColor
            }
        }
        canvasBitmap.setPixels(buf, 0, w, 0, 0, w, h)
    }

    fun redoCloneDelta(canvasBitmap: Bitmap, stroke: CloneDeltaStroke) {
        val w = canvasBitmap.width
        val h = canvasBitmap.height
        val buf = IntArray(w * h)
        canvasBitmap.getPixels(buf, 0, w, 0, 0, w, h)
        for (p in stroke.pixels) {
            if (p.x in 0 until w && p.y in 0 until h) {
                buf[p.y * w + p.x] = p.newColor
            }
        }
        canvasBitmap.setPixels(buf, 0, w, 0, 0, w, h)
    }
}
