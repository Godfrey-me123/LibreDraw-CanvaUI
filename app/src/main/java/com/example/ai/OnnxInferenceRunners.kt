package com.example.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.PdfRect
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/**
 * Letterbox scaling metadata used to map MobileSAM's square 1024×1024 space back to original pixels.
 */
data class SamLetterbox(
    val scale: Float,
    val scaledWidth: Int,
    val scaledHeight: Int,
    val origWidth: Int,
    val origHeight: Int,
    val targetSize: Int
)

/**
 * Interactive MobileSAM point prompt in original image pixel coordinates.
 * [isForeground] = true emits SAM label `1f` (include); false emits `0f` (exclude).
 */
data class SamPromptPoint(
    val xPx: Int,
    val yPx: Int,
    val isForeground: Boolean
)

/**
 * Real ONNX Runtime inference runners for MobileSAM (point/box segmentation) and LaMa (inpainting).
 * Tensor preparation & post-processing functions are pure Kotlin so they can be verified in JVM tests
 * without native ONNX binaries or multi-hundred-MB weight files.
 */
object OnnxInferenceRunners {

    const val SAM_INPUT_SIZE = 1024
    const val LAMA_INPUT_SIZE = 512

    private val SAM_MEAN = floatArrayOf(123.675f, 116.28f, 103.53f)
    private val SAM_STD = floatArrayOf(58.395f, 57.12f, 57.375f)

    // ---------------------------------------------------------------------------------------------
    // MobileSAM Pure-Kotlin Tensor Prep & Post-Processing
    // ---------------------------------------------------------------------------------------------

    fun computeSamLetterbox(origW: Int, origH: Int, targetSize: Int = SAM_INPUT_SIZE): SamLetterbox {
        val safeW = origW.coerceAtLeast(1)
        val safeH = origH.coerceAtLeast(1)
        val scale = targetSize.toFloat() / maxOf(safeW, safeH).toFloat()
        val scaledW = (safeW * scale).roundToInt().coerceIn(1, targetSize)
        val scaledH = (safeH * scale).roundToInt().coerceIn(1, targetSize)
        return SamLetterbox(scale, scaledW, scaledH, safeW, safeH, targetSize)
    }

    /**
     * Converts [source] to NCHW float32 (`1 × 3 × targetSize × targetSize`) normalized with SAM
     * mean/std and zero-padded on the bottom/right to preserve aspect ratio.
     */
    fun prepareSamImageTensor(
        source: Bitmap,
        targetSize: Int = SAM_INPUT_SIZE,
        normalize: Boolean = true
    ): Pair<FloatArray, SamLetterbox> {
        val lb = computeSamLetterbox(source.width, source.height, targetSize)
        val resized = if (source.width == lb.scaledWidth && source.height == lb.scaledHeight) {
            source
        } else {
            Bitmap.createScaledBitmap(source, lb.scaledWidth, lb.scaledHeight, true)
        }
        val planeSize = targetSize * targetSize
        val data = FloatArray(3 * planeSize)
        val pixels = IntArray(lb.scaledWidth * lb.scaledHeight)
        resized.getPixels(pixels, 0, lb.scaledWidth, 0, 0, lb.scaledWidth, lb.scaledHeight)
        if (resized !== source) resized.recycle()

        for (y in 0 until lb.scaledHeight) {
            val srcRow = y * lb.scaledWidth
            val dstRow = y * targetSize
            for (x in 0 until lb.scaledWidth) {
                val px = pixels[srcRow + x]
                val r = Color.red(px).toFloat()
                val g = Color.green(px).toFloat()
                val b = Color.blue(px).toFloat()
                val idx = dstRow + x
                if (normalize) {
                    data[idx] = (r - SAM_MEAN[0]) / SAM_STD[0]
                    data[planeSize + idx] = (g - SAM_MEAN[1]) / SAM_STD[1]
                    data[2 * planeSize + idx] = (b - SAM_MEAN[2]) / SAM_STD[2]
                } else {
                    data[idx] = r
                    data[planeSize + idx] = g
                    data[2 * planeSize + idx] = b
                }
            }
        }
        return data to lb
    }

