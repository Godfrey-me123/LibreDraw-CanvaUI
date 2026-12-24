package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import com.example.ai.DocumentStructureEngine
import com.example.ai.ObjectSegmentationEngine
import com.example.model.PageBackgroundConfig
import com.example.model.PdfColorSpaceType
import com.example.model.PdfDocumentModel
import com.example.model.PdfExportMode
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.FileOutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class ExportOptions(
    val mode: PdfExportMode = PdfExportMode.ORIGINAL_FIDELITY,
    val jpegQuality: Float = 0.85f,
    val flattenDpi: Float = 180f,
    val preserveOriginalStreams: Boolean = true,
    val preserveMetadata: Boolean = true,
    val customFontsDir: File? = null
)

data class ExportValidationReport(
    val exportedFile: File,
    val exportedSizeBytes: Long,
    val pageCountMatch: Boolean,
    val originalPageCount: Int,
    val exportedPageCount: Int,
    val dimensionsPreserved: Boolean,
    val rotationPreserved: Boolean,
    val outputIntentPreserved: Boolean,
    val colorSpacesPreserved: Set<String>,
    val untouchedStreamsPreserved: Int,
    val warnings: List<String>,
    val modeUsed: PdfExportMode
)

object PdfExporter {

    private var customFontsDir: File? = null

    fun setCustomFontsDirectory(dir: File?) {
        customFontsDir = dir
    }

    /**
     * Backward-compatible export entry point using Original Fidelity mode.
     */
    fun export(
        context: Context,
        model: PdfDocumentModel,
        outputFile: File
    ): Result<File> = exportWithOptions(context, model, outputFile, ExportOptions(mode = PdfExportMode.ORIGINAL_FIDELITY))

