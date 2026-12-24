package com.example.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.BackgroundComplexity
import com.example.model.ElementOrigin
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.imgproc.Imgproc
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs

data class FlattenedReconstructionResult(
    val textElements: List<PdfTextElement>,
    val shapeElements: List<PdfShapeElement>,
    val backgroundComplexity: BackgroundComplexity,
    val warningMessage: String?,
    val usedMlKit: Boolean
)

/**
 * Reconstructs selectable text, borders, and shapes from flattened or mixed PDF pages using
 * Google ML Kit Text Recognition + OpenCV contour/border analysis, while preserving the original
 * scanned background intact.
 */
object FlattenedReconstructionEngine {

    suspend fun reconstructPage(page: PdfPageModel): FlattenedReconstructionResult {
        val rasterBitmap = page.pageBackgroundBitmap
            ?: page.activeElements.filterIsInstance<PdfImageElement>()
                .maxByOrNull { it.bounds.width * it.bounds.height }
                ?.bitmap

        if (rasterBitmap == null) {
            return FlattenedReconstructionResult(
                textElements = emptyList(),
                shapeElements = emptyList(),
                backgroundComplexity = BackgroundComplexity.SOLID_UNIFORM,
                warningMessage = "No raster page image found to reconstruct.",
                usedMlKit = false
            )
        }

        val bgAnalysis = BackgroundInpaintingEngine.analyzeBackgroundComplexity(rasterBitmap)
        val existingZMax = page.activeElements.maxOfOrNull { it.zIndex } ?: 0
        var nextZ = existingZMax + 1

        // 1. Detect borders & structural shapes via OpenCV / Bitmap line projection
        val detectedShapes = detectBordersAndShapes(
            bitmap = rasterBitmap,
            pageIndex = page.pageIndex,
            pageWidthPt = page.widthPt,
            pageHeightPt = page.heightPt,
            startZIndex = nextZ
        )
        nextZ += detectedShapes.size

        // 2. Run Google ML Kit Text Recognition on the raster image
        val mlKitText = recognizeTextWithMlKit(rasterBitmap)
        val textElements = if (mlKitText != null && mlKitText.textBlocks.isNotEmpty()) {
            mapMlKitBlocksToPdfElements(
                result = mlKitText,
                sourceBitmap = rasterBitmap,
                pageIndex = page.pageIndex,
                pageWidthPt = page.widthPt,
                pageHeightPt = page.heightPt,
                startZIndex = nextZ
            )
        } else {
            // Fallback connected text-band detector when ML Kit native library is unavailable (e.g. JVM unit tests)
            detectTextRegionsFallback(
                bitmap = rasterBitmap,
                pageIndex = page.pageIndex,
                pageWidthPt = page.widthPt,
                pageHeightPt = page.heightPt,
                startZIndex = nextZ
            )
        }

        return FlattenedReconstructionResult(
            textElements = textElements,
            shapeElements = detectedShapes,
            backgroundComplexity = bgAnalysis.complexity,
            warningMessage = bgAnalysis.warningMessage,
            usedMlKit = mlKitText != null && mlKitText.textBlocks.isNotEmpty()
        )
    }