    /**
     * Converts MobileSAM mask logits (`maskW × maskH`) back to a full-resolution alpha mask bitmap
     * in `(origWidth × origHeight)` coordinates.
     */
    fun samLogitsToAlphaMask(
        logits: FloatArray,
        maskW: Int,
        maskH: Int,
        letterbox: SamLetterbox,
        threshold: Float = 0f
    ): Bitmap {
        val out = Bitmap.createBitmap(letterbox.origWidth, letterbox.origHeight, Bitmap.Config.ARGB_8888)
        if (maskW <= 0 || maskH <= 0 || logits.size < maskW * maskH) return out
        val pixels = IntArray(letterbox.origWidth * letterbox.origHeight)
        val activeW = if (maskW == letterbox.targetSize) letterbox.scaledWidth else {
            (maskW * (letterbox.scaledWidth.toFloat() / letterbox.targetSize)).roundToInt().coerceIn(1, maskW)
        }
        val activeH = if (maskH == letterbox.targetSize) letterbox.scaledHeight else {
            (maskH * (letterbox.scaledHeight.toFloat() / letterbox.targetSize)).roundToInt().coerceIn(1, maskH)
        }
        for (y in 0 until letterbox.origHeight) {
            val my = (y.toFloat() / letterbox.origHeight * activeH).toInt().coerceIn(0, maskH - 1)
            val srcRow = my * maskW
            val dstRow = y * letterbox.origWidth
            for (x in 0 until letterbox.origWidth) {
                val mx = (x.toFloat() / letterbox.origWidth * activeW).toInt().coerceIn(0, maskW - 1)
                if (logits[srcRow + mx] > threshold) {
                    pixels[dstRow + x] = Color.argb(255, 255, 255, 255)
                }
            }
        }
        out.setPixels(pixels, 0, letterbox.origWidth, 0, 0, letterbox.origWidth, letterbox.origHeight)
        return out
    }

    // ---------------------------------------------------------------------------------------------
    // LaMa Pure-Kotlin Tensor Prep & Compositing (Aspect-Preserving Letterbox + Dynamic Shapes)
    // ---------------------------------------------------------------------------------------------

    data class LamaLetterbox(
        val targetWidth: Int,
        val targetHeight: Int,
        val contentWidth: Int,
        val contentHeight: Int,
        val padLeft: Int,
        val padTop: Int,
        val origWidth: Int,
        val origHeight: Int
    )

    /**
     * Resolves LaMa input `(width, height)` from model metadata.
     * - If the model declares fixed positive `(H, W)`, honor them directly.
     * - If dimensions are dynamic (`-1` or `0`), preserve aspect ratio capped at `maxDynamicSide`
     *   and rounded up to a multiple of 8 (required by LaMa FFC downsampling stages).
     */
    fun resolveLamaTargetSize(
        origW: Int,
        origH: Int,
        declaredShape: LongArray?,
        maxDynamicSide: Int = 512
    ): Pair<Int, Int> {
        val safeW = origW.coerceAtLeast(8)
        val safeH = origH.coerceAtLeast(8)
        if (declaredShape != null && declaredShape.size >= 4) {
            val h = declaredShape[2].toInt()
            val w = declaredShape[3].toInt()
            if (h > 0 && w > 0) return w to h
        }
        val maxSide = maxOf(safeW, safeH)
        val scale = if (maxSide > maxDynamicSide) maxDynamicSide.toFloat() / maxSide.toFloat() else 1f
        val rw = (((safeW * scale + 7f) / 8f).toInt() * 8).coerceAtLeast(64)
        val rh = (((safeH * scale + 7f) / 8f).toInt() * 8).coerceAtLeast(64)
        return rw to rh
    }

    fun computeLamaLetterbox(origW: Int, origH: Int, targetW: Int, targetH: Int): LamaLetterbox {
        val safeOrigW = origW.coerceAtLeast(1)
        val safeOrigH = origH.coerceAtLeast(1)
        val scale = minOf(targetW.toFloat() / safeOrigW.toFloat(), targetH.toFloat() / safeOrigH.toFloat())
        val contentW = (safeOrigW * scale).roundToInt().coerceIn(1, targetW)
        val contentH = (safeOrigH * scale).roundToInt().coerceIn(1, targetH)
        val padLeft = (targetW - contentW) / 2
        val padTop = (targetH - contentH) / 2
        return LamaLetterbox(targetW, targetH, contentW, contentH, padLeft, padTop, safeOrigW, safeOrigH)
    }