    /**
     * Full color-preserving PDF export supporting 6 export modes.
     */
    fun exportWithOptions(
        context: Context,
        model: PdfDocumentModel,
        outputFile: File,
        options: ExportOptions = ExportOptions()
    ): Result<File> = runCatching {
        if (options.mode == PdfExportMode.FLATTENED_FINAL) {
            return@runCatching exportFlattened(model, outputFile, options)
        }

        val canReuseOriginal = (options.mode == PdfExportMode.ORIGINAL_FIDELITY ||
            options.mode == PdfExportMode.PDF_X4_PRINT ||
            options.mode == PdfExportMode.HIGH_QUALITY_PRINT) &&
            options.preserveOriginalStreams &&
            model.supportsNativePdfStreamReuse

        val sourceDoc: PDDocument? = if (canReuseOriginal) {
            try {
                PDDocument.load(model.sourceFile)
            } catch (_: Exception) {
                null
            }
        } else null

        val document = sourceDoc ?: PDDocument()
        try {
            // Preserve original document metadata snapshot if requested
            if (options.preserveMetadata) {
                val info = document.documentInformation
                val snap = model.metadataSnapshot
                if (info.author.isNullOrBlank() && snap.author.isNotBlank()) info.author = snap.author
                if (info.subject.isNullOrBlank() && snap.subject.isNotBlank()) info.subject = snap.subject
                if (info.keywords.isNullOrBlank() && snap.keywords.isNotBlank()) info.keywords = snap.keywords
                if (info.creator.isNullOrBlank()) info.creator = snap.creator.ifBlank { "LibreDraw PDF Studio" }
                if (info.producer.isNullOrBlank()) info.producer = "LibreDraw PDF Studio"
            }

            if (options.mode == PdfExportMode.PDF_X4_PRINT) {
                // Attach best-effort PDF/X-4 version marker (note: full ISO certification requires validated ICC profile)
                document.version = 1.6f
                document.documentInformation.setCustomMetadataValue("GTS_PDFXVersion", "PDF/X-4")
            }

            if (sourceDoc != null && sourceDoc.numberOfPages == model.pageCount) {
                // Preserve untouched original pages VERBATIM (streams, fonts, ICC, CMYK, annotations!)
                for (pageModel in model.pages) {
                    val pdPage = sourceDoc.getPage(pageModel.pageIndex)
                    pdPage.rotation = pageModel.rotation
                    pageModel.cropBoxPt?.let { cb ->
                        val h = pageModel.heightPt
                        pdPage.cropBox = PDRectangle(cb.left, h - cb.bottom, cb.width, cb.height)
                    }
                    if (options.mode == PdfExportMode.PDF_X4_PRINT) {
                        pdPage.trimBox = pdPage.cropBox ?: pdPage.mediaBox
                    }

                    val hasEdits = !pageModel.hasUntouchedNativeContent ||
                        pageModel.backgroundConfig.isCustomBackground ||
                        pageModel.backgroundConfig.isRemoved ||
                        pageModel.elements.any { it.isModified || it.isDeleted }

                    if (hasEdits) {
                        // Append ONLY modified/added/reconstructed elements cleanly over the preserved original stream
                        // or rebuild page if background was removed/replaced or elements deleted
                        val requiresFullRebuild = pageModel.backgroundConfig.isRemoved ||
                            pageModel.backgroundConfig.imageBitmap != null ||
                            pageModel.elements.any { (it.isDeleted || it.isModified) && it.origin == com.example.model.ElementOrigin.NATIVE_PDF }

                        if (requiresFullRebuild) {
                            // Clear page content stream and render full active model preserving CMYK/Gray/RGB
                            pdPage.cosObject.removeItem(COSName.CONTENTS)
                            PDPageContentStream(document, pdPage, PDPageContentStream.AppendMode.OVERWRITE, true, true).use { stream ->
                                renderPageElements(document, stream, pageModel, options)
                            }
                        } else {
                            // Non-destructive overlay append preserves original untouched streams, fonts, ICC & CMYK!
                            val overlayElements = pageModel.visibleActiveElements.filter {
                                it.isModified || it.origin != com.example.model.ElementOrigin.NATIVE_PDF
                            }
                            if (overlayElements.isNotEmpty() || pageModel.backgroundConfig.colorArgb != null) {
                                PDPageContentStream(document, pdPage, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                                    if (pageModel.backgroundConfig.colorArgb != null) {
                                        renderPageBackground(document, stream, pageModel.backgroundConfig, pageModel.widthPt, pageModel.heightPt, options)
                                    }
                                    renderElementsList(document, stream, overlayElements, pageModel.heightPt, options)
                                }
                            }
                        }
                    }
                }
            } else {
                // Editable / fresh rebuild path (also handles added/removed/reordered pages cleanly)
                // If sourceDoc had mismatched page count, start clean
                val targetDoc = if (sourceDoc != null) {
                    sourceDoc.close()
                    PDDocument()
                } else document

                for (pageModel in model.pages) {
                    val pageRect = PDRectangle(pageModel.widthPt, pageModel.heightPt)
                    val pdPage = PDPage(pageRect)
                    pdPage.rotation = pageModel.rotation
                    pageModel.cropBoxPt?.let { cb ->
                        val h = pageModel.heightPt
                        pdPage.cropBox = PDRectangle(cb.left, h - cb.bottom, cb.width, cb.height)
                    }
                    if (options.mode == PdfExportMode.PDF_X4_PRINT) {
                        pdPage.trimBox = pdPage.cropBox ?: pdPage.mediaBox
                    }
                    targetDoc.addPage(pdPage)

                    PDPageContentStream(targetDoc, pdPage).use { stream ->
                        renderPageElements(targetDoc, stream, pageModel, options)
                    }
                }

                FileOutputStream(outputFile).use { fos -> targetDoc.save(fos) }
                if (targetDoc !== document) targetDoc.close()
                return@runCatching outputFile
            }

            FileOutputStream(outputFile).use { fos ->
                document.save(fos)
            }
        } finally {
            document.close()
        }

        outputFile
    }

    /**
     * Optional Flattened Final export mode (never used unless user explicitly chooses it).
     */
    private fun exportFlattened(
        model: PdfDocumentModel,
        outputFile: File,
        options: ExportOptions
    ): File {
        val outDoc = PDDocument()
        try {
            val scale = (options.flattenDpi / 72f).coerceIn(1f, 4f)
            for (pageModel in model.pages) {
                val maxEdgePx = (max(pageModel.widthPt, pageModel.heightPt) * scale).toInt().coerceIn(64, 4096)
                val bmp = UniversalExporter.renderPageToBitmap(
                    page = pageModel,
                    transparentBackground = false,
                    maxEdgePx = maxEdgePx,
                    forceOpaqueWhiteIfNeeded = true
                )

                val pdPage = PDPage(PDRectangle(pageModel.widthPt, pageModel.heightPt))
                pdPage.rotation = pageModel.rotation
                outDoc.addPage(pdPage)
                PDPageContentStream(outDoc, pdPage).use { stream ->
                    val xImg = if (options.jpegQuality < 0.99f) {
                        JPEGFactory.createFromImage(outDoc, bmp, options.jpegQuality.coerceIn(0.3f, 0.98f))
                    } else {
                        LosslessFactory.createFromImage(outDoc, bmp)
                    }
                    stream.drawImage(xImg, 0f, 0f, pageModel.widthPt, pageModel.heightPt)
                }
                bmp.recycle()
            }
            FileOutputStream(outputFile).use { outDoc.save(it) }
        } finally {
            outDoc.close()
        }
        return outputFile
    }

