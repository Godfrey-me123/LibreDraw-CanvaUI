package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import java.io.File
import kotlin.math.roundToInt

/**
 * Generates and caches crisp PDF page thumbnails via Android's framework PdfRenderer
 * for files/URIs, plus fast vector thumbnail rendering from PdfPageModel for working copies.
 */
object PdfThumbnailProvider {

    private const val MAX_CACHE_BYTES = 12 * 1024 * 1024 // 12 MB thumbnail budget

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    fun getCached(key: String): Bitmap? = synchronized(memoryCache) { memoryCache.get(key) }

    fun putCached(key: String, bitmap: Bitmap) {
        if (bitmap.byteCount >= MAX_CACHE_BYTES) return
        synchronized(memoryCache) {
            memoryCache.put(key, bitmap)
        }
    }

    fun evictPrefix(prefix: String) = synchronized(memoryCache) {
        memoryCache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { memoryCache.remove(it) }
    }

    fun evictAll() = synchronized(memoryCache) {
        memoryCache.evictAll()
    }

    fun currentCacheBytes(): Int = synchronized(memoryCache) { memoryCache.size() }

    fun cacheEntryCount(): Int = synchronized(memoryCache) { memoryCache.snapshot().size }

    fun maxCacheBytes(): Int = MAX_CACHE_BYTES

    fun renderFileThumbnail(
        file: File,
        pageIndex: Int = 0,
        targetWidthPx: Int = 220
    ): Bitmap? {
        if (!file.exists()) return null
        val key = "${file.absolutePath}_${file.lastModified()}_p$pageIndex"
        getCached(key)?.let { return it }

        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                renderFromPfd(pfd, pageIndex, targetWidthPx)?.also { bmp ->
                    putCached(key, bmp)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun renderUriThumbnail(
        context: Context,
        uri: Uri,
        pageIndex: Int = 0,
        targetWidthPx: Int = 220
    ): Bitmap? {
        val key = "${uri}_p$pageIndex"
        getCached(key)?.let { return it }

        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                renderFromPfd(pfd, pageIndex, targetWidthPx)?.also { bmp ->
                    putCached(key, bmp)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun renderFromPfd(
        pfd: ParcelFileDescriptor,
        pageIndex: Int,
        targetWidthPx: Int
    ): Bitmap? {
        return PdfRenderer(pfd).use { renderer ->
            if (pageIndex !in 0 until renderer.pageCount) return null
            renderer.openPage(pageIndex).use { page ->
                val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                val w = targetWidthPx.coerceIn(64, 480)
                val h = (w * aspect).roundToInt().coerceIn(64, 640)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.drawColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        }
    }

    fun renderPageModelThumbnail(
        page: PdfPageModel,
        targetWidthPx: Int = 180
    ): Bitmap {
        val aspect = page.heightPt / page.widthPt.coerceAtLeast(1f)
        val w = targetWidthPx.coerceIn(64, 400)
        val h = (w * aspect).roundToInt().coerceIn(64, 560)
        val scale = w.toFloat() / page.widthPt.coerceAtLeast(1f)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bg = page.backgroundConfig
        if (!bg.isRemoved && bg.colorArgb != null) {
            canvas.drawColor(bg.colorArgb.toInt())
        } else {
            canvas.drawColor(Color.WHITE)
        }
        if (!bg.isRemoved && bg.imageBitmap != null) {
            val dst = RectF(0f, 0f, w.toFloat(), h.toFloat())
            canvas.drawBitmap(bg.imageBitmap, null, dst, null)
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (elem in page.visibleActiveElements) {
            if (elem is PdfImageElement && elem.isBackgroundImage && (bg.isRemoved || bg.imageBitmap != null)) {
                continue
            }
            val rect = RectF(
                elem.bounds.left * scale,
                elem.bounds.top * scale,
                elem.bounds.right * scale,
                elem.bounds.bottom * scale
            )
            when (elem) {
                is PdfShapeElement -> {
                    if (elem.fillColorArgb != null) {
                        paint.style = Paint.Style.FILL
                        paint.color = elem.fillColorArgb.toInt()
                        canvas.drawRect(rect, paint)
                    }
                    paint.style = Paint.Style.STROKE
                    paint.color = elem.strokeColorArgb.toInt()
                    paint.strokeWidth = (elem.strokeWidthPt * scale).coerceAtLeast(1f)
                    if (elem.shapeType == ShapeType.LINE || elem.shapeType == ShapeType.ARROW) {
                        if (elem.shapeType == ShapeType.LINE) {
                            if (rect.width() >= rect.height()) {
                                val cy = rect.centerY()
                                canvas.drawLine(rect.left, cy, rect.right, cy, paint)
                            } else {
                                val cx = rect.centerX()
                                canvas.drawLine(cx, rect.top, cx, rect.bottom, paint)
                            }
                        } else {
                            canvas.drawLine(rect.left, rect.top, rect.right, rect.bottom, paint)
                        }
                    } else {
                        canvas.drawRect(rect, paint)
                    }
                }
                is PdfImageElement -> {
                    elem.bitmap?.let { imgBmp ->
                        paint.alpha = (elem.opacity * 255).roundToInt().coerceIn(0, 255)
                        canvas.drawBitmap(imgBmp, null, rect, paint)
                        paint.alpha = 255
                    }
                }
                is PdfTextElement -> {
                    if (elem.isInvisibleOcrLayer) continue
                    paint.style = Paint.Style.FILL
                    paint.color = elem.colorArgb.toInt()
                    paint.textSize = (elem.fontSizePt * scale).coerceAtLeast(3f)
                    val firstLine = elem.text.lineSequence().firstOrNull() ?: ""
                    canvas.drawText(firstLine, rect.left, rect.top + paint.textSize, paint)
                }
                is PdfTableElement -> {
                    paint.style = Paint.Style.STROKE
                    paint.color = elem.borderColorArgb.toInt()
                    paint.strokeWidth = (elem.borderWidthPt * scale).coerceAtLeast(0.8f)
                    for (cell in elem.cells) {
                        val cr = elem.cellRectPt(cell)
                        val rRect = RectF(cr.left * scale, cr.top * scale, cr.right * scale, cr.bottom * scale)
                        cell.fillColorArgb?.let { fc ->
                            paint.style = Paint.Style.FILL
                            paint.color = fc.toInt()
                            canvas.drawRect(rRect, paint)
                            paint.style = Paint.Style.STROKE
                            paint.color = elem.borderColorArgb.toInt()
                        }
                        canvas.drawRect(rRect, paint)
                    }
                }
            }
        }
        return bmp
    }
}
