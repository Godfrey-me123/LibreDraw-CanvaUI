package com.example.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import com.example.model.PdfRect
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PaddleOcrDetPreprocessInfo(
    val resizedWidth: Int,
    val resizedHeight: Int,
    val origWidth: Int,
    val origHeight: Int,
    val scaleX: Float,
    val scaleY: Float
)

data class PaddleOcrBox(
    val leftPx: Int,
    val topPx: Int,
    val rightPx: Int,
    val bottomPx: Int,
    val confidence: Float,
    val rotated90: Boolean = false
) {
    val widthPx: Int get() = (rightPx - leftPx).coerceAtLeast(1)
    val heightPx: Int get() = (bottomPx - topPx).coerceAtLeast(1)
}

data class PaddleOcrLine(
    val text: String,
    val confidence: Float,
    val boundsPx: PaddleOcrBox,
    val boundsPdf: PdfRect,
    val columnIndex: Int = 0
)

data class PaddleOcrPageResult(
    val lines: List<PaddleOcrLine>,
    val engineUsed: String = "PaddleOCR ONNX",
    val detectedBoxCount: Int,
    val warnings: List<String> = emptyList()
)

/**
 * Full PP-OCRv4 / PaddleOCR ONNX pipeline:
 * 1. DBNet detection preprocessing (aspect-preserving resize to multiples of 32, ImageNet norm)
 * 2. DBNet probability map post-processing (threshold, connected components, box score, unclip)
 * 3. Line cropping & orientation check (90° rotation for vertical text boxes)
 * 4. CRNN/SVTR recognition preprocessing & CTC greedy dictionary decoding with softmax confidence
 * 5. Multi-column aware reading-order sorting & page-point coordinate mapping
 *
 * All tensor prep, DBNet decoding, CTC decoding, orientation, and reading-order functions are
 * pure Kotlin so they can be rigorously unit-tested without bundling multi-MB ONNX weight files.
 */
object PaddleOcrEngine {

    const val DEFAULT_MAX_DET_SIDE = 960
    const val DEFAULT_REC_HEIGHT = 48
    const val DEFAULT_MAX_REC_WIDTH = 640
    const val DICT_FILENAME = "ppocr_keys_v1.txt"

    private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    // ---------------------------------------------------------------------------------------------
    // 1. Detection Preprocessing
    // ---------------------------------------------------------------------------------------------

    fun computeDetDimensions(
        origW: Int,
        origH: Int,
        maxSideLen: Int = DEFAULT_MAX_DET_SIDE
    ): PaddleOcrDetPreprocessInfo {
        val safeW = origW.coerceAtLeast(1)
        val safeH = origH.coerceAtLeast(1)
        val maxSide = max(safeW, safeH)
        val ratio = if (maxSide > maxSideLen) maxSideLen.toFloat() / maxSide.toFloat() else 1f
        val rw = (((safeW * ratio) / 32f).roundToInt() * 32).coerceAtLeast(32)
        val rh = (((safeH * ratio) / 32f).roundToInt() * 32).coerceAtLeast(32)
        return PaddleOcrDetPreprocessInfo(
            resizedWidth = rw,
            resizedHeight = rh,
            origWidth = safeW,
            origHeight = safeH,
            scaleX = safeW.toFloat() / rw.toFloat(),
            scaleY = safeH.toFloat() / rh.toFloat()
        )
    }

    /**
     * Converts [source] to NCHW float32 (`1 × 3 × H × W`) normalized with ImageNet mean/std.
     */
    fun prepareDetTensor(
        source: Bitmap,
        maxSideLen: Int = DEFAULT_MAX_DET_SIDE
    ): Pair<FloatArray, PaddleOcrDetPreprocessInfo> {
        val info = computeDetDimensions(source.width, source.height, maxSideLen)
        val resized = if (source.width == info.resizedWidth && source.height == info.resizedHeight) {
            source
        } else {
            Bitmap.createScaledBitmap(source, info.resizedWidth, info.resizedHeight, true)
        }
        val plane = info.resizedWidth * info.resizedHeight
        val out = FloatArray(3 * plane)
        val pixels = IntArray(plane)
        resized.getPixels(pixels, 0, info.resizedWidth, 0, 0, info.resizedWidth, info.resizedHeight)
        if (resized !== source) resized.recycle()

        for (i in 0 until plane) {
            val px = pixels[i]
            val r = (Color.red(px) / 255f - DET_MEAN[0]) / DET_STD[0]
            val g = (Color.green(px) / 255f - DET_MEAN[1]) / DET_STD[1]
            val b = (Color.blue(px) / 255f - DET_MEAN[2]) / DET_STD[2]
            out[i] = r
            out[plane + i] = g
            out[2 * plane + i] = b
        }
        return out to info
    }