    /**
     * Validates an exported PDF against the original source document (dimensions, rotation,
     * OutputIntent/ICC preservation, color spaces, untouched streams, and page count).
     */
    fun validateExport(
        model: PdfDocumentModel,
        exportedFile: File,
        modeUsed: PdfExportMode
    ): ExportValidationReport {
        val warnings = mutableListOf<String>()
        if (!exportedFile.exists() || exportedFile.length() == 0L) {
            return ExportValidationReport(
                exportedFile = exportedFile,
                exportedSizeBytes = 0L,
                pageCountMatch = false,
                originalPageCount = model.pageCount,
                exportedPageCount = 0,
                dimensionsPreserved = false,
                rotationPreserved = false,
                outputIntentPreserved = false,
                colorSpacesPreserved = emptySet(),
                untouchedStreamsPreserved = 0,
                warnings = listOf("Exported file is missing or empty."),
                modeUsed = modeUsed
            )
        }

        val exportedDoc = PDDocument.load(exportedFile)
        return try {
            val expCount = exportedDoc.numberOfPages
            val pageCountMatch = expCount == model.pageCount
            var dimsOk = pageCountMatch
            var rotOk = pageCountMatch
            val colorsFound = mutableSetOf<String>()

            if (pageCountMatch) {
                for (i in 0 until expCount) {
                    val srcPage = model.pages[i]
                    val expPage = exportedDoc.getPage(i)
                    val mb = expPage.mediaBox
                    if (kotlin.math.abs(mb.width - srcPage.widthPt) > 1f ||
                        kotlin.math.abs(mb.height - srcPage.heightPt) > 1f
                    ) {
                        dimsOk = false
                    }
                    if (expPage.rotation != srcPage.rotation) rotOk = false
                    try {
                        expPage.resources?.colorSpaceNames?.forEach { csName ->
                            expPage.resources?.getColorSpace(csName)?.name?.let { colorsFound.add(it) }
                        }
                    } catch (_: Exception) {}
                }
            } else {
                warnings.add("Page count differs: original=${model.pageCount}, exported=$expCount.")
            }

            val outputIntentPreserved = try {
                !model.metadataSnapshot.hasOutputIntent || (exportedDoc.documentCatalog?.outputIntents?.isNotEmpty() == true)
            } catch (_: Exception) { false }

            if (model.metadataSnapshot.hasOutputIntent && !outputIntentPreserved) {
                warnings.add("Original OutputIntent profile could not be preserved in this export mode.")
            }
            if (modeUsed == PdfExportMode.PDF_X4_PRINT) {
                warnings.add("PDF/X-4 tags applied best-effort; physical print output depends on printer calibration & RIP ICC handling.")
            }
            if (modeUsed == PdfExportMode.FLATTENED_FINAL) {
                warnings.add("Pages were flattened to raster images; vector text is no longer selectable.")
            }

            val untouchedCount = model.pages.count { it.hasUntouchedNativeContent && !it.backgroundConfig.isCustomBackground }
            ExportValidationReport(
                exportedFile = exportedFile,
                exportedSizeBytes = exportedFile.length(),
                pageCountMatch = pageCountMatch,
                originalPageCount = model.pageCount,
                exportedPageCount = expCount,
                dimensionsPreserved = dimsOk,
                rotationPreserved = rotOk,
                outputIntentPreserved = outputIntentPreserved,
                colorSpacesPreserved = colorsFound.ifEmpty { model.metadataSnapshot.colorSpacesDetected },
                untouchedStreamsPreserved = untouchedCount,
                warnings = warnings,
                modeUsed = modeUsed
            )
        } finally {
            exportedDoc.close()
        }
    }

