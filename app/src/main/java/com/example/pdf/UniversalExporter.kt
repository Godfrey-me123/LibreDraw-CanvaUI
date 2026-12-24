package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import com.example.ai.DocumentStructureEngine
import com.example.model.BlendModeType
import com.example.model.ImageCanvasSizingMode
import com.example.model.ImageExportFormat
import com.example.model.ImageFitMode
import com.example.model.PdfDocumentModel
import com.example.model.PdfElement
import com.example.model.PdfExportMode
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import java.io.File
import java.io.FileOutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Universal Image & Document Export Engine.
 * Renders from the single unified PdfDocumentModel so PDFs, standalone photos, transparent PNGs,
 * layered compositions, and multi-image documents all export cleanly without separate pipelines.
 */
object UniversalExporter {

    fun export(
        context: Context,
        document: PdfDocumentModel,
        outputFile: File,
        format: ImageExportFormat,
        pageIndex: Int = 0,
        quality: Int = 92,
        targetMaxEdgePx: Int? = null,
        pdfOptions: ExportOptions = ExportOptions(mode = PdfExportMode.EDITABLE_PDF)
    ): Result<File> = runCatching {
        outputFile.parentFile?.mkdirs()

        if (format == ImageExportFormat.PDF) {
            return@runCatching PdfExporter.exportWithOptions(context, document, outputFile, pdfOptions).getOrThrow()
        }

        val page = document.pages.getOrNull(pageIndex)
            ?: document.pages.firstOrNull()
            ?: throw IllegalStateException("Document has no pages to export.")

        val transparentBackground = (format == ImageExportFormat.TRANSPARENT_PNG) ||
            (format != ImageExportFormat.JPEG && (page.backgroundConfig.isTransparent || page.backgroundConfig.isRemoved))

        val rendered = renderPageToBitmap(
            page = page,
            transparentBackground = transparentBackground,
            maxEdgePx = targetMaxEdgePx ?: defaultMaxEdgeForPage(page),
            forceOpaqueWhiteIfNeeded = (format == ImageExportFormat.JPEG)
        )

        val finalBitmap = if (targetMaxEdgePx != null && targetMaxEdgePx > 0) {
            scalePreservingAspect(rendered, targetMaxEdgePx)
        } else {
            rendered
        }

        try {
            FileOutputStream(outputFile).use { fos ->
                val compressFormat = when (format) {
                    ImageExportFormat.PNG, ImageExportFormat.TRANSPARENT_PNG -> Bitmap.CompressFormat.PNG
                    ImageExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
                    ImageExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    ImageExportFormat.PDF -> Bitmap.CompressFormat.PNG
                }
                val ok = finalBitmap.compress(compressFormat, quality.coerceIn(1, 100), fos)
                if (!ok) {
                    throw IllegalStateException("Failed to encode bitmap as ${format.displayName}.")
                }
                fos.flush()
            }
        } finally {
            if (finalBitmap !== rendered) finalBitmap.recycle()
            rendered.recycle()
        }
        outputFile
    }

    /**
     * Renders a single unified PdfPageModel (PDF page, image canvas, or blank canvas) into an ARGB bitmap.
     */
    fun renderPageToBitmap(
        page: PdfPageModel,
        transparentBackground: Boolean = false,
        maxEdgePx: Int = 1600,
        forceOpaqueWhiteIfNeeded: Boolean = false
    ): Bitmap {
        val safeW = page.widthPt.coerceAtLeast(1f)
        val safeH = page.heightPt.coerceAtLeast(1f)
        val scale = maxEdgePx.toFloat() / max(safeW, safeH)
        val bmpW = (safeW * scale).roundToInt().coerceAtLeast(1)
        val bmpH = (safeH * scale).roundToInt().coerceAtLeast(1)

        val out = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 1. Background fill / transparency
        val bg = page.backgroundConfig
        if (forceOpaqueWhiteIfNeeded) {
            out.eraseColor(Color.WHITE)
        } else if (!transparentBackground && !bg.isTransparent && !bg.isRemoved) {
            val fillColor = (bg.colorArgb?.toInt()) ?: Color.WHITE
            out.eraseColor(fillColor)
        } else {
            out.eraseColor(Color.TRANSPARENT)
        }

        // 2. Background bitmap (with optional blur)
        val rawBgBmp = when {
            transparentBackground && bg.isRemoved -> null
            bg.isRemoved -> null
            bg.imageBitmap != null -> bg.imageBitmap
            !transparentBackground -> page.pageBackgroundBitmap
            else -> page.pageBackgroundBitmap?.takeIf { !bg.isTransparent }
        }
        if (rawBgBmp != null && !rawBgBmp.isRecycled) {
            val toDraw = if (bg.backgroundBlurRadiusPx > 0.5f) {
                DocumentStructureEngine.blurBitmap(rawBgBmp, bg.backgroundBlurRadiusPx)
            } else {
                rawBgBmp
            }
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(toDraw, null, RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat()), bgPaint)
            if (toDraw !== rawBgBmp) toDraw.recycle()
        }