    // ---------------------------------------------------------------------------------------------
    // 2. DBNet Post-Processing (Probability Map → Unclipped Original-Coord Boxes)
    // ---------------------------------------------------------------------------------------------

    fun decodeDbNetProbabilityMap(
        probMap: FloatArray,
        mapW: Int,
        mapH: Int,
        info: PaddleOcrDetPreprocessInfo,
        pixelThreshold: Float = 0.3f,
        boxScoreThreshold: Float = 0.5f,
        unclipRatio: Float = 1.5f,
        minBoxSidePx: Int = 4
    ): List<PaddleOcrBox> {
        if (mapW <= 0 || mapH <= 0 || probMap.size < mapW * mapH) return emptyList()
        val total = mapW * mapH
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val boxes = mutableListOf<PaddleOcrBox>()

        val sx = info.origWidth.toFloat() / mapW.toFloat()
        val sy = info.origHeight.toFloat() / mapH.toFloat()

        for (y in 0 until mapH) {
            val row = y * mapW
            for (x in 0 until mapW) {
                val startIdx = row + x
                if (visited[startIdx] || probMap[startIdx] < pixelThreshold) continue

                // BFS connected component
                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true

                var minX = x
                var maxX = x
                var minY = y
                var maxY = y
                var scoreSum = 0f
                var count = 0

                while (head < tail) {
                    val idx = queue[head++]
                    val cy = idx / mapW
                    val cx = idx % mapW
                    scoreSum += probMap[idx]
                    count++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    // 4-connected neighbors
                    if (cx > 0) {
                        val n = idx - 1
                        if (!visited[n] && probMap[n] >= pixelThreshold) {
                            visited[n] = true; queue[tail++] = n
                        }
                    }
                    if (cx + 1 < mapW) {
                        val n = idx + 1
                        if (!visited[n] && probMap[n] >= pixelThreshold) {
                            visited[n] = true; queue[tail++] = n
                        }
                    }
                    if (cy > 0) {
                        val n = idx - mapW
                        if (!visited[n] && probMap[n] >= pixelThreshold) {
                            visited[n] = true; queue[tail++] = n
                        }
                    }
                    if (cy + 1 < mapH) {
                        val n = idx + mapW
                        if (!visited[n] && probMap[n] >= pixelThreshold) {
                            visited[n] = true; queue[tail++] = n
                        }
                    }
                }

                if (count < 4) continue
                val meanScore = scoreSum / count.toFloat()
                if (meanScore < boxScoreThreshold) continue

                // DBNet unclip expansion proportional to area / perimeter
                val bw = (maxX - minX + 1).toFloat()
                val bh = (maxY - minY + 1).toFloat()
                val perimeter = 2f * (bw + bh)
                val expand = if (perimeter > 0f) (bw * bh * unclipRatio) / perimeter else 0f
                val padX = (expand * 0.45f).coerceAtLeast(1f)
                val padY = (expand * 0.45f).coerceAtLeast(1f)

                val l = ((minX - padX) * sx).roundToInt().coerceIn(0, info.origWidth - 1)
                val t = ((minY - padY) * sy).roundToInt().coerceIn(0, info.origHeight - 1)
                val r = ((maxX + 1 + padX) * sx).roundToInt().coerceIn(l + 1, info.origWidth)
                val b = ((maxY + 1 + padY) * sy).roundToInt().coerceIn(t + 1, info.origHeight)

                if ((r - l) < minBoxSidePx || (b - t) < minBoxSidePx) continue
                boxes.add(
                    PaddleOcrBox(
                        leftPx = l,
                        topPx = t,
                        rightPx = r,
                        bottomPx = b,
                        confidence = meanScore.coerceIn(0f, 1f),
                        rotated90 = (b - t) > (r - l) * 1.6f
                    )
                )
            }
        }
        return boxes
    }