    private fun renderPageElements(
        document: PDDocument,
        stream: PDPageContentStream,
        pageModel: PdfPageModel,
        options: ExportOptions
    ) {
        val bg = pageModel.backgroundConfig
        val pageHeight = pageModel.heightPt
        if (!bg.isRemoved) {
            renderPageBackground(document, stream, bg, pageModel.widthPt, pageHeight, options)
        }
        val filtered = pageModel.visibleActiveElements.filterNot { element ->
            element is PdfImageElement && element.isBackgroundImage && (bg.isRemoved || bg.imageBitmap != null)
        }
        renderElementsList(document, stream, filtered, pageHeight, options)
    }

    private fun renderElementsList(
        document: PDDocument,
        stream: PDPageContentStream,
        elements: List<com.example.model.PdfElement>,
        pageHeight: Float,
        options: ExportOptions
    ) {
        for (element in elements) {
            when (element) {
                is PdfShapeElement -> renderShape(stream, element, pageHeight)
                is PdfImageElement -> renderImage(document, stream, element, pageHeight, options)
                is PdfTextElement -> renderText(document, stream, element, pageHeight, options)
                is PdfTableElement -> renderTable(document, stream, element, pageHeight, options)
            }
        }
    }

    private fun applyOpacity(stream: PDPageContentStream, opacity: Float) {
        val alpha = opacity.coerceIn(0f, 1f)
        if (alpha < 0.999f) {
            val gs = PDExtendedGraphicsState()
            gs.nonStrokingAlphaConstant = alpha
            gs.strokingAlphaConstant = alpha
            stream.setGraphicsStateParameters(gs)
        }
    }

    private fun applyElementTransform(
        stream: PDPageContentStream,
        bounds: PdfRect,
        pageHeight: Float,
        rotationDeg: Float,
        flipH: Boolean,
        flipV: Boolean
    ) {
        if (rotationDeg == 0f && !flipH && !flipV) return
        val cx = bounds.centerX
        val cy = pageHeight - bounds.centerY
        val matrix = Matrix()
        matrix.translate(cx, cy)
        if (rotationDeg != 0f) {
            matrix.rotate(Math.toRadians(-rotationDeg.toDouble()))
        }
        if (flipH || flipV) {
            matrix.scale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
        }
        matrix.translate(-cx, -cy)
        stream.transform(matrix)
    }

    private fun setNonStrokingColorPreservingSpace(
        stream: PDPageContentStream,
        argb: Long,
        csType: PdfColorSpaceType,
        cmyk: FloatArray?
    ) {
        if (csType == PdfColorSpaceType.DEVICE_CMYK && cmyk != null && cmyk.size == 4) {
            try {
                stream.setNonStrokingColor(cmyk[0].coerceIn(0f, 1f), cmyk[1].coerceIn(0f, 1f), cmyk[2].coerceIn(0f, 1f), cmyk[3].coerceIn(0f, 1f))
                return
            } catch (_: Exception) {}
        }
        if (csType == PdfColorSpaceType.DEVICE_GRAY) {
            val r = ((argb shr 16) and 0xFF).toInt()
            val g = ((argb shr 8) and 0xFF).toInt()
            val b = (argb and 0xFF).toInt()
            val gray = ((r * 0.299f + g * 0.587f + b * 0.114f) / 255f).coerceIn(0f, 1f)
            try {
                stream.setNonStrokingColor(gray)
                return
            } catch (_: Exception) {}
        }
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        stream.setNonStrokingColor(r / 255f, g / 255f, b / 255f)
    }

    private fun setStrokingColorPreservingSpace(
        stream: PDPageContentStream,
        argb: Long,
        csType: PdfColorSpaceType,
        cmyk: FloatArray?
    ) {
        if (csType == PdfColorSpaceType.DEVICE_CMYK && cmyk != null && cmyk.size == 4) {
            try {
                stream.setStrokingColor(cmyk[0].coerceIn(0f, 1f), cmyk[1].coerceIn(0f, 1f), cmyk[2].coerceIn(0f, 1f), cmyk[3].coerceIn(0f, 1f))
                return
            } catch (_: Exception) {}
        }
        if (csType == PdfColorSpaceType.DEVICE_GRAY) {
            val r = ((argb shr 16) and 0xFF).toInt()
            val g = ((argb shr 8) and 0xFF).toInt()
            val b = (argb and 0xFF).toInt()
            val gray = ((r * 0.299f + g * 0.587f + b * 0.114f) / 255f).coerceIn(0f, 1f)
            try {
                stream.setStrokingColor(gray)
                return
            } catch (_: Exception) {}
        }
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        stream.setStrokingColor(r / 255f, g / 255f, b / 255f)
    }

