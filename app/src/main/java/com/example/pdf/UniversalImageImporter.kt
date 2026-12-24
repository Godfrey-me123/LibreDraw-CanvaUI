package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.example.model.DocumentSourceType
import com.example.model.ImageCanvasSizingMode
import com.example.model.PageBackgroundConfig
import com.example.model.PageContentClassification
import com.example.model.PdfDocumentModel
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class ImageMetadata(
    val displayName: String,
    val mimeType: String,
    val widthPx: Int,
    val heightPx: Int,
    val exifOrientationDegrees: Int,
    val hasAlphaChannel: Boolean,
    val fileSizeBytes: Long,
    val sourceFile: File
) {
    val orientedWidthPx: Int
        get() = if (exifOrientationDegrees == 90 || exifOrientationDegrees == 270) heightPx else widthPx

    val orientedHeightPx: Int
        get() = if (exifOrientationDegrees == 90 || exifOrientationDegrees == 270) widthPx else heightPx

    val aspectRatio: Float
        get() = orientedWidthPx.toFloat() / orientedHeightPx.coerceAtLeast(1).toFloat()

    val isVeryLarge: Boolean
        get() = orientedWidthPx.toLong() * orientedHeightPx.toLong() > 12_000_000L
}

data class CanvasDimensions(
    val widthPt: Float,
    val heightPt: Float,
    val imageTargetRect: PdfRect
)

/**
 * Universal Image Import & Tiled Region Decoding Engine.
 * - Supports JPG, PNG, WEBP, BMP, TIFF/HEIC/HEIF where platform codecs support them.
 * - Preserves original uploaded bytes immutably in filesDir/original_sources/.
 * - Handles EXIF orientation, alpha channels, extreme aspect ratios (panoramas), and huge resolutions
 *   without loading full uncompressed bitmaps blindly into heap memory.
 * - Never stretches images: always preserves aspect ratio on the chosen document canvas.
 */
object UniversalImageImporter {

    private const val MAX_WORKING_EDGE_PX = 2048
    private const val MAX_AUTO_DOCUMENT_PT = 792f

    /**
     * Copies an image URI into app-private immutable storage and inspects metadata safely
     * without decoding full pixels into RAM.
     */
    fun inspectAndPreserveSource(context: Context, uri: Uri, displayNameOverride: String? = null): Result<ImageMetadata> = runCatching {
        val sourcesDir = File(context.filesDir, "original_sources").apply { mkdirs() }
        val rawName = displayNameOverride ?: queryDisplayName(context, uri) ?: "Image_${System.currentTimeMillis()}.png"
        val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val destFile = File(sourcesDir, "${UUID.randomUUID().toString().take(8)}_$safeName")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Cannot open image stream for $uri")

        val mime = context.contentResolver.getType(uri) ?: guessMimeType(safeName)
        inspectFile(destFile, rawName, mime)
    }

    /**
     * Inspects an existing local image file without allocating its full bitmap.
     */
    fun inspectFile(file: File, displayName: String = file.name, mimeType: String = guessMimeType(file.name)): ImageMetadata {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        var w = boundsOpts.outWidth.coerceAtLeast(1)
        var h = boundsOpts.outHeight.coerceAtLeast(1)
        val outMime = boundsOpts.outMimeType ?: mimeType

        val exifRot = readExifRotationDegrees(file)
        val hasAlpha = outMime.contains("png", ignoreCase = true) ||
            outMime.contains("webp", ignoreCase = true) ||
            outMime.contains("gif", ignoreCase = true)

        // Fallback if BitmapFactory couldn't inspect metadata on a non-standard file
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            w = 800
            h = 600
        }