    // ---------------------------------------------------------------------------------------------
    // 3. Crop, Orientation Correction & Recognition Preprocessing
    // ---------------------------------------------------------------------------------------------

    fun cropAndOrientTextLine(source: Bitmap, box: PaddleOcrBox, paddingPx: Int = 2): Bitmap {
        val l = (box.leftPx - paddingPx).coerceIn(0, source.width - 1)
        val t = (box.topPx - paddingPx).coerceIn(0, source.height - 1)
        val r = (box.rightPx + paddingPx).coerceIn(l + 1, source.width)
        val b = (box.bottomPx + paddingPx).coerceIn(t + 1, source.height)
        val crop = Bitmap.createBitmap(source, l, t, r - l, b - t)
        return if (box.rotated90 || crop.height > crop.width * 1.6f) {
            val mat = Matrix().apply { postRotate(-90f) }
            val rotated = Bitmap.createBitmap(crop, 0, 0, crop.width, crop.height, mat, true)
            if (rotated !== crop) crop.recycle()
            rotated
        } else {
            crop
        }
    }

    /**
     * Converts a cropped line bitmap to PP-OCRv4 recognition NCHW float32 tensor (`1 × 3 × recH × recW`)
     * normalized to `[-1, 1]`. Preserves aspect ratio and zero-pads the right side if needed.
     */
    fun prepareRecTensor(
        lineCrop: Bitmap,
        recHeight: Int = DEFAULT_REC_HEIGHT,
        maxRecWidth: Int = DEFAULT_MAX_REC_WIDTH
    ): Triple<FloatArray, Int, Int> {
        val aspect = lineCrop.width.toFloat() / lineCrop.height.coerceAtLeast(1).toFloat()
        val targetW = (recHeight * aspect).roundToInt().coerceIn(8, maxRecWidth)
        val resized = if (lineCrop.width == targetW && lineCrop.height == recHeight) {
            lineCrop
        } else {
            Bitmap.createScaledBitmap(lineCrop, targetW, recHeight, true)
        }
        val plane = recHeight * targetW
        val data = FloatArray(3 * plane)
        val pixels = IntArray(plane)
        resized.getPixels(pixels, 0, targetW, 0, 0, targetW, recHeight)
        if (resized !== lineCrop) resized.recycle()

        for (i in 0 until plane) {
            val px = pixels[i]
            data[i] = (Color.red(px) / 255f - 0.5f) / 0.5f
            data[plane + i] = (Color.green(px) / 255f - 0.5f) / 0.5f
            data[2 * plane + i] = (Color.blue(px) / 255f - 0.5f) / 0.5f
        }
        return Triple(data, recHeight, targetW)
    }

    // ---------------------------------------------------------------------------------------------
    // 4. CTC Greedy Dictionary Decoding
    // ---------------------------------------------------------------------------------------------