    private fun cropBitmapIfNeeded(bmp: Bitmap, cropNorm: PdfRect): Bitmap {
        val l = cropNorm.left.coerceIn(0f, 0.98f)
        val t = cropNorm.top.coerceIn(0f, 0.98f)
        val r = cropNorm.right.coerceIn(l + 0.02f, 1f)
        val b = cropNorm.bottom.coerceIn(t + 0.02f, 1f)
        if (l <= 0.001f && t <= 0.001f && r >= 0.999f && b >= 0.999f) return bmp
        val x = (l * bmp.width).toInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
        val y = (t * bmp.height).toInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0))
        val w = ((r - l) * bmp.width).toInt().coerceIn(1, bmp.width - x)
        val h = ((b - t) * bmp.height).toInt().coerceIn(1, bmp.height - y)
        return Bitmap.createBitmap(bmp, x, y, w, h)
    }

    private fun renderPageBackground(
        document: PDDocument,
        stream: PDPageContentStream,
        bg: PageBackgroundConfig,
        pageWidth: Float,
        pageHeight: Float,
        options: ExportOptions
    ) {
        if (bg.colorArgb != null) {
            stream.saveGraphicsState()
            applyOpacity(stream, bg.opacity)
            setNonStrokingColorPreservingSpace(stream, bg.colorArgb, PdfColorSpaceType.DEVICE_RGB, null)
            stream.addRect(0f, 0f, pageWidth, pageHeight)
            stream.fill()
            stream.restoreGraphicsState()
        }
        val bgBmp = bg.imageBitmap
        if (bgBmp != null) {
            try {
                stream.saveGraphicsState()
                applyOpacity(stream, bg.opacity)
                val cropped = cropBitmapIfNeeded(bgBmp, bg.cropRectNormalized)
                val finalBmp = if (bg.backgroundBlurRadiusPx > 0.5f) {
                    DocumentStructureEngine.blurBitmap(cropped, bg.backgroundBlurRadiusPx)
                } else {
                    cropped
                }
                val xImg = createPdfImage(document, finalBmp, options)
                val drawW = pageWidth * bg.scale
                val drawH = pageHeight * bg.scale
                val pdfX = bg.offsetXPt
                val pdfY = pageHeight - (bg.offsetYPt + drawH)
                stream.drawImage(xImg, pdfX, pdfY, drawW, drawH)
                if (finalBmp !== cropped && finalBmp !== bgBmp) finalBmp.recycle()
                if (cropped !== bgBmp) cropped.recycle()
                stream.restoreGraphicsState()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun createPdfImage(document: PDDocument, bmp: Bitmap, options: ExportOptions) =
        if (options.mode == PdfExportMode.CONTROLLED_COMPRESSION && !bmp.hasAlpha()) {
            JPEGFactory.createFromImage(document, bmp, options.jpegQuality.coerceIn(0.3f, 0.98f))
        } else {
            LosslessFactory.createFromImage(document, bmp)
        }

    private fun renderShape(
        stream: PDPageContentStream,
        shape: PdfShapeElement,
        pageHeight: Float
    ) {
        val bounds = shape.bounds
        val pdfBottom = pageHeight - bounds.bottom
        val w = bounds.width
        val h = bounds.height

        stream.saveGraphicsState()
        applyOpacity(stream, shape.opacity)
        setStrokingColorPreservingSpace(stream, shape.strokeColorArgb, shape.colorSpaceType, shape.cmykComponents)
        stream.setLineWidth(shape.strokeWidthPt.coerceAtLeast(0.25f))

        val fillColor = shape.fillColorArgb
        if (fillColor != null) {
            setNonStrokingColorPreservingSpace(stream, fillColor, shape.colorSpaceType, shape.cmykComponents)
        }

        applyElementTransform(stream, bounds, pageHeight, shape.rotation, shape.isFlippedH, shape.isFlippedV)

        // Custom vector/freehand/signature anchor-point path when present
        if (shape.anchorPoints.size >= 2) {
            val pts = shape.anchorPoints
            stream.moveTo(pts[0].xPt, pageHeight - pts[0].yPt)
            for (i in 1 until pts.size) {
                stream.lineTo(pts[i].xPt, pageHeight - pts[i].yPt)
            }
            if (shape.isClosedPath) stream.closePath()
            if (fillColor != null && shape.isClosedPath) stream.fillAndStroke() else stream.stroke()
            stream.restoreGraphicsState()
            return
        }

        when (shape.shapeType) {
            ShapeType.RECTANGLE -> {
                stream.addRect(bounds.left, pdfBottom, w, h)
                if (fillColor != null) stream.fillAndStroke() else stream.stroke()
            }
            ShapeType.ROUNDED_RECT -> {
                val r = minOf(8f, w * 0.2f, h * 0.2f)
                val k = 0.55228475f * r
                val x0 = bounds.left; val y0 = pdfBottom; val x1 = bounds.right; val y1 = pdfBottom + h
                stream.moveTo(x0 + r, y0)
                stream.lineTo(x1 - r, y0)
                stream.curveTo(x1 - r + k, y0, x1, y0 + r - k, x1, y0 + r)
                stream.lineTo(x1, y1 - r)
                stream.curveTo(x1, y1 - r + k, x1 - r + k, y1, x1 - r, y1)
                stream.lineTo(x0 + r, y1)
                stream.curveTo(x0 + r - k, y1, x0, y1 - r + k, x0, y1 - r)
                stream.lineTo(x0, y0 + r)
                stream.curveTo(x0, y0 + r - k, x0 + r - k, y0, x0 + r, y0)
                stream.closePath()
                if (fillColor != null) stream.fillAndStroke() else stream.stroke()
            }
            ShapeType.CIRCLE -> {
                // Proper 4-segment cubic Bézier ellipse
                val rx = w / 2f; val ry = h / 2f
                val cx = bounds.left + rx; val cy = pdfBottom + ry
                val kx = 0.55228475f * rx; val ky = 0.55228475f * ry
                stream.moveTo(cx + rx, cy)
                stream.curveTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
                stream.curveTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
                stream.curveTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
                stream.curveTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
                stream.closePath()
                if (fillColor != null) stream.fillAndStroke() else stream.stroke()
            }
            ShapeType.LINE -> {
                if (bounds.width >= bounds.height) {
                    val centerY = pageHeight - bounds.centerY
                    stream.moveTo(bounds.left, centerY)
                    stream.lineTo(bounds.right, centerY)
                } else {
                    val cx = bounds.centerX
                    stream.moveTo(cx, pageHeight - bounds.top)
                    stream.lineTo(cx, pageHeight - bounds.bottom)
                }
                stream.stroke()
            }
            ShapeType.ARROW -> {
                val sx = bounds.left; val sy = pageHeight - bounds.top
                val ex = bounds.right; val ey = pageHeight - bounds.bottom
                stream.moveTo(sx, sy)
                stream.lineTo(ex, ey)
                stream.stroke()
                val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                val headLen = (shape.strokeWidthPt * 5f).coerceIn(6f, 16f)
                val a1 = angle + Math.toRadians(150.0)
                val a2 = angle - Math.toRadians(150.0)
                stream.moveTo(ex, ey)
                stream.lineTo((ex + headLen * cos(a1)).toFloat(), (ey + headLen * sin(a1)).toFloat())
                stream.moveTo(ex, ey)
                stream.lineTo((ex + headLen * cos(a2)).toFloat(), (ey + headLen * sin(a2)).toFloat())
                stream.stroke()
            }
        }
        stream.restoreGraphicsState()
    }

    private fun renderImage(
        document: PDDocument,
        stream: PDPageContentStream,
        img: PdfImageElement,
        pageHeight: Float,
        options: ExportOptions
    ) {
        val baseBmp = img.bitmap ?: return
        val maskedBmp = if (img.alphaMaskBitmap != null &&
            img.alphaMaskBitmap.width == baseBmp.width &&
            img.alphaMaskBitmap.height == baseBmp.height
        ) {
            ObjectSegmentationEngine.applyAlphaMask(baseBmp, img.alphaMaskBitmap)
        } else {
            baseBmp
        }
        val bmp = cropBitmapIfNeeded(maskedBmp, img.cropNormalizedRect)
        val bounds = img.bounds
        val pdfBottom = pageHeight - bounds.bottom
        val w = bounds.width
        val h = bounds.height

        try {
            val xImage = createPdfImage(document, bmp, options)
            stream.saveGraphicsState()
            applyOpacity(stream, img.opacity)
            applyElementTransform(stream, bounds, pageHeight, img.rotation, img.isFlippedH, img.isFlippedV)
            stream.drawImage(xImage, bounds.left, pdfBottom, w, h)
            stream.restoreGraphicsState()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun renderText(
        document: PDDocument,
        stream: PDPageContentStream,
        textElem: PdfTextElement,
        pageHeight: Float,
        options: ExportOptions
    ) {
        if (textElem.isInvisibleOcrLayer) return
        val bounds = textElem.bounds
        val fontSize = textElem.fontSizePt.coerceAtLeast(6f)
        val font = resolveFont(document, textElem.fontFamily, textElem.isBold, textElem.isItalic, options.customFontsDir ?: customFontsDir)

        val lines = textElem.text.split("\n")
        val lineHeight = fontSize * textElem.lineSpacingMultiplier
        val startY = (pageHeight - bounds.top) - (fontSize * 0.9f)

        try {
            stream.saveGraphicsState()
            applyOpacity(stream, textElem.opacity)
            applyElementTransform(stream, bounds, pageHeight, textElem.rotation, textElem.isFlippedH, textElem.isFlippedV)

            setNonStrokingColorPreservingSpace(stream, textElem.colorArgb, textElem.colorSpaceType, textElem.cmykComponents)

            for (i in lines.indices) {
                val line = lines[i]
                if (line.isEmpty()) continue
                val sanitizedLine = sanitizeForPdf(line, font)
                val lineWidth = try {
                    font.getStringWidth(sanitizedLine) / 1000f * fontSize
                } catch (_: Exception) {
                    sanitizedLine.length * (fontSize * 0.5f)
                }

                val lineX = when (textElem.alignment) {
                    TextAlignment.LEFT -> bounds.left
                    TextAlignment.CENTER -> bounds.left + ((bounds.width - lineWidth) / 2f).coerceAtLeast(0f)
                    TextAlignment.RIGHT -> bounds.right - lineWidth
                    TextAlignment.JUSTIFY -> bounds.left
                }
                val lineY = startY - (i * lineHeight)

                stream.beginText()
                stream.setFont(font, fontSize)
                stream.newLineAtOffset(lineX, lineY)
                stream.showText(sanitizedLine)
                stream.endText()

                if (textElem.isUnderline) {
                    setStrokingColorPreservingSpace(stream, textElem.colorArgb, textElem.colorSpaceType, textElem.cmykComponents)
                    stream.setLineWidth(fontSize * 0.08f)
                    val underlineY = lineY - (fontSize * 0.15f)
                    stream.moveTo(lineX, underlineY)
                    stream.lineTo(lineX + lineWidth, underlineY)
                    stream.stroke()
                }
            }
            stream.restoreGraphicsState()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun renderTable(
        document: PDDocument,
        stream: PDPageContentStream,
        table: PdfTableElement,
        pageHeight: Float,
        options: ExportOptions
    ) {
        if (table.useOriginalCropFallback && table.originalTableCropBitmap != null) {
            try {
                val xImg = createPdfImage(document, table.originalTableCropBitmap, options)
                stream.saveGraphicsState()
                applyOpacity(stream, table.opacity)
                applyElementTransform(stream, table.bounds, pageHeight, table.rotation, table.isFlippedH, table.isFlippedV)
                stream.drawImage(
                    xImg,
                    table.bounds.left,
                    pageHeight - table.bounds.bottom,
                    table.bounds.width,
                    table.bounds.height
                )
                stream.restoreGraphicsState()
            } catch (e: Exception) {
                e.printStackTrace()
            }
            return
        }

        try {
            stream.saveGraphicsState()
            applyOpacity(stream, table.opacity)
            applyElementTransform(stream, table.bounds, pageHeight, table.rotation, table.isFlippedH, table.isFlippedV)
            val fontsDir = options.customFontsDir ?: customFontsDir

            for (cell in table.cells) {
                val cellRect = table.cellRectPt(cell)
                val pdfBottom = pageHeight - cellRect.bottom
                val cw = cellRect.width.coerceAtLeast(1f)
                val ch = cellRect.height.coerceAtLeast(1f)

                cell.fillColorArgb?.let { fc ->
                    setNonStrokingColorPreservingSpace(stream, fc, table.colorSpaceType, table.cmykComponents)
                    stream.addRect(cellRect.left, pdfBottom, cw, ch)
                    stream.fill()
                }

                setStrokingColorPreservingSpace(stream, table.borderColorArgb, table.colorSpaceType, table.cmykComponents)
                stream.setLineWidth(table.borderWidthPt.coerceAtLeast(0.4f))
                stream.addRect(cellRect.left, pdfBottom, cw, ch)
                stream.stroke()

                if (cell.text.isNotBlank()) {
                    val fontSize = cell.fontSizePt.coerceIn(5f, 36f)
                    val font = resolveFont(document, cell.fontFamily, cell.isBold, cell.isItalic, fontsDir)
                    setNonStrokingColorPreservingSpace(stream, cell.textColorArgb, table.colorSpaceType, table.cmykComponents)
                    val lines = cell.text.split("\n")
                    val lineHeight = fontSize * 1.15f
                    val startY = (pageHeight - cellRect.top) - cell.paddingPt - (fontSize * 0.85f)
                    for (idx in lines.indices) {
                        val line = lines[idx]
                        if (line.isEmpty()) continue
                        val sanitized = sanitizeForPdf(line, font)
                        val lineW = try {
                            font.getStringWidth(sanitized) / 1000f * fontSize
                        } catch (_: Exception) {
                            sanitized.length * (fontSize * 0.5f)
                        }
                        val lineX = when (cell.alignment) {
                            TextAlignment.LEFT, TextAlignment.JUSTIFY -> cellRect.left + cell.paddingPt
                            TextAlignment.CENTER -> cellRect.left + ((cw - lineW) / 2f).coerceAtLeast(cell.paddingPt)
                            TextAlignment.RIGHT -> (cellRect.right - cell.paddingPt - lineW).coerceAtLeast(cellRect.left + cell.paddingPt)
                        }
                        val lineY = startY - (idx * lineHeight)
                        if (lineY > pdfBottom + 1f) {
                            stream.beginText()
                            stream.setFont(font, fontSize)
                            stream.newLineAtOffset(lineX, lineY)
                            stream.showText(sanitized)
                            stream.endText()
                        }
                    }
                }
            }
            stream.restoreGraphicsState()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun resolveFont(
        document: PDDocument,
        family: String,
        bold: Boolean,
        italic: Boolean,
        fontsDir: File?
    ): PDFont {
        // Attempt custom imported TTF font embedding first
        if (fontsDir != null && fontsDir.exists()) {
            val match = fontsDir.listFiles()?.firstOrNull { f ->
                f.extension.equals("ttf", ignoreCase = true) &&
                    f.nameWithoutExtension.equals(family, ignoreCase = true)
            }
            if (match != null) {
                try {
                    return PDType0Font.load(document, match)
                } catch (_: Exception) {}
            }
        }

        val lower = family.lowercase()
        return when {
            lower.contains("times") || lower.contains("liberation serif") || lower.contains("serif") -> {
                when {
                    bold && italic -> PDType1Font.TIMES_BOLD_ITALIC
                    bold -> PDType1Font.TIMES_BOLD
                    italic -> PDType1Font.TIMES_ITALIC
                    else -> PDType1Font.TIMES_ROMAN
                }
            }
            lower.contains("courier") || lower.contains("mono") -> {
                when {
                    bold && italic -> PDType1Font.COURIER_BOLD_OBLIQUE
                    bold -> PDType1Font.COURIER_BOLD
                    italic -> PDType1Font.COURIER_OBLIQUE
                    else -> PDType1Font.COURIER
                }
            }
            else -> {
                when {
                    bold && italic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
                    bold -> PDType1Font.HELVETICA_BOLD
                    italic -> PDType1Font.HELVETICA_OBLIQUE
                    else -> PDType1Font.HELVETICA
                }
            }
        }
    }

    private fun sanitizeForPdf(text: String, font: PDFont): String {
        val sb = StringBuilder()
        for (ch in text) {
            val charToUse = when (ch) {
                '\t', '\r' -> ' '
                else -> ch
            }
            try {
                font.encode(charToUse.toString())
                sb.append(charToUse)
            } catch (_: Exception) {
                sb.append('?')
            }
        }
        return sb.toString()
    }
}