    /**
     * Converts [source] to NCHW float32 (`1 × 3 × targetH × targetW`) normalized to `[0, 1]`,
     * preserving aspect ratio using edge-clamped padding (zero stretching / border seam artifacts).
     */
    fun prepareLamaLetterboxedImageTensor(source: Bitmap, lb: LamaLetterbox): FloatArray {
        val resized = if (source.width == lb.contentWidth && source.height == lb.contentHeight) {
            source
        } else {
            Bitmap.createScaledBitmap(source, lb.contentWidth, lb.contentHeight, true)
        }
        val srcPixels = IntArray(lb.contentWidth * lb.contentHeight)
        resized.getPixels(srcPixels, 0, lb.contentWidth, 0, 0, lb.contentWidth, lb.contentHeight)
        if (resized !== source) resized.recycle()

        val planeSize = lb.targetWidth * lb.targetHeight
        val data = FloatArray(3 * planeSize)
        for (y in 0 until lb.targetHeight) {
            val sy = (y - lb.padTop).coerceIn(0, lb.contentHeight - 1)
            val srcRow = sy * lb.contentWidth
            val dstRow = y * lb.targetWidth
            for (x in 0 until lb.targetWidth) {
                val sx = (x - lb.padLeft).coerceIn(0, lb.contentWidth - 1)
                val px = srcPixels[srcRow + sx]
                val idx = dstRow + x
                data[idx] = Color.red(px) / 255f
                data[planeSize + idx] = Color.green(px) / 255f
                data[2 * planeSize + idx] = Color.blue(px) / 255f
            }
        }
        return data
    }

    /**
     * Converts [maskBitmap] to binary NCHW float32 (`1 × 1 × targetH × targetW`) aligned with [lb],
     * with `1.0f` for hole pixels and `0.0f` for kept pixels (padded border stays `0.0f`).
     */
    fun prepareLamaLetterboxedMaskTensor(
        maskBitmap: Bitmap,
        lb: LamaLetterbox,
        dilatePx: Int = 2
    ): FloatArray {
        val resized = if (maskBitmap.width == lb.contentWidth && maskBitmap.height == lb.contentHeight) {
            maskBitmap
        } else {
            Bitmap.createScaledBitmap(maskBitmap, lb.contentWidth, lb.contentHeight, false)
        }
        val srcPixels = IntArray(lb.contentWidth * lb.contentHeight)
        resized.getPixels(srcPixels, 0, lb.contentWidth, 0, 0, lb.contentWidth, lb.contentHeight)
        if (resized !== maskBitmap) resized.recycle()

        val rawMask = FloatArray(lb.targetWidth * lb.targetHeight)
        for (y in 0 until lb.contentHeight) {
            val srcRow = y * lb.contentWidth
            val dstRow = (y + lb.padTop) * lb.targetWidth + lb.padLeft
            for (x in 0 until lb.contentWidth) {
                val px = srcPixels[srcRow + x]
                val isHole = if (Color.alpha(px) < 250) {
                    Color.alpha(px) > 64
                } else {
                    (Color.red(px) + Color.green(px) + Color.blue(px)) / 3 > 127
                }
                rawMask[dstRow + x] = if (isHole) 1f else 0f
            }
        }
        return if (dilatePx <= 0) rawMask else dilateBinaryMask(rawMask, lb.targetWidth, lb.targetHeight, dilatePx)
    }

    /**
     * Crops the active letterboxed content region from [inpaintedFull] and scales it cleanly back
     * to `(origWidth × origHeight)`.
     */
    fun unletterboxLamaOutput(inpaintedFull: Bitmap, lb: LamaLetterbox): Bitmap {
        val cropL = lb.padLeft.coerceIn(0, inpaintedFull.width - 1)
        val cropT = lb.padTop.coerceIn(0, inpaintedFull.height - 1)
        val cropW = lb.contentWidth.coerceIn(1, inpaintedFull.width - cropL)
        val cropH = lb.contentHeight.coerceIn(1, inpaintedFull.height - cropT)
        val cropped = Bitmap.createBitmap(inpaintedFull, cropL, cropT, cropW, cropH)
        return if (cropW == lb.origWidth && cropH == lb.origHeight) {
            cropped
        } else {
            val scaled = Bitmap.createScaledBitmap(cropped, lb.origWidth, lb.origHeight, true)
            if (scaled !== cropped) cropped.recycle()
            scaled
        }
    }