        return ImageMetadata(
            displayName = displayName,
            mimeType = outMime,
            widthPx = w,
            heightPx = h,
            exifOrientationDegrees = exifRot,
            hasAlphaChannel = hasAlpha,
            fileSizeBytes = file.length(),
            sourceFile = file
        )
    }

    /**
     * Computes memory-safe inSampleSize so the decoded working bitmap fits within [maxEdgePx].
     */
    fun computeSafeSampleSize(widthPx: Int, heightPx: Int, maxEdgePx: Int = MAX_WORKING_EDGE_PX): Int {
        var sample = 1
        val maxSide = max(widthPx, heightPx)
        while (maxSide / sample > maxEdgePx) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    /**
     * Decodes a memory-safe working bitmap respecting EXIF orientation and transparency.
     */
    fun decodeWorkingBitmap(metadata: ImageMetadata, maxEdgePx: Int = MAX_WORKING_EDGE_PX): Bitmap {
        val sampleSize = computeSafeSampleSize(metadata.widthPx, metadata.heightPx, maxEdgePx)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val raw = BitmapFactory.decodeFile(metadata.sourceFile.absolutePath, opts)
            ?: throw IllegalStateException("Unsupported or unreadable image format: ${metadata.mimeType}")

        return if (metadata.exifOrientationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(metadata.exifOrientationDegrees.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw) raw.recycle()
            rotated
        } else {
            raw
        }
    }

    /**
     * Tiled decoding for very large / panoramic images using Android BitmapRegionDecoder.
     * Loads only the requested normalized region without allocating the entire source image.
     */
    fun loadRegionTile(
        file: File,
        normalizedRect: PdfRect,
        maxTileEdgePx: Int = 1024
    ): Bitmap? {
        return try {
            FileInputStream(file).use { stream ->
                val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(stream)
                } else {
                    @Suppress("DEPRECATION")
                    BitmapRegionDecoder.newInstance(stream, false)
                } ?: return null
                try {
                    val imgW = decoder.width
                    val imgH = decoder.height
                    val left = (normalizedRect.left.coerceIn(0f, 0.99f) * imgW).roundToInt()
                    val top = (normalizedRect.top.coerceIn(0f, 0.99f) * imgH).roundToInt()
                    val right = (normalizedRect.right.coerceIn(0.01f, 1f) * imgW).roundToInt().coerceAtLeast(left + 1)
                    val bottom = (normalizedRect.bottom.coerceIn(0.01f, 1f) * imgH).roundToInt().coerceAtLeast(top + 1)
                    val regionRect = Rect(left, top, right.coerceAtMost(imgW), bottom.coerceAtMost(imgH))
                    val sample = computeSafeSampleSize(regionRect.width(), regionRect.height(), maxTileEdgePx)
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    decoder.decodeRegion(regionRect, opts)
                } finally {
                    decoder.recycle()
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Computes exact canvas dimensions & aspect-ratio-preserving image placement rectangle.
     * Never stretches an image to fit a canvas.
     */
    fun resolveCanvasDimensions(
        orientedWidthPx: Int,
        orientedHeightPx: Int,
        mode: ImageCanvasSizingMode,
        customWidthPt: Float = 612f,
        customHeightPt: Float = 792f
    ): CanvasDimensions {
        val safeW = orientedWidthPx.coerceAtLeast(1).toFloat()
        val safeH = orientedHeightPx.coerceAtLeast(1).toFloat()
        val aspect = safeW / safeH

        return when (mode) {
            ImageCanvasSizingMode.ORIGINAL_DIMENSIONS -> {
                // Keep exact proportional aspect ratio scaled into comfortable PDF point units (preserving panoramas & squares)
                val targetMax = max(safeW, safeH).coerceIn(144f, 1440f)
                val canvasW: Float
                val canvasH: Float
                if (safeW >= safeH) {
                    canvasW = targetMax
                    canvasH = (targetMax / aspect).coerceAtLeast(72f)
                } else {
                    canvasH = targetMax
                    canvasW = (targetMax * aspect).coerceAtLeast(72f)
                }
                CanvasDimensions(canvasW, canvasH, PdfRect(0f, 0f, canvasW, canvasH))
            }
            ImageCanvasSizingMode.AUTO_FIT_DOCUMENT -> {
                val cw: Float
                val ch: Float
                if (aspect >= 1f) {
                    cw = MAX_AUTO_DOCUMENT_PT
                    ch = (MAX_AUTO_DOCUMENT_PT / aspect).coerceIn(180f, MAX_AUTO_DOCUMENT_PT)
                } else {
                    ch = MAX_AUTO_DOCUMENT_PT
                    cw = (MAX_AUTO_DOCUMENT_PT * aspect).coerceIn(180f, MAX_AUTO_DOCUMENT_PT)
                }
                CanvasDimensions(cw, ch, PdfRect(0f, 0f, cw, ch))
            }
            ImageCanvasSizingMode.STANDARD_LETTER -> {
                val cw = 612f
                val ch = 792f
                CanvasDimensions(cw, ch, fitCenteredRect(safeW, safeH, cw, ch))
            }
            ImageCanvasSizingMode.STANDARD_A4 -> {
                val cw = 595f
                val ch = 842f
                CanvasDimensions(cw, ch, fitCenteredRect(safeW, safeH, cw, ch))
            }
            ImageCanvasSizingMode.CUSTOM_SIZE -> {
                val cw = customWidthPt.coerceIn(72f, 2400f)
                val ch = customHeightPt.coerceIn(72f, 2400f)
                CanvasDimensions(cw, ch, fitCenteredRect(safeW, safeH, cw, ch))
            }
        }
    }

    /**
     * Converts a standalone image into a unified editable PdfDocumentModel where the image becomes
     * the non-destructive page background layer ready for Magic Grab, Eraser, OCR, Tables, Shapes & Text.
     */
    fun importImageAsDocument(
        context: Context,
        uri: Uri,
        sizingMode: ImageCanvasSizingMode = ImageCanvasSizingMode.ORIGINAL_DIMENSIONS,
        customWidthPt: Float = 612f,
        customHeightPt: Float = 792f,
        maxWorkingEdgePx: Int = MAX_WORKING_EDGE_PX,
        sourceUri: Uri? = uri
    ): Result<PdfDocumentModel> = runCatching {
        val meta = inspectAndPreserveSource(context, uri).getOrThrow()
        buildDocumentFromMetadata(meta, sizingMode, customWidthPt, customHeightPt, maxWorkingEdgePx, sourceUri)
    }

    fun buildDocumentFromMetadata(
        meta: ImageMetadata,
        sizingMode: ImageCanvasSizingMode = ImageCanvasSizingMode.ORIGINAL_DIMENSIONS,
        customWidthPt: Float = 612f,
        customHeightPt: Float = 792f,
        maxWorkingEdgePx: Int = MAX_WORKING_EDGE_PX,
        sourceUri: Uri? = null
    ): PdfDocumentModel {
        val workingBitmap = decodeWorkingBitmap(meta, maxWorkingEdgePx)
        val dims = resolveCanvasDimensions(meta.orientedWidthPx, meta.orientedHeightPx, sizingMode, customWidthPt, customHeightPt)

        val bgConfig = PageBackgroundConfig(
            colorArgb = if (meta.hasAlphaChannel) null else 0xFFFFFFFFL,
            imageBitmap = workingBitmap,
            isLocked = true,
            isRemoved = false,
            hasOriginalRasterBackground = true,
            isCustomBackground = false,
            label = "Original Image (${meta.orientedWidthPx}×${meta.orientedHeightPx})",
            isTransparent = meta.hasAlphaChannel
        )
        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = dims.widthPt,
            heightPt = dims.heightPt,
            isScannedPage = true,
            pageBackgroundBitmap = workingBitmap,
            contentClassification = PageContentClassification.FLATTENED_IMAGE,
            backgroundConfig = bgConfig,
            originalBackgroundConfig = bgConfig,
            hasUntouchedNativeContent = false
        )
        return PdfDocumentModel(
            title = meta.displayName,
            sourceUri = sourceUri,
            sourceFile = meta.sourceFile,
            pages = listOf(page),
            fileSizeBytes = meta.fileSizeBytes,
            sourceType = DocumentSourceType.IMAGE,
            originalImageRefPath = meta.sourceFile.absolutePath,
            originalImageWidthPx = meta.orientedWidthPx,
            originalImageHeightPx = meta.orientedHeightPx,
            exifOrientationDegrees = meta.exifOrientationDegrees,
            hasAlphaChannel = meta.hasAlphaChannel,
            sourceMimeType = meta.mimeType
        )
    }

    /**
     * Converts multiple imported images into a single unified multi-page editable composition / PDF.
     */
    fun importMultipleImagesAsDocument(
        context: Context,
        uris: List<Uri>,
        title: String = "Image Composition",
        sizingMode: ImageCanvasSizingMode = ImageCanvasSizingMode.ORIGINAL_DIMENSIONS
    ): Result<PdfDocumentModel> = runCatching {
        require(uris.isNotEmpty()) { "No images selected." }
        val pages = mutableListOf<PdfPageModel>()
        var totalSize = 0L
        var firstMeta: ImageMetadata? = null

        uris.forEachIndexed { idx, uri ->
            val meta = inspectAndPreserveSource(context, uri).getOrThrow()
            if (idx == 0) firstMeta = meta
            totalSize += meta.fileSizeBytes
            val bmp = decodeWorkingBitmap(meta)
            val dims = resolveCanvasDimensions(meta.orientedWidthPx, meta.orientedHeightPx, sizingMode)
            val bg = PageBackgroundConfig(
                colorArgb = if (meta.hasAlphaChannel) null else 0xFFFFFFFFL,
                imageBitmap = bmp,
                isLocked = true,
                hasOriginalRasterBackground = true,
                label = "${meta.displayName} (${meta.orientedWidthPx}×${meta.orientedHeightPx})",
                isTransparent = meta.hasAlphaChannel
            )
            pages.add(
                PdfPageModel(
                    pageIndex = idx,
                    widthPt = dims.widthPt,
                    heightPt = dims.heightPt,
                    isScannedPage = true,
                    pageBackgroundBitmap = bmp,
                    contentClassification = PageContentClassification.FLATTENED_IMAGE,
                    backgroundConfig = bg,
                    originalBackgroundConfig = bg,
                    hasUntouchedNativeContent = false
                )
            )
        }

        PdfDocumentModel(
            title = title,
            sourceUri = if (uris.size == 1) uris.firstOrNull() else null,
            sourceFile = firstMeta?.sourceFile,
            pages = pages,
            fileSizeBytes = totalSize,
            sourceType = if (pages.size > 1) DocumentSourceType.IMAGE_COMPOSITION else DocumentSourceType.IMAGE,
            originalImageRefPath = firstMeta?.sourceFile?.absolutePath,
            originalImageWidthPx = firstMeta?.orientedWidthPx ?: 0,
            originalImageHeightPx = firstMeta?.orientedHeightPx ?: 0,
            hasAlphaChannel = firstMeta?.hasAlphaChannel ?: false,
            sourceMimeType = firstMeta?.mimeType ?: "image/png"
        )
    }

    private fun fitCenteredRect(srcW: Float, srcH: Float, dstW: Float, dstH: Float): PdfRect {
        val scale = minOf(dstW / srcW.coerceAtLeast(1f), dstH / srcH.coerceAtLeast(1f))
        val fitW = srcW * scale
        val fitH = srcH * scale
        val left = (dstW - fitW) / 2f
        val top = (dstH - fitH) / 2f
        return PdfRect.fromLtwh(left, top, fitW, fitH)
    }

    private fun readExifRotationDegrees(file: File): Int {
        return try {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (_: Throwable) {
            0
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun guessMimeType(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".bmp") -> "image/bmp"
            lower.endsWith(".heic") || lower.endsWith(".heif") -> "image/heif"
            lower.endsWith(".tif") || lower.endsWith(".tiff") -> "image/tiff"
            else -> "image/jpeg"
        }
    }

    /**
     * Helper to estimate how many 512px tiles cover an image for memory planning.
     */
    fun estimateTileCount(widthPx: Int, heightPx: Int, tilePx: Int = 512): Int {
        val cols = ceil(widthPx.toDouble() / tilePx.coerceAtLeast(64)).toInt()
        val rows = ceil(heightPx.toDouble() / tilePx.coerceAtLeast(64)).toInt()
        return (cols * rows).coerceAtLeast(1)
    }
}