    /**
     * Decodes a PP-OCRv4 recognition output tensor of shape `[timeSteps, vocabSize]` using
     * CTC greedy decoding: collapses consecutive duplicates, skips blank index `0`, maps
     * remaining indices via [dictionary] (`index 1..dictionary.size`), and returns `(text, confidence)`.
     */
    fun decodeCtcGreedy(
        logitsOrProbs: FloatArray,
        timeSteps: Int,
        vocabSize: Int,
        dictionary: List<String>,
        blankIndex: Int = 0
    ): Pair<String, Float> {
        if (timeSteps <= 0 || vocabSize <= 1 || logitsOrProbs.size < timeSteps * vocabSize) {
            return "" to 0f
        }
        // Check if values already look like probabilities [0,1] summing near 1
        var row0Sum = 0f
        var anyNegative = false
        for (c in 0 until vocabSize) {
            val v = logitsOrProbs[c]
            if (v < -1e-4f || v > 1.001f) anyNegative = true
            row0Sum += v
        }
        val isProb = !anyNegative && abs(row0Sum - 1f) < 0.08f

        val sb = StringBuilder()
        var prevIdx = -1
        var confSum = 0f
        var emittedCount = 0

        for (t in 0 until timeSteps) {
            val offset = t * vocabSize
            var bestIdx = 0
            var bestVal = Float.NEGATIVE_INFINITY
            for (c in 0 until vocabSize) {
                val v = logitsOrProbs[offset + c]
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
            }
            if (bestIdx != blankIndex && bestIdx != prevIdx) {
                val charIdx = bestIdx - 1
                if (charIdx in dictionary.indices) {
                    val token = dictionary[charIdx]
                    sb.append(token)
                    val prob = if (isProb) {
                        bestVal.coerceIn(0f, 1f)
                    } else {
                        // Compute softmax confidence for winning index
                        var expSum = 0f
                        for (c in 0 until vocabSize) {
                            expSum += exp((logitsOrProbs[offset + c] - bestVal).coerceIn(-40f, 0f))
                        }
                        (1f / expSum.coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
                    }
                    confSum += prob
                    emittedCount++
                }
            }
            prevIdx = bestIdx
        }

        val text = sb.toString().trim()
        val avgConf = if (emittedCount > 0 && text.isNotEmpty()) {
            (confSum / emittedCount.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        return text to avgConf
    }

    // ---------------------------------------------------------------------------------------------
    // 5. Coordinate Mapping & Column-Aware Reading Order
    // ---------------------------------------------------------------------------------------------

    fun mapBoxToPagePoints(
        box: PaddleOcrBox,
        imageWidthPx: Int,
        imageHeightPx: Int,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): PdfRect {
        val sx = pageWidthPt / imageWidthPx.coerceAtLeast(1).toFloat()
        val sy = pageHeightPt / imageHeightPx.coerceAtLeast(1).toFloat()
        return PdfRect(
            left = box.leftPx * sx,
            top = box.topPx * sy,
            right = box.rightPx * sx,
            bottom = box.bottomPx * sy
        )
    }

    /**
     * Groups lines into columns when there is a clear vertical whitespace gutter separating
     * non-spanning text boxes, then sorts left-to-right by column and top-to-bottom within
     * each column (keeping line-aligned elements ordered left-to-right).
     */
    fun sortColumnAwareReadingOrder(
        lines: List<PaddleOcrLine>,
        pageWidthPt: Float
    ): List<PaddleOcrLine> {
        if (lines.size <= 1) return lines
        val safeW = pageWidthPt.coerceAtLeast(1f)
        // Find horizontal bins occupied by narrow lines (< 60% of page width)
        val narrowLines = lines.filter { it.boundsPdf.width < safeW * 0.55f }
        if (narrowLines.size < 4) {
            return sortRowMajor(lines)
        }

        val bins = 64
        val coverage = IntArray(bins)
        for (line in narrowLines) {
            val b0 = ((line.boundsPdf.left / safeW) * bins).toInt().coerceIn(0, bins - 1)
            val b1 = ((line.boundsPdf.right / safeW) * bins).toInt().coerceIn(0, bins - 1)
            for (b in b0..b1) coverage[b]++
        }

        // Detect an empty gutter in the central band [25%..75%]
        var gutterStart = -1
        var bestGutterLen = 0
        var bestGutterMid = -1
        val startBin = (bins * 0.25f).toInt()
        val endBin = (bins * 0.75f).toInt()
        for (b in startBin..endBin) {
            if (coverage[b] == 0) {
                if (gutterStart == -1) gutterStart = b
                val len = b - gutterStart + 1
                if (len > bestGutterLen) {
                    bestGutterLen = len
                    bestGutterMid = (gutterStart + b) / 2
                }
            } else {
                gutterStart = -1
            }
        }

        if (bestGutterLen < 2 || bestGutterMid < 0) {
            return sortRowMajor(lines)
        }

        val splitX = (bestGutterMid.toFloat() / bins.toFloat()) * safeW
        // Full-width headers above columns come first, then left column, then right column, then full-width footers
        val colTopMinY = narrowLines.minOf { it.boundsPdf.top }
        val colBottomMaxY = narrowLines.maxOf { it.boundsPdf.bottom }
        val headers = mutableListOf<PaddleOcrLine>()
        val leftCol = mutableListOf<PaddleOcrLine>()
        val rightCol = mutableListOf<PaddleOcrLine>()
        val footers = mutableListOf<PaddleOcrLine>()

        for (line in lines) {
            val isWide = line.boundsPdf.width >= safeW * 0.55f
            val centerX = (line.boundsPdf.left + line.boundsPdf.right) * 0.5f
            when {
                isWide && line.boundsPdf.top <= colTopMinY + 12f -> headers.add(line.copy(columnIndex = 0))
                isWide && line.boundsPdf.bottom >= colBottomMaxY - 12f -> footers.add(line.copy(columnIndex = 0))
                centerX < splitX -> leftCol.add(line.copy(columnIndex = 0))
                else -> rightCol.add(line.copy(columnIndex = 1))
            }
        }

        return sortRowMajor(headers) + sortRowMajor(leftCol) + sortRowMajor(rightCol) + sortRowMajor(footers)
    }

    private fun sortRowMajor(lines: List<PaddleOcrLine>): List<PaddleOcrLine> {
        return lines.sortedWith { a, b ->
            val h = min(a.boundsPdf.height, b.boundsPdf.height).coerceAtLeast(4f)
            val dy = a.boundsPdf.top - b.boundsPdf.top
            if (abs(dy) < h * 0.55f) {
                a.boundsPdf.left.compareTo(b.boundsPdf.left)
            } else {
                dy.compareTo(0f)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 6. Real ONNX Runtime Execution
    // ---------------------------------------------------------------------------------------------

    fun runPaddleOcr(
        sourceBitmap: Bitmap,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Result<PaddleOcrPageResult> {
        if (!OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_DET)) {
            return Result.failure(IllegalStateException("PaddleOCR detection model is not ready."))
        }
        if (!OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_REC)) {
            return Result.failure(IllegalStateException("PaddleOCR recognition model is not ready."))
        }
        val dictionary = OnnxModelManager.loadPaddleOcrDictionary()
        if (dictionary.isEmpty()) {
            return Result.failure(IllegalStateException("PaddleOCR character dictionary ($DICT_FILENAME) is missing or empty."))
        }
        val env = OnnxModelManager.getEnvironmentOrNull()
            ?: return Result.failure(IllegalStateException("ONNX Runtime unavailable on this device."))

        return try {
            val warnings = mutableListOf<String>()

            // Step 1: Detection inside refcounted session lock
            val (detData, detInfo) = prepareDetTensor(sourceBitmap)
            val detShape = longArrayOf(1L, 3L, detInfo.resizedHeight.toLong(), detInfo.resizedWidth.toLong())
            val probTensor: Pair<FloatArray, LongArray> = OnnxModelManager.withSession(OnnxModelSlot.PADDLE_OCR_DET) { detSession ->
                val detInputName = detSession.inputNames.firstOrNull()
                    ?: throw IllegalStateException("PaddleOCR detection model exposes no inputs.")
                OnnxTensor.createTensor(env, FloatBuffer.wrap(detData), detShape).use { tensor ->
                    detSession.run(mapOf(detInputName to tensor)).use { out ->
                        extractFloatTensor(out[0])
                    }
                }
            } ?: return Result.failure(IllegalStateException("Failed to run PaddleOCR detection session."))

            val dShape = probTensor.second
            val mapH = dShape.getOrNull(dShape.size - 2)?.toInt() ?: detInfo.resizedHeight
            val mapW = dShape.getOrNull(dShape.size - 1)?.toInt() ?: detInfo.resizedWidth
            val boxes = decodeDbNetProbabilityMap(probTensor.first, mapW, mapH, detInfo)

            if (boxes.isEmpty()) {
                return Result.success(
                    PaddleOcrPageResult(
                        lines = emptyList(),
                        engineUsed = "PaddleOCR ONNX",
                        detectedBoxCount = 0,
                        warnings = listOf("PaddleOCR detected no text regions on this page.")
                    )
                )
            }

            // Release detection session before loading recognition session
            OnnxModelManager.releaseSessionIfIdle()

            // Step 2: Recognition inside refcounted session lock
            val recognized = mutableListOf<PaddleOcrLine>()
            val recOk = OnnxModelManager.withSession(OnnxModelSlot.PADDLE_OCR_REC) { recSession ->
                val recInputName = recSession.inputNames.firstOrNull()
                    ?: throw IllegalStateException("PaddleOCR recognition model exposes no inputs.")
                val recHeight = inferRecInputHeight(recSession, recInputName)
                for (box in boxes) {
                    val crop = cropAndOrientTextLine(sourceBitmap, box)
                    try {
                        val (recData, rH, rW) = prepareRecTensor(crop, recHeight = recHeight)
                        val recShape = longArrayOf(1L, 3L, rH.toLong(), rW.toLong())
                        val recOut = OnnxTensor.createTensor(env, FloatBuffer.wrap(recData), recShape).use { tensor ->
                            recSession.run(mapOf(recInputName to tensor)).use { out ->
                                extractFloatTensor(out[0])
                            }
                        } ?: continue
                        val outShape = recOut.second
                        val timeSteps = outShape.getOrNull(outShape.size - 2)?.toInt() ?: continue
                        val vocabSize = outShape.getOrNull(outShape.size - 1)?.toInt() ?: continue
                        val (text, recConf) = decodeCtcGreedy(recOut.first, timeSteps, vocabSize, dictionary)
                        if (text.isNotBlank()) {
                            val combinedConf = ((box.confidence * 0.35f) + (recConf * 0.65f)).coerceIn(0f, 1f)
                            recognized.add(
                                PaddleOcrLine(
                                    text = text,
                                    confidence = combinedConf,
                                    boundsPx = box,
                                    boundsPdf = mapBoxToPagePoints(
                                        box,
                                        sourceBitmap.width,
                                        sourceBitmap.height,
                                        pageWidthPt,
                                        pageHeightPt
                                    )
                                )
                            )
                        }
                    } finally {
                        crop.recycle()
                    }
                }
                true
            }
            if (recOk != true) {
                return Result.failure(IllegalStateException("Failed to initialize PaddleOCR recognition session."))
            }

            if (recognized.isEmpty() && boxes.isNotEmpty()) {
                warnings.add("PaddleOCR found ${boxes.size} box(es) but decoded no characters — verify dictionary matches the recognition model.")
            }

            val ordered = sortColumnAwareReadingOrder(recognized, pageWidthPt)
            Result.success(
                PaddleOcrPageResult(
                    lines = ordered,
                    engineUsed = "PaddleOCR ONNX",
                    detectedBoxCount = boxes.size,
                    warnings = warnings
                )
            )
        } catch (oom: OutOfMemoryError) {
            System.gc()
            val msg = "Out of memory during PaddleOCR inference"
            OnnxModelManager.recordInferenceFailure(OnnxModelSlot.PADDLE_OCR_REC, msg)
            Result.failure(IllegalStateException(msg, oom))
        } catch (t: Throwable) {
            OnnxModelManager.recordInferenceFailure(OnnxModelSlot.PADDLE_OCR_REC, t.message ?: t.javaClass.simpleName)
            Result.failure(t)
        } finally {
            OnnxModelManager.releaseSessionIfIdle()
        }
    }

    private fun inferRecInputHeight(session: OrtSession, inputName: String): Int {
        val info = session.inputInfo[inputName]?.info as? TensorInfo ?: return DEFAULT_REC_HEIGHT
        val h = info.shape.getOrNull(2)?.toInt() ?: -1
        return if (h in 16..128) h else DEFAULT_REC_HEIGHT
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
}
