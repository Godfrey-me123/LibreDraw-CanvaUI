package com.example.pdf

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import com.example.model.PdfDocumentModel
import com.example.model.PdfExportMode
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Android PrintDocumentAdapter supporting PageRange subsets, High-Quality Print export mode,
 * untouched stream/CMYK/ICC color preservation, and clean cancellation/cleanup.
 */
class PdfPrintDocumentAdapter(
    private val context: Context,
    private val document: PdfDocumentModel,
    private val exportMode: PdfExportMode = PdfExportMode.HIGH_QUALITY_PRINT
) : PrintDocumentAdapter() {

    private var tempPrintFile: File? = null
    private var lastAttributes: PrintAttributes? = null

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback?,
        extras: Bundle?
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback?.onLayoutCancelled()
            return
        }
        lastAttributes = newAttributes

        val info = PrintDocumentInfo.Builder("${document.title.ifBlank { "document" }}.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(document.pageCount)
            .build()

        callback?.onLayoutFinished(info, newAttributes != oldAttributes)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor?,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback?
    ) {
        if (destination == null || callback == null) return
        if (cancellationSignal?.isCanceled == true) {
            callback.onWriteCancelled()
            return
        }

        try {
            val printDir = File(context.cacheDir, "print_temp")
            if (!printDir.exists()) printDir.mkdirs()
            val outFile = File(printDir, "print_${System.currentTimeMillis()}.pdf")
            tempPrintFile = outFile

            val selectedIndices = resolveSelectedPageIndices(pages, document.pageCount)
            val docToPrint = if (selectedIndices.size == document.pageCount) {
                document
            } else {
                val subsetPages = selectedIndices.mapIndexed { newIdx, origIdx ->
                    document.pages[origIdx].copy(pageIndex = newIdx)
                }
                document.copy(pages = subsetPages, sourceFile = null)
            }

            PdfExporter.exportWithOptions(
                context = context,
                model = docToPrint,
                outputFile = outFile,
                options = ExportOptions(
                    mode = exportMode,
                    preserveOriginalStreams = true,
                    preserveMetadata = true
                )
            ).getOrThrow()

            if (cancellationSignal?.isCanceled == true) {
                callback.onWriteCancelled()
                return
            }

            FileInputStream(outFile).use { input ->
                FileOutputStream(destination.fileDescriptor).use { output ->
                    input.copyTo(output)
                }
            }
            val writtenRanges = if (pages.isNullOrEmpty()) arrayOf(PageRange.ALL_PAGES) else pages
            callback.onWriteFinished(writtenRanges)
        } catch (e: Exception) {
            callback.onWriteFailed(e.message ?: "Failed to write print PDF")
        }
    }

    private fun resolveSelectedPageIndices(pages: Array<out PageRange>?, pageCount: Int): List<Int> {
        if (pages.isNullOrEmpty() || pageCount <= 0) return (0 until pageCount).toList()
        val indices = linkedSetOf<Int>()
        for (range in pages) {
            if (range == PageRange.ALL_PAGES) return (0 until pageCount).toList()
            val start = range.start.coerceIn(0, pageCount - 1)
            val end = range.end.coerceIn(start, pageCount - 1)
            for (i in start..end) indices.add(i)
        }
        return if (indices.isEmpty()) (0 until pageCount).toList() else indices.toList()
    }

    override fun onFinish() {
        super.onFinish()
        try {
            tempPrintFile?.delete()
        } catch (_: Exception) {
        }
        tempPrintFile = null
    }
}