    private suspend fun recognizeTextWithMlKit(bitmap: Bitmap): Text? {
        if (android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return null
        }
        return try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) cont.resume(visionText)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun mapMlKitBlocksToPdfElements(
        result: Text,
        sourceBitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int
    ): List<PdfTextElement> {
        val scaleX = pageWidthPt / sourceBitmap.width.coerceAtLeast(1).toFloat()
        val scaleY = pageHeightPt / sourceBitmap.height.coerceAtLeast(1).toFloat()
        val out = mutableListOf<PdfTextElement>()
        var z = startZIndex

        for (block in result.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: continue
                val lineText = line.text.trim()
                if (lineText.isEmpty()) continue

                val pdfBounds = PdfRect(
                    left = (rect.left * scaleX).coerceIn(0f, pageWidthPt - 8f),
                    top = (rect.top * scaleY).coerceIn(0f, pageHeightPt - 8f),
                    right = (rect.right * scaleX).coerceAtLeast((rect.left * scaleX) + 12f),
                    bottom = (rect.bottom * scaleY).coerceAtLeast((rect.top * scaleY) + 10f)
                )

                val typo = com.example.ai.DesignPreservationEngine.estimateTypography(
                    bitmap = sourceBitmap,
                    boxPdfRect = pdfBounds,
                    pageWidthPt = pageWidthPt,
                    pageHeightPt = pageHeightPt,
                    text = lineText
                )
                val colors = com.example.ai.DesignPreservationEngine.sampleDualModeColors(
                    bitmap = sourceBitmap,
                    boxPdfRect = pdfBounds,
                    pageWidthPt = pageWidthPt,
                    pageHeightPt = pageHeightPt
                )

                val avgConfidence = line.elements.mapNotNull {
                    try { it.confidence } catch (_: Throwable) { null }
                }.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.92f

                val angle = try { line.angle } catch (_: Throwable) { 0f }

                out.add(
                    PdfTextElement(
                        id = UUID.randomUUID().toString(),
                        pageIndex = pageIndex,
                        bounds = pdfBounds,
                        rotation = if (abs(angle) > 1.5f) angle else 0f,
                        zIndex = z++,
                        isModified = true,
                        name = "OCR: ${lineText.take(24)}",
                        origin = ElementOrigin.RECONSTRUCTED_OCR,
                        text = lineText,
                        originalText = lineText,
                        fontFamily = typo.fontFamily,
                        fontSizePt = typo.fontSizePt,
                        isBold = typo.isBold,
                        isItalic = typo.isItalic,
                        colorArgb = colors.foregroundColorArgb,
                        alignment = typo.alignment,
                        lineSpacingMultiplier = typo.lineSpacingMultiplier,
                        ocrConfidence = avgConfidence
                    )
                )
            }
        }
        return out
    }

    /**
     * Detects horizontal/vertical borders and rectangular shapes using OpenCV Canny/contours when
     * loaded, with a clean pure-Kotlin scanline border fallback for Robolectric JVM tests.
     */
    fun detectBordersAndShapes(
        bitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int
    ): List<PdfShapeElement> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 16 || h < 16) return emptyList()

        val scaleX = pageWidthPt / w.toFloat()
        val scaleY = pageHeightPt / h.toFloat()
        val shapes = mutableListOf<PdfShapeElement>()
        var z = startZIndex

        if (BackgroundInpaintingEngine.ensureOpenCvLoaded()) {
            try {
                val rgba = Mat()
                Utils.bitmapToMat(bitmap, rgba)
                val gray = Mat()
                Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
                val edges = Mat()
                Imgproc.Canny(gray, edges, 60.0, 160.0)

                val contours = ArrayList<MatOfPoint>()
                val hierarchy = Mat()
                Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

                for (contour in contours) {
                    val b = Imgproc.boundingRect(contour)
                    val bwPt = b.width * scaleX
                    val bhPt = b.height * scaleY
                    val isHorizontalLine = bwPt >= pageWidthPt * 0.25f && bhPt <= 6f
                    val isVerticalLine = bhPt >= pageHeightPt * 0.15f && bwPt <= 6f
                    val isBox = bwPt >= 40f && bhPt >= 24f && bwPt < pageWidthPt * 0.94f && bhPt < pageHeightPt * 0.85f

                    if (isHorizontalLine || isVerticalLine || isBox) {
                        val rect = PdfRect(
                            left = b.x * scaleX,
                            top = b.y * scaleY,
                            right = (b.x + b.width) * scaleX,
                            bottom = ((b.y + b.height) * scaleY).coerceAtLeast((b.y * scaleY) + 2f)
                        )
                        shapes.add(
                            PdfShapeElement(
                                id = UUID.randomUUID().toString(),
                                pageIndex = pageIndex,
                                bounds = rect,
                                zIndex = z++,
                                isModified = true,
                                name = if (isHorizontalLine || isVerticalLine) "Detected Line" else "Detected Border",
                                origin = ElementOrigin.RECONSTRUCTED_OCR,
                                shapeType = if (isHorizontalLine || isVerticalLine) ShapeType.LINE else ShapeType.RECTANGLE,
                                fillColorArgb = null,
                                strokeColorArgb = 0xFF64748BL,
                                strokeWidthPt = 1.2f,
                                isVectorPath = true
                            )
                        )
                    }
                    contour.release()
                }
                rgba.release()
                gray.release()
                edges.release()
                hierarchy.release()

                if (shapes.isNotEmpty()) {
                    return shapes.take(20)
                }
            } catch (_: Throwable) {
                // Fall back to scanline border detection
            }
        }

        // Pure-Kotlin horizontal divider line detector (fast scanline check)
        val stepX = (w / 120).coerceAtLeast(1)
        val stepY = (h / 300).coerceAtLeast(1)
        var y = stepY
        while (y < h - stepY) {
            var darkCount = 0
            var totalSamples = 0
            var minX = w
            var maxX = 0
            for (x in 0 until w step stepX) {
                val px = bitmap.getPixel(x, y)
                val luma = (Color.red(px) * 299 + Color.green(px) * 587 + Color.blue(px) * 114) / 1000
                totalSamples++
                if (luma < 195) {
                    darkCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                }
            }
            val spanFraction = (maxX - minX).toFloat() / w.toFloat()
            val density = darkCount.toFloat() / totalSamples.coerceAtLeast(1)
            if (spanFraction > 0.35f && density > 0.45f) {
                // Verify row above and below are predominantly background to avoid picking up text rows
                val aboveDark = countDarkRow(bitmap, (y - 6).coerceAtLeast(0), stepX)
                val belowDark = countDarkRow(bitmap, (y + 6).coerceAtMost(h - 1), stepX)
                if (aboveDark < density * 0.3f && belowDark < density * 0.3f) {
                    val topPt = y * scaleY
                    shapes.add(
                        PdfShapeElement(
                            id = UUID.randomUUID().toString(),
                            pageIndex = pageIndex,
                            bounds = PdfRect(minX * scaleX, topPt, maxX * scaleX, topPt + 2f),
                            zIndex = z++,
                            isModified = true,
                            name = "Detected Divider Line",
                            origin = ElementOrigin.RECONSTRUCTED_OCR,
                            shapeType = ShapeType.LINE,
                            fillColorArgb = null,
                            strokeColorArgb = 0xFF64748BL,
                            strokeWidthPt = 1.5f,
                            isVectorPath = true
                        )
                    )
                    y += (h / 40).coerceAtLeast(8)
                    continue
                }
            }
            y += stepY
        }

        return shapes.take(15)
    }

    private fun countDarkRow(bitmap: Bitmap, y: Int, stepX: Int): Float {
        var dark = 0
        var total = 0
        for (x in 0 until bitmap.width step stepX) {
            val px = bitmap.getPixel(x, y)
            val luma = (Color.red(px) * 299 + Color.green(px) * 587 + Color.blue(px) * 114) / 1000
            total++
            if (luma < 195) dark++
        }
        return dark.toFloat() / total.coerceAtLeast(1)
    }

    /**
     * Fallback horizontal text-band detector when ML Kit native OCR cannot run (such as offline JVM
     * Robolectric environments without Play Services/JNI).
     */
    fun detectTextRegionsFallback(
        bitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int
    ): List<PdfTextElement> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 16 || h < 16) return emptyList()

        val scaleX = pageWidthPt / w.toFloat()
        val scaleY = pageHeightPt / h.toFloat()
        val stepX = (w / 100).coerceAtLeast(1)
        val stepY = (h / 260).coerceAtLeast(1)

        data class Band(val startY: Int, var endY: Int, var minX: Int, var maxX: Int)

        val bands = mutableListOf<Band>()
        var activeBand: Band? = null

        var y = 0
        while (y < h) {
            // Sample outer row margins + midpoint so centered cards/headlines don't bias dark/gradient poster rows
            val edgeSamples = listOf(
                bitmap.getPixel((w * 0.02f).toInt().coerceIn(0, w - 1), y),
                bitmap.getPixel((w * 0.06f).toInt().coerceIn(0, w - 1), y),
                bitmap.getPixel((w * 0.50f).toInt().coerceIn(0, w - 1), y),
                bitmap.getPixel((w * 0.94f).toInt().coerceIn(0, w - 1), y),
                bitmap.getPixel((w * 0.98f).toInt().coerceIn(0, w - 1), y)
            )
            val rowBg = com.example.ai.DesignPreservationEngine.medianRgb(edgeSamples)
            val isDarkRowBg = com.example.ai.DesignPreservationEngine.luminance(rowBg) < 135

            var fgCount = 0
            var rowMinX = w
            var rowMaxX = 0
            var total = 0
            for (x in 0 until w step stepX) {
                val px = bitmap.getPixel(x, y)
                val dist = com.example.ai.DesignPreservationEngine.rgbDist(px, rowBg)
                val luma = (Color.red(px) * 299 + Color.green(px) * 587 + Color.blue(px) * 114) / 1000
                total++
                if (dist > 32f || (!isDarkRowBg && luma < 165)) {
                    fgCount++
                    if (x < rowMinX) rowMinX = x
                    if (x > rowMaxX) rowMaxX = x
                }
            }
            val ratio = fgCount.toFloat() / total.coerceAtLeast(1)
            val isTextLikeRow = ratio in 0.02f..0.52f && (rowMaxX - rowMinX) > w * 0.05f

            if (isTextLikeRow) {
                if (activeBand == null) {
                    activeBand = Band(y, y + stepY, rowMinX, rowMaxX)
                } else {
                    activeBand.endY = y + stepY
                    activeBand.minX = minOf(activeBand.minX, rowMinX)
                    activeBand.maxX = maxOf(activeBand.maxX, rowMaxX)
                }
            } else if (activeBand != null) {
                if ((activeBand.endY - activeBand.startY) * scaleY >= 6f) {
                    bands.add(activeBand)
                }
                activeBand = null
            }
            y += stepY
        }
        if (activeBand != null && (activeBand.endY - activeBand.startY) * scaleY >= 6f) {
            bands.add(activeBand)
        }

        val out = mutableListOf<PdfTextElement>()
        var z = startZIndex
        for ((idx, band) in bands.take(18).withIndex()) {
            val bounds = PdfRect(
                left = (band.minX * scaleX).coerceIn(12f, pageWidthPt - 40f),
                top = (band.startY * scaleY).coerceIn(8f, pageHeightPt - 20f),
                right = (band.maxX * scaleX).coerceAtLeast((band.minX * scaleX) + 48f),
                bottom = (band.endY * scaleY).coerceAtLeast((band.startY * scaleY) + 12f)
            )
            val colors = com.example.ai.DesignPreservationEngine.sampleDualModeColors(
                bitmap, bounds, pageWidthPt, pageHeightPt
            )
            val typo = com.example.ai.DesignPreservationEngine.estimateTypography(
                bitmap = bitmap,
                boxPdfRect = bounds,
                pageWidthPt = pageWidthPt,
                pageHeightPt = pageHeightPt,
                text = "Text Region ${idx + 1}"
            )
            val label = "Text Region ${idx + 1}"
            out.add(
                PdfTextElement(
                    id = UUID.randomUUID().toString(),
                    pageIndex = pageIndex,
                    bounds = bounds,
                    zIndex = z++,
                    isModified = true,
                    name = "OCR Region ${idx + 1}",
                    origin = ElementOrigin.RECONSTRUCTED_OCR,
                    text = label,
                    originalText = label,
                    fontFamily = typo.fontFamily,
                    fontSizePt = typo.fontSizePt,
                    isBold = typo.isBold,
                    colorArgb = colors.foregroundColorArgb,
                    alignment = typo.alignment,
                    ocrConfidence = 0.78f
                )
            )
        }
        return out
    }
}