    /**
     * Converts [source] to NCHW float32 (`1 × 3 × targetSize × targetSize`) normalized to `[0, 1]`.
     */
    fun prepareLamaImageTensor(source: Bitmap, targetSize: Int = LAMA_INPUT_SIZE): FloatArray {
        val resized = if (source.width == targetSize && source.height == targetSize) {
            source
        } else {
            Bitmap.createScaledBitmap(source, targetSize, targetSize, true)
        }
        val planeSize = targetSize * targetSize
        val data = FloatArray(3 * planeSize)
        val pixels = IntArray(planeSize)
        resized.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
        if (resized !== source) resized.recycle()

        for (i in 0 until planeSize) {
            val px = pixels[i]
            data[i] = Color.red(px) / 255f
            data[planeSize + i] = Color.green(px) / 255f
            data[2 * planeSize + i] = Color.blue(px) / 255f
        }
        return data
    }

    /**
     * Converts [maskBitmap] (alpha > 64 indicates region to erase/inpaint) to binary NCHW float32
     * (`1 × 1 × targetSize × targetSize`) with `1.0f` for masked holes and `0.0f` for preserved pixels.
     */
    fun prepareLamaMaskTensor(maskBitmap: Bitmap, targetSize: Int = LAMA_INPUT_SIZE, dilatePx: Int = 2): FloatArray {
        val resized = if (maskBitmap.width == targetSize && maskBitmap.height == targetSize) {
            maskBitmap
        } else {
            Bitmap.createScaledBitmap(maskBitmap, targetSize, targetSize, false)
        }
        val pixels = IntArray(targetSize * targetSize)
        resized.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
        if (resized !== maskBitmap) resized.recycle()

        val rawMask = FloatArray(targetSize * targetSize)
        for (i in pixels.indices) {
            val px = pixels[i]
            val isHole = if (Color.alpha(px) < 250) {
                Color.alpha(px) > 64
            } else {
                // Support opaque grayscale masks (white = hole, black = keep)
                (Color.red(px) + Color.green(px) + Color.blue(px)) / 3 > 127
            }
            rawMask[i] = if (isHole) 1f else 0f
        }
        if (dilatePx <= 0) return rawMask
        return dilateBinaryMask(rawMask, targetSize, targetSize, dilatePx)
    }