        // 3. Elements in strict z-order honoring flips, rotation, opacity, blend modes, masks
        val ordered = page.activeElements.filter { it.isVisible }.sortedBy { it.zIndex }
        for (el in ordered) {
            canvas.save()
            val cx = el.bounds.centerX * scale
            val cy = el.bounds.centerY * scale
            canvas.rotate(el.rotation, cx, cy)
            if (el.isFlippedH || el.isFlippedV) {
                canvas.scale(if (el.isFlippedH) -1f else 1f, if (el.isFlippedV) -1f else 1f, cx, cy)
            }

            val dest = RectF(
                el.bounds.left * scale,
                el.bounds.top * scale,
                el.bounds.right * scale,
                el.bounds.bottom * scale
            )

            when (el) {
                is PdfImageElement -> drawImageElement(canvas, el, dest)
                is PdfShapeElement -> drawShapeElement(canvas, el, dest, scale)
                is PdfTextElement -> drawTextElement(canvas, el, dest, scale)
                is PdfTableElement -> drawTableElement(canvas, el, dest, scale)
            }

            canvas.restore()
        }

        return out
    }

    /**
     * Exports a single selected layer element onto a tight transparent PNG.
     */
    fun exportSelectedLayerAsPng(element: PdfElement, outputFile: File): Result<File> = runCatching {
        outputFile.parentFile?.mkdirs()
        if (element is PdfImageElement && element.bitmap != null && !element.bitmap.isRecycled) {
            val bmp = applyFlipsIfNeeded(element.bitmap, element.isFlippedH, element.isFlippedV)
            FileOutputStream(outputFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                fos.flush()
            }
            if (bmp !== element.bitmap) bmp.recycle()
            return@runCatching outputFile
        }

        val pad = 8f
        val scale = 2.0f
        val w = ((element.bounds.width + pad * 2) * scale).roundToInt().coerceAtLeast(16)
        val h = ((element.bounds.height + pad * 2) * scale).roundToInt().coerceAtLeast(16)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(out)
        val localRect = RectF(pad * scale, pad * scale, (pad + element.bounds.width) * scale, (pad + element.bounds.height) * scale)
        canvas.save()
        if (element.isFlippedH || element.isFlippedV) {
            canvas.scale(
                if (element.isFlippedH) -1f else 1f,
                if (element.isFlippedV) -1f else 1f,
                localRect.centerX(),
                localRect.centerY()
            )
        }
        when (element) {
            is PdfImageElement -> drawImageElement(canvas, element, localRect)
            is PdfShapeElement -> drawShapeElement(canvas, element, localRect, scale, offsetX = element.bounds.left - pad, offsetY = element.bounds.top - pad)
            is PdfTextElement -> drawTextElement(canvas, element, localRect, scale)
            is PdfTableElement -> drawTableElement(canvas, element, localRect, scale)
        }
        canvas.restore()

        FileOutputStream(outputFile).use { fos ->
            out.compress(Bitmap.CompressFormat.PNG, 100, fos)
            fos.flush()
        }
        out.recycle()
        outputFile
    }

    /**
     * Batch-exports all pages of a PDF or multi-page image composition as individual image files.
     */
    fun exportAllPagesAsImages(
        context: Context,
        document: PdfDocumentModel,
        outDir: File,
        format: ImageExportFormat = ImageExportFormat.PNG,
        quality: Int = 92
    ): List<File> {
        outDir.mkdirs()
        val effectiveFormat = if (format == ImageExportFormat.PDF) ImageExportFormat.PNG else format
        val baseName = document.title.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "page" }
        return document.pages.mapIndexedNotNull { idx, _ ->
            val file = File(outDir, "${baseName}_p${idx + 1}.${effectiveFormat.extension}")
            export(context, document, file, effectiveFormat, pageIndex = idx, quality = quality).getOrNull()
        }
    }

    /**
     * Converts multiple image URIs directly into a unified multi-page PDF file.
     */
    fun convertImagesToPdf(
        context: Context,
        imageUris: List<Uri>,
        outputFile: File,
        sizingMode: ImageCanvasSizingMode = ImageCanvasSizingMode.ORIGINAL_DIMENSIONS
    ): Result<File> = runCatching {
        val model = UniversalImageImporter.importMultipleImagesAsDocument(
            context = context,
            uris = imageUris,
            title = outputFile.nameWithoutExtension,
            sizingMode = sizingMode
        ).getOrThrow()
        PdfExporter.exportWithOptions(
            context = context,
            model = model,
            outputFile = outputFile,
            options = ExportOptions(mode = PdfExportMode.EDITABLE_PDF, preserveOriginalStreams = false)
        ).getOrThrow()
    }

    fun scalePreservingAspect(source: Bitmap, maxEdgePx: Int): Bitmap {
        val w = source.width
        val h = source.height
        val longest = max(w, h)
        if (longest <= maxEdgePx || maxEdgePx <= 0) return source
        val scale = maxEdgePx.toFloat() / longest.toFloat()
        val nw = (w * scale).roundToInt().coerceAtLeast(1)
        val nh = (h * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, nw, nh, true)
    }

    private fun drawImageElement(canvas: Canvas, el: PdfImageElement, dest: RectF) {
        val bmp = el.bitmap ?: return
        if (bmp.isRecycled) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (el.opacity.coerceIn(0f, 1f) * 255).roundToInt()
            xfermode = blendModeToXfermode(el.blendMode)
        }
        val crop = el.cropNormalizedRect
        val src = Rect(
            (crop.left.coerceIn(0f, 0.99f) * bmp.width).roundToInt(),
            (crop.top.coerceIn(0f, 0.99f) * bmp.height).roundToInt(),
            (crop.right.coerceIn(0.01f, 1f) * bmp.width).roundToInt().coerceAtLeast(1),
            (crop.bottom.coerceIn(0.01f, 1f) * bmp.height).roundToInt().coerceAtLeast(1)
        )
        val target = when (el.fitMode) {
            ImageFitMode.STRETCH -> dest
            ImageFitMode.FIT_CENTER -> {
                val aspect = src.width().toFloat() / src.height().coerceAtLeast(1).toFloat()
                val boxAspect = dest.width() / dest.height().coerceAtLeast(1f)
                if (aspect > boxAspect) {
                    val h = dest.width() / aspect
                    val top = dest.centerY() - h / 2f
                    RectF(dest.left, top, dest.right, top + h)
                } else {
                    val w = dest.height() * aspect
                    val left = dest.centerX() - w / 2f
                    RectF(left, dest.top, left + w, dest.bottom)
                }
            }
            ImageFitMode.FILL_CROP -> dest
        }
        canvas.drawBitmap(bmp, src, target, paint)
    }

    private fun drawShapeElement(
        canvas: Canvas,
        el: PdfShapeElement,
        dest: RectF,
        scale: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ) {
        val opacityAlpha = (el.opacity.coerceIn(0f, 1f) * 255).roundToInt()
        val xfer = blendModeToXfermode(el.blendMode)

        if (el.anchorPoints.size >= 2) {
            val path = Path()
            el.anchorPoints.forEachIndexed { idx, pt ->
                val px = (pt.xPt - offsetX) * scale
                val py = (pt.yPt - offsetY) * scale
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            if (el.isClosedPath) path.close()

            el.fillColorArgb?.let { fc ->
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = fc.toInt()
                    alpha = ((Color.alpha(fc.toInt()) / 255f) * opacityAlpha).roundToInt()
                    xfermode = xfer
                }
                canvas.drawPath(path, fillPaint)
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = el.strokeColorArgb.toInt()
                strokeWidth = (el.strokeWidthPt * scale).coerceAtLeast(1f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                alpha = opacityAlpha
                xfermode = xfer
            }
            canvas.drawPath(path, strokePaint)
            return
        }

        el.fillColorArgb?.let { fc ->
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = fc.toInt()
                alpha = ((Color.alpha(fc.toInt()) / 255f) * opacityAlpha).roundToInt()
                xfermode = xfer
            }
            when (el.shapeType) {
                ShapeType.RECTANGLE -> canvas.drawRect(dest, fillPaint)
                ShapeType.ROUNDED_RECT -> canvas.drawRoundRect(dest, 10f * scale, 10f * scale, fillPaint)
                ShapeType.CIRCLE -> canvas.drawOval(dest, fillPaint)
                else -> {}
            }
        }

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = el.strokeColorArgb.toInt()
            strokeWidth = (el.strokeWidthPt * scale).coerceAtLeast(1f)
            strokeCap = Paint.Cap.ROUND
            alpha = opacityAlpha
            xfermode = xfer
        }
        when (el.shapeType) {
            ShapeType.RECTANGLE -> canvas.drawRect(dest, strokePaint)
            ShapeType.ROUNDED_RECT -> canvas.drawRoundRect(dest, 10f * scale, 10f * scale, strokePaint)
            ShapeType.CIRCLE -> canvas.drawOval(dest, strokePaint)
            ShapeType.LINE -> {
                if (dest.width() >= dest.height()) {
                    canvas.drawLine(dest.left, dest.centerY(), dest.right, dest.centerY(), strokePaint)
                } else {
                    canvas.drawLine(dest.centerX(), dest.top, dest.centerX(), dest.bottom, strokePaint)
                }
            }
            ShapeType.ARROW -> {
                canvas.drawLine(dest.left, dest.centerY(), dest.right, dest.centerY(), strokePaint)
                val head = 10f * scale
                val angle = atan2(0.0, dest.width().toDouble())
                val x1 = (dest.right - head * cos(angle - 0.5)).toFloat()
                val y1 = (dest.centerY() - head * sin(angle - 0.5)).toFloat()
                val x2 = (dest.right - head * cos(angle + 0.5)).toFloat()
                val y2 = (dest.centerY() - head * sin(angle + 0.5)).toFloat()
                canvas.drawLine(dest.right, dest.centerY(), x1, y1, strokePaint)
                canvas.drawLine(dest.right, dest.centerY(), x2, y2, strokePaint)
            }
        }
    }

    private fun drawTextElement(canvas: Canvas, el: PdfTextElement, dest: RectF, scale: Float) {
        if (el.isInvisibleOcrLayer) return
        val style = when {
            el.isBold && el.isItalic -> Typeface.BOLD_ITALIC
            el.isBold -> Typeface.BOLD
            el.isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = el.colorArgb.toInt()
            alpha = (el.opacity.coerceIn(0f, 1f) * 255).roundToInt()
            textSize = (el.fontSizePt * scale).coerceAtLeast(6f)
            typeface = Typeface.create(resolveTypefaceFamily(el.fontFamily), style)
            isUnderlineText = el.isUnderline
            xfermode = blendModeToXfermode(el.blendMode)
            textAlign = when (el.alignment) {
                TextAlignment.CENTER -> Paint.Align.CENTER
                TextAlignment.RIGHT -> Paint.Align.RIGHT
                else -> Paint.Align.LEFT
            }
        }
        val lines = el.text.split("\n")
        val lineHeight = paint.textSize * el.lineSpacingMultiplier.coerceIn(0.9f, 2.5f)
        var y = dest.top - paint.ascent()
        val x = when (el.alignment) {
            TextAlignment.CENTER -> dest.centerX()
            TextAlignment.RIGHT -> dest.right
            else -> dest.left
        }
        for (line in lines) {
            canvas.drawText(line, x, y, paint)
            y += lineHeight
        }
    }

    private fun drawTableElement(canvas: Canvas, table: PdfTableElement, dest: RectF, scale: Float) {
        val alphaVal = (table.opacity.coerceIn(0f, 1f) * 255).roundToInt()
        if (table.useOriginalCropFallback && table.originalTableCropBitmap != null && !table.originalTableCropBitmap.isRecycled) {
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = alphaVal
                xfermode = blendModeToXfermode(table.blendMode)
            }
            canvas.drawBitmap(table.originalTableCropBitmap, null, dest, imgPaint)
            return
        }

        val boundsW = table.bounds.width.coerceAtLeast(1f)
        val boundsH = table.bounds.height.coerceAtLeast(1f)
        val destW = dest.width().coerceAtLeast(1f)
        val destH = dest.height().coerceAtLeast(1f)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = table.borderColorArgb.toInt()
            alpha = alphaVal
            strokeWidth = (table.borderWidthPt * scale).coerceAtLeast(1f)
        }

        for (cell in table.cells) {
            val cellPdf = table.cellRectPt(cell)
            val cLeft = dest.left + ((cellPdf.left - table.bounds.left) / boundsW) * destW
            val cTop = dest.top + ((cellPdf.top - table.bounds.top) / boundsH) * destH
            val cRight = dest.left + ((cellPdf.right - table.bounds.left) / boundsW) * destW
            val cBottom = dest.top + ((cellPdf.bottom - table.bounds.top) / boundsH) * destH
            val cRect = RectF(cLeft, cTop, cRight, cBottom)

            cell.fillColorArgb?.let { fc ->
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = fc.toInt()
                    alpha = ((Color.alpha(fc.toInt()) / 255f) * alphaVal).roundToInt()
                }
                canvas.drawRect(cRect, fillPaint)
            }
            canvas.drawRect(cRect, borderPaint)

            if (cell.text.isNotBlank()) {
                val style = when {
                    cell.isBold && cell.isItalic -> Typeface.BOLD_ITALIC
                    cell.isBold -> Typeface.BOLD
                    cell.isItalic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = cell.textColorArgb.toInt()
                    alpha = alphaVal
                    textSize = (cell.fontSizePt * scale).coerceAtLeast(5f)
                    typeface = Typeface.create(resolveTypefaceFamily(cell.fontFamily), style)
                }
                val padPx = cell.paddingPt * scale
                val lineHeight = textPaint.textSize * 1.15f
                canvas.save()
                canvas.clipRect(cRect)
                cell.text.split("\n").forEachIndexed { idx, line ->
                    val tw = textPaint.measureText(line)
                    val tx = when (cell.alignment) {
                        TextAlignment.LEFT, TextAlignment.JUSTIFY -> cRect.left + padPx
                        TextAlignment.CENTER -> cRect.left + ((cRect.width() - tw) / 2f).coerceAtLeast(padPx)
                        TextAlignment.RIGHT -> (cRect.right - padPx - tw).coerceAtLeast(cRect.left + padPx)
                    }
                    val ty = cRect.top + padPx - textPaint.ascent() + idx * lineHeight
                    canvas.drawText(line, tx, ty, textPaint)
                }
                canvas.restore()
            }
        }
        canvas.drawRect(dest, borderPaint)
    }

    private fun resolveTypefaceFamily(family: String): String = when {
        family.contains("Times", ignoreCase = true) || family.contains("Serif", ignoreCase = true) -> "serif"
        family.contains("Courier", ignoreCase = true) || family.contains("Mono", ignoreCase = true) -> "monospace"
        else -> "sans-serif"
    }

    private fun blendModeToXfermode(blend: BlendModeType): PorterDuffXfermode? = when (blend) {
        BlendModeType.NORMAL -> null
        BlendModeType.MULTIPLY -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        BlendModeType.SCREEN -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        BlendModeType.OVERLAY -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
        BlendModeType.DARKEN -> PorterDuffXfermode(PorterDuff.Mode.DARKEN)
        BlendModeType.LIGHTEN -> PorterDuffXfermode(PorterDuff.Mode.LIGHTEN)
    }

    private fun applyFlipsIfNeeded(source: Bitmap, flipH: Boolean, flipV: Boolean): Bitmap {
        if (!flipH && !flipV) return source
        val matrix = android.graphics.Matrix().apply {
            postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f, source.width / 2f, source.height / 2f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun defaultMaxEdgeForPage(page: PdfPageModel): Int {
        val longestPt = max(page.widthPt, page.heightPt)
        return (longestPt * 2f).roundToInt().coerceIn(800, 2400)
    }
}