    private fun dilateBinaryMask(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var hit = false
                var dy = -radius
                while (dy <= radius && !hit) {
                    val ny = y + dy
                    if (ny in 0 until h) {
                        val row = ny * w
                        var dx = -radius
                        while (dx <= radius && !hit) {
                            val nx = x + dx
                            if (nx in 0 until w && src[row + nx] > 0.5f) {
                                hit = true
                            }
                            dx++
                        }
                    }
                    dy++
                }
                out[y * w + x] = if (hit) 1f else 0f
            }
        }
        return out
    }

    /**
     * Converts LaMa NCHW float32 output (`3 × H × W`) into an ARGB_8888 Bitmap.
     * Auto-detects `[0..1]` vs `[0..255]` output ranges across popular LaMa ONNX exports.
     */
    fun decodeLamaOutputToBitmap(data: FloatArray, width: Int, height: Int): Bitmap {
        val planeSize = width * height
        var maxVal = 0f
        val sampleStep = (data.size / 1024).coerceAtLeast(1)
        var i = 0
        while (i < data.size) {
            if (data[i] > maxVal) maxVal = data[i]
            i += sampleStep
        }
        val scale = if (maxVal <= 1.5f) 255f else 1f
        val pixels = IntArray(planeSize)
        for (p in 0 until planeSize) {
            val r = (data[p] * scale).roundToInt().coerceIn(0, 255)
            val g = (data[planeSize + p] * scale).roundToInt().coerceIn(0, 255)
            val b = (data[2 * planeSize + p] * scale).roundToInt().coerceIn(0, 255)
            pixels[p] = Color.rgb(r, g, b)
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    /**
     * Composites [inpainted] ONLY inside masked hole pixels of [original], preserving every
     * unmasked pixel byte-for-byte.
     */
    fun compositeInpaintedRegion(
        original: Bitmap,
        inpainted: Bitmap,
        maskBitmap: Bitmap,
        dilatePx: Int = 2
    ): Bitmap {
        val w = original.width
        val h = original.height
        val scaledInpaint = if (inpainted.width == w && inpainted.height == h) {
            inpainted
        } else {
            Bitmap.createScaledBitmap(inpainted, w, h, true)
        }
        val scaledMask = if (maskBitmap.width == w && maskBitmap.height == h) {
            maskBitmap
        } else {
            Bitmap.createScaledBitmap(maskBitmap, w, h, false)
        }

        val origPixels = IntArray(w * h)
        val inpPixels = IntArray(w * h)
        val maskPixels = IntArray(w * h)
        original.getPixels(origPixels, 0, w, 0, 0, w, h)
        scaledInpaint.getPixels(inpPixels, 0, w, 0, 0, w, h)
        scaledMask.getPixels(maskPixels, 0, w, 0, 0, w, h)
        if (scaledInpaint !== inpainted) scaledInpaint.recycle()
        if (scaledMask !== maskBitmap) scaledMask.recycle()

        val binary = FloatArray(w * h) { idx ->
            val px = maskPixels[idx]
            val hole = if (Color.alpha(px) < 250) Color.alpha(px) > 64 else Color.red(px) > 127
            if (hole) 1f else 0f
        }
        val effective = if (dilatePx > 0) dilateBinaryMask(binary, w, h, dilatePx) else binary

        val outPixels = IntArray(w * h) { idx ->
            if (effective[idx] > 0.5f) inpPixels[idx] else origPixels[idx]
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPixels, 0, w, 0, 0, w, h)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Real MobileSAM OrtSession Execution
    // ---------------------------------------------------------------------------------------------

    /**
     * Encodes arbitrary combinations of positive (`1f`), negative (`0f`), and optional box
     * (`2f`, `3f`) prompts into MobileSAM decoder coordinate/label tensors.
     */
    fun prepareSamPromptTensors(
        letterbox: SamLetterbox,
        points: List<SamPromptPoint>,
        boxPx: PdfRect? = null
    ): Triple<FloatArray, FloatArray, Int> {
        val total = points.size + if (boxPx != null) 2 else 0
        require(total > 0) { "MobileSAM requires at least one point or box prompt." }
        val coords = FloatArray(total * 2)
        val labels = FloatArray(total)
        var i = 0
        for (pt in points) {
            val cx = pt.xPx.coerceIn(0, letterbox.origWidth - 1)
            val cy = pt.yPx.coerceIn(0, letterbox.origHeight - 1)
            coords[i * 2] = cx * letterbox.scale
            coords[i * 2 + 1] = cy * letterbox.scale
            labels[i] = if (pt.isForeground) 1f else 0f
            i++
        }
        if (boxPx != null) {
            coords[i * 2] = boxPx.left.coerceIn(0f, letterbox.origWidth.toFloat()) * letterbox.scale
            coords[i * 2 + 1] = boxPx.top.coerceIn(0f, letterbox.origHeight.toFloat()) * letterbox.scale
            labels[i] = 2f
            i++
            coords[i * 2] = boxPx.right.coerceIn(0f, letterbox.origWidth.toFloat()) * letterbox.scale
            coords[i * 2 + 1] = boxPx.bottom.coerceIn(0f, letterbox.origHeight.toFloat()) * letterbox.scale
            labels[i] = 3f
        }
        return Triple(coords, labels, total)
    }

    fun runMobileSamPoint(
        sourceBitmap: Bitmap,
        seedX: Int,
        seedY: Int,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Result<SegmentationResult> {
        return runMobileSamPrompts(
            sourceBitmap = sourceBitmap,
            points = listOf(SamPromptPoint(seedX, seedY, isForeground = true)),
            boxPx = null,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt
        )
    }

    fun runMobileSamBox(
        sourceBitmap: Bitmap,
        leftPx: Int,
        topPx: Int,
        rightPx: Int,
        bottomPx: Int,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Result<SegmentationResult> {
        return runMobileSamPrompts(
            sourceBitmap = sourceBitmap,
            points = emptyList(),
            boxPx = PdfRect(leftPx.toFloat(), topPx.toFloat(), rightPx.toFloat(), bottomPx.toFloat()),
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt
        )
    }

    fun runMobileSamPrompts(
        sourceBitmap: Bitmap,
        points: List<SamPromptPoint>,
        boxPx: PdfRect? = null,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Result<SegmentationResult> {
        if (points.isEmpty() && boxPx == null) {
            return Result.failure(IllegalArgumentException("Provide at least one point or box prompt for MobileSAM."))
        }
        val lb = computeSamLetterbox(sourceBitmap.width, sourceBitmap.height, SAM_INPUT_SIZE)
        val (coords, labels, numPoints) = prepareSamPromptTensors(lb, points, boxPx)
        return executeMobileSam(sourceBitmap, lb, coords, labels, numPoints, pageWidthPt, pageHeightPt)
    }

    private fun executeMobileSam(
        sourceBitmap: Bitmap,
        lb: SamLetterbox,
        pointCoords: FloatArray,
        pointLabels: FloatArray,
        numPoints: Int,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Result<SegmentationResult> {
        if (!OnnxModelManager.isModelReady(OnnxModelSlot.MOBILE_SAM_ENCODER) ||
            !OnnxModelManager.isModelReady(OnnxModelSlot.MOBILE_SAM_DECODER)
        ) {
            return Result.failure(IllegalStateException("MobileSAM encoder/decoder ONNX models are not installed."))
        }
        val env = OnnxModelManager.getEnvironmentOrNull()
            ?: return Result.failure(IllegalStateException("ONNX Runtime is unavailable on this device."))

        return try {
            // 1. Run encoder inside refcounted session lock (never closed mid-inference)
            val embedding: Pair<FloatArray, LongArray> = OnnxModelManager.withSession(OnnxModelSlot.MOBILE_SAM_ENCODER) { encoderSession ->
                val (encInputName, encRank) = selectImageInput(encoderSession)
                val (imgData, _) = prepareSamImageTensor(sourceBitmap, lb.targetSize, normalize = true)
                val encShape = if (encRank == 3) {
                    longArrayOf(lb.targetSize.toLong(), lb.targetSize.toLong(), 3L)
                } else {
                    longArrayOf(1L, 3L, lb.targetSize.toLong(), lb.targetSize.toLong())
                }
                val encoderTensorData = if (encRank == 3) {
                    nchwToHwc(imgData, lb.targetSize, lb.targetSize)
                } else {
                    imgData
                }
                OnnxTensor.createTensor(env, FloatBuffer.wrap(encoderTensorData), encShape).use { imgTensor ->
                    encoderSession.run(mapOf(encInputName to imgTensor)).use { result ->
                        extractFloatTensor(result[0])
                    }
                }
            } ?: return Result.failure(IllegalStateException("MobileSAM encoder failed to produce an embedding."))

            // Release encoder session before loading decoder to minimize peak mobile RAM
            OnnxModelManager.releaseSessionIfIdle()

            // 2. Run decoder inside refcounted session lock
            var iouScore = 0.85f
            val maskLogits: Pair<FloatArray, LongArray> = OnnxModelManager.withSession(OnnxModelSlot.MOBILE_SAM_DECODER) { decoderSession ->
                val inputs = mutableMapOf<String, OnnxTensor>()
                try {
                    for (name in decoderSession.inputNames) {
                        val lower = name.lowercase()
                        when {
                            "embed" in lower -> {
                                inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(embedding.first), embedding.second)
                            }
                            "coord" in lower -> {
                                inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(pointCoords), longArrayOf(1L, numPoints.toLong(), 2L))
                            }
                            "label" in lower -> {
                                inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(pointLabels), longArrayOf(1L, numPoints.toLong()))
                            }
                            "has_mask" in lower -> {
                                inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(0f)), longArrayOf(1L))
                            }
                            "mask_input" in lower -> {
                                val blank = FloatArray(1 * 1 * 256 * 256)
                                inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(blank), longArrayOf(1L, 1L, 256L, 256L))
                            }
                            "orig_im_size" in lower || "im_size" in lower -> {
                                val sizeArr = floatArrayOf(sourceBitmap.height.toFloat(), sourceBitmap.width.toFloat())
                                inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(sizeArr), longArrayOf(2L))
                            }
                        }
                    }
                    decoderSession.run(inputs).use { result ->
                        val logits = extractFloatTensor(result[0])
                        if (result.size() > 1) {
                            extractFloatTensor(result[1])?.first?.firstOrNull()?.let {
                                if (it.isFinite()) iouScore = it.coerceIn(0.1f, 0.99f)
                            }
                        }
                        logits
                    }
                } finally {
                    inputs.values.forEach { runCatching { it.close() } }
                }
            } ?: return Result.failure(IllegalStateException("MobileSAM decoder failed to produce a mask."))

            val shape = maskLogits.second
            val maskH = shape.getOrNull(shape.size - 2)?.toInt() ?: lb.targetSize
            val maskW = shape.getOrNull(shape.size - 1)?.toInt() ?: lb.targetSize
            val singleMaskSize = maskW * maskH
            val maskSlice = if (maskLogits.first.size >= singleMaskSize) {
                maskLogits.first.copyOfRange(0, singleMaskSize)
            } else {
                maskLogits.first
            }

            val alphaMask = samLogitsToAlphaMask(maskSlice, maskW, maskH, lb, threshold = 0f)
            val boundsResult = extractCutoutFromMask(sourceBitmap, alphaMask, pageWidthPt, pageHeightPt)
                ?: return Result.failure(IllegalStateException("MobileSAM produced an empty mask."))

            Result.success(
                SegmentationResult(
                    alphaMaskFullRes = alphaMask,
                    extractedTransparentBitmap = boundsResult.first,
                    boundingBoxPdf = boundsResult.second,
                    foregroundPixelCount = boundsResult.third,
                    confidence = iouScore,
                    backendUsed = "MobileSAM ONNX"
                )
            )
        } catch (oom: OutOfMemoryError) {
            System.gc()
            val msg = "Out of memory during MobileSAM inference"
            OnnxModelManager.recordInferenceFailure(OnnxModelSlot.MOBILE_SAM_ENCODER, msg)
            Result.failure(IllegalStateException(msg, oom))
        } catch (t: Throwable) {
            OnnxModelManager.recordInferenceFailure(OnnxModelSlot.MOBILE_SAM_DECODER, t.message ?: t.javaClass.simpleName)
            Result.failure(t)
        } finally {
            OnnxModelManager.releaseSessionIfIdle()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Real LaMa OrtSession Execution
    // ---------------------------------------------------------------------------------------------

    fun runLamaInpaint(
        sourceBitmap: Bitmap,
        maskBitmap: Bitmap,
        dilatePx: Int = 2
    ): Result<Bitmap> {
        if (!OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT)) {
            return Result.failure(IllegalStateException("LaMa ONNX model is not installed."))
        }
        val env = OnnxModelManager.getEnvironmentOrNull()
            ?: return Result.failure(IllegalStateException("ONNX Runtime is unavailable on this device."))

        return try {
            var resolvedTargetW = LAMA_INPUT_SIZE
            var resolvedTargetH = LAMA_INPUT_SIZE
            var resolvedLb: LamaLetterbox? = null
            val outputData: Pair<FloatArray, LongArray> = OnnxModelManager.withSession(OnnxModelSlot.LAMA_INPAINT) { session ->
                val names = session.inputNames.toList()
                val maskName = names.firstOrNull { "mask" in it.lowercase() } ?: names.getOrNull(1)
                    ?: throw IllegalStateException("LaMa ONNX model does not expose a mask input.")
                val imageName = names.firstOrNull { it != maskName && ("image" in it.lowercase() || "img" in it.lowercase()) }
                    ?: names.firstOrNull { it != maskName }
                    ?: throw IllegalStateException("LaMa ONNX model does not expose an image input.")

                val imgInfo = session.inputInfo[imageName]?.info as? TensorInfo
                val (targetW, targetH) = resolveLamaTargetSize(
                    origW = sourceBitmap.width,
                    origH = sourceBitmap.height,
                    declaredShape = imgInfo?.shape
                )
                resolvedTargetW = targetW
                resolvedTargetH = targetH
                val lb = computeLamaLetterbox(sourceBitmap.width, sourceBitmap.height, targetW, targetH)
                resolvedLb = lb
                val imgTensorData = prepareLamaLetterboxedImageTensor(sourceBitmap, lb)
                val maskTensorData = prepareLamaLetterboxedMaskTensor(maskBitmap, lb, dilatePx)

                val imgShape = longArrayOf(1L, 3L, targetH.toLong(), targetW.toLong())
                val maskShape = longArrayOf(1L, 1L, targetH.toLong(), targetW.toLong())

                OnnxTensor.createTensor(env, FloatBuffer.wrap(imgTensorData), imgShape).use { imgTensor ->
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(maskTensorData), maskShape).use { maskTensor ->
                        session.run(mapOf(imageName to imgTensor, maskName to maskTensor)).use { result ->
                            extractFloatTensor(result[0])
                        }
                    }
                }
            } ?: return Result.failure(IllegalStateException("Failed to run LaMa ONNX session."))

            val lb = resolvedLb ?: computeLamaLetterbox(sourceBitmap.width, sourceBitmap.height, resolvedTargetW, resolvedTargetH)
            val shape = outputData.second
            val outH = shape.getOrNull(shape.size - 2)?.toInt() ?: resolvedTargetH
            val outW = shape.getOrNull(shape.size - 1)?.toInt() ?: resolvedTargetW
            val inpaintedFull = decodeLamaOutputToBitmap(outputData.first, outW, outH)
            val unboxed = if (outW == resolvedTargetW && outH == resolvedTargetH) {
                unletterboxLamaOutput(inpaintedFull, lb)
            } else {
                val rescaled = Bitmap.createScaledBitmap(inpaintedFull, resolvedTargetW, resolvedTargetH, true)
                val cropped = unletterboxLamaOutput(rescaled, lb)
                if (rescaled !== inpaintedFull) rescaled.recycle()
                cropped
            }
            if (unboxed !== inpaintedFull) inpaintedFull.recycle()
            val composited = compositeInpaintedRegion(sourceBitmap, unboxed, maskBitmap, dilatePx)
            unboxed.recycle()
            Result.success(composited)
        } catch (oom: OutOfMemoryError) {
            System.gc()
            val msg = "Out of memory during LaMa inpainting"
            OnnxModelManager.recordInferenceFailure(OnnxModelSlot.LAMA_INPAINT, msg)
            Result.failure(IllegalStateException(msg, oom))
        } catch (t: Throwable) {
            OnnxModelManager.recordInferenceFailure(OnnxModelSlot.LAMA_INPAINT, t.message ?: t.javaClass.simpleName)
            Result.failure(t)
        } finally {
            OnnxModelManager.releaseSessionIfIdle()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun selectImageInput(session: OrtSession): Pair<String, Int> {
        val name = session.inputNames.firstOrNull() ?: "input"
        val info = session.inputInfo[name]?.info as? TensorInfo
        val rank = info?.shape?.size ?: 4
        return name to rank
    }

    private fun nchwToHwc(nchw: FloatArray, w: Int, h: Int): FloatArray {
        val plane = w * h
        val hwc = FloatArray(plane * 3)
        for (i in 0 until plane) {
            hwc[i * 3] = nchw[i]
            hwc[i * 3 + 1] = nchw[plane + i]
            hwc[i * 3 + 2] = nchw[2 * plane + i]
        }
        return hwc
    }

    private fun extractFloatTensor(value: OnnxValue?): Pair<FloatArray, LongArray>? {
        val tensor = value as? OnnxTensor ?: return null
        val shape = tensor.info?.shape ?: return null
        val buf = tensor.floatBuffer ?: return null
        val dup = buf.duplicate()
        val arr = FloatArray(dup.remaining())
        dup.get(arr)
        return arr to shape
    }

    private fun extractCutoutFromMask(
        source: Bitmap,
        alphaMask: Bitmap,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Triple<Bitmap, PdfRect, Int>? {
        val w = source.width
        val h = source.height
        val maskPx = IntArray(w * h)
        alphaMask.getPixels(maskPx, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        var count = 0
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (Color.alpha(maskPx[row + x]) > 64) {
                    count++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (count == 0 || maxX < minX || maxY < minY) return null
        val cw = (maxX - minX + 1).coerceAtLeast(1)
        val ch = (maxY - minY + 1).coerceAtLeast(1)
        val srcCrop = IntArray(cw * ch)
        source.getPixels(srcCrop, 0, cw, minX, minY, cw, ch)
        val outPixels = IntArray(cw * ch)
        for (py in 0 until ch) {
            val srcRow = py * cw
            val mRow = (minY + py) * w + minX
            for (px in 0 until cw) {
                val c = srcCrop[srcRow + px]
                val a = Color.alpha(maskPx[mRow + px])
                outPixels[srcRow + px] = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
            }
        }
        val cutout = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPixels, 0, cw, 0, 0, cw, ch)
        }
        val sx = pageWidthPt / w.toFloat()
        val sy = pageHeightPt / h.toFloat()
        val boundsPdf = PdfRect(
            left = minX * sx,
            top = minY * sy,
            right = (maxX + 1) * sx,
            bottom = (maxY + 1) * sy
        )
        return Triple(cutout, boundsPdf, count)
    }
}
