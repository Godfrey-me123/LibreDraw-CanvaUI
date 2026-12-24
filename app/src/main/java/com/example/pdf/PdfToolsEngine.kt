package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.model.PdfDocumentModel
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class PdfSearchHit(
    val pageIndex: Int,
    val elementId: String,
    val matchedText: String,
    val previewSnippet: String,
    val bounds: PdfRect
)

data class DocumentComparisonResult(
    val pageCountA: Int,
    val pageCountB: Int,
    val modifiedPages: List<Int>,
    val textAddedCount: Int,
    val textRemovedCount: Int,
    val summary: String
)

data class ReusableAssetEntry(
    val id: String,
    val name: String,
    val kind: String, // "SIGNATURE", "STAMP", "LOGO", "OBJECT"
    val filePath: String,
    val createdAtMs: Long
) {
    val file: File get() = File(filePath)
}

/**
 * Professional PDF Utility Suite (Phase 8):
 * Search, Find & Replace, Merge, Split, Extract Images, Page Operations,
 * Reusable Signature/Stamp/Object Library, Custom Font Import, Version Snapshots, and Document Comparison.
 */
object PdfToolsEngine {

    // 1. Advanced PDF Search
    fun search(
        document: PdfDocumentModel,
        query: String,
        caseSensitive: Boolean = false
    ): List<PdfSearchHit> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val hits = mutableListOf<PdfSearchHit>()
        for (page in document.pages) {
            for (elem in page.activeElements) {
                when (elem) {
                    is PdfTextElement -> {
                        if (elem.text.contains(needle, ignoreCase = !caseSensitive)) {
                            hits.add(
                                PdfSearchHit(
                                    pageIndex = page.pageIndex,
                                    elementId = elem.id,
                                    matchedText = needle,
                                    previewSnippet = elem.text.take(64),
                                    bounds = elem.bounds
                                )
                            )
                        }
                    }
                    is PdfTableElement -> {
                        val matchedCell = elem.cells.firstOrNull { it.text.contains(needle, ignoreCase = !caseSensitive) }
                        if (matchedCell != null) {
                            hits.add(
                                PdfSearchHit(
                                    pageIndex = page.pageIndex,
                                    elementId = elem.id,
                                    matchedText = needle,
                                    previewSnippet = matchedCell.text.take(64),
                                    bounds = elem.bounds
                                )
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
        return hits
    }

    // 2. Find and Replace across all pages or a single page
    fun findAndReplace(
        document: PdfDocumentModel,
        find: String,
        replaceWith: String,
        caseSensitive: Boolean = false,
        pageIndexOnly: Int? = null
    ): Pair<PdfDocumentModel, Int> {
        if (find.isEmpty()) return document to 0
        var totalReplacements = 0
        val newPages = document.pages.map { page ->
            if (pageIndexOnly != null && page.pageIndex != pageIndexOnly) return@map page
            var pageChanged = false
            val newElements = page.elements.map { elem ->
                if (!elem.isDeleted && !page.isEffectivelyLocked(elem)) {
                    when (elem) {
                        is PdfTextElement -> {
                            if (elem.text.contains(find, ignoreCase = !caseSensitive)) {
                                val updatedText = elem.text.replace(find, replaceWith, ignoreCase = !caseSensitive)
                                if (updatedText != elem.text) {
                                    totalReplacements++
                                    pageChanged = true
                                    elem.copy(text = updatedText, isModified = true)
                                } else elem
                            } else elem
                        }
                        is PdfTableElement -> {
                            var tableChanged = false
                            val updatedCells = elem.cells.map { cell ->
                                if (cell.text.contains(find, ignoreCase = !caseSensitive)) {
                                    val newCellText = cell.text.replace(find, replaceWith, ignoreCase = !caseSensitive)
                                    if (newCellText != cell.text) {
                                        totalReplacements++
                                        tableChanged = true
                                        cell.copy(text = newCellText)
                                    } else cell
                                } else cell
                            }
                            if (tableChanged) {
                                pageChanged = true
                                elem.copy(cells = updatedCells, isModified = true)
                            } else elem
                        }
                        else -> elem
                    }
                } else elem
            }
            if (pageChanged) page.copy(elements = newElements, hasUntouchedNativeContent = false) else page
        }
        return document.copy(pages = newPages, isModified = document.isModified || totalReplacements > 0) to totalReplacements
    }

    // 3. Page Operations: rotate, crop, duplicate, delete, reorder
    fun rotatePage(doc: PdfDocumentModel, pageIndex: Int, deltaDegrees: Int): PdfDocumentModel {
        val page = doc.getPage(pageIndex) ?: return doc
        val nextRot = ((page.rotation + deltaDegrees) % 360 + 360) % 360
        return doc.withUpdatedPage(page.copy(rotation = nextRot))
    }

    fun cropPage(doc: PdfDocumentModel, pageIndex: Int, insetFraction: Float): PdfDocumentModel {
        val page = doc.getPage(pageIndex) ?: return doc
        val f = insetFraction.coerceIn(0f, 0.25f)
        val cropBox = if (f <= 0.001f) null else PdfRect(
            left = page.widthPt * f,
            top = page.heightPt * f,
            right = page.widthPt * (1f - f),
            bottom = page.heightPt * (1f - f)
        )
        return doc.withUpdatedPage(page.copy(cropBoxPt = cropBox))
    }

    fun duplicatePage(doc: PdfDocumentModel, pageIndex: Int): PdfDocumentModel {
        val source = doc.getPage(pageIndex) ?: return doc
        val mutable = doc.pages.toMutableList()
        val cloned = source.copy(
            pageIndex = pageIndex + 1,
            elements = source.elements.map { it.copyWith() },
            hasUntouchedNativeContent = false
        )
        mutable.add(pageIndex + 1, cloned)
        return doc.copy(pages = reindexPages(mutable), isModified = true)
    }

    fun movePage(doc: PdfDocumentModel, fromIndex: Int, toIndex: Int): PdfDocumentModel {
        if (fromIndex !in doc.pages.indices || toIndex !in doc.pages.indices || fromIndex == toIndex) return doc
        val mutable = doc.pages.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return doc.copy(pages = reindexPages(mutable), isModified = true)
    }

    fun deletePage(doc: PdfDocumentModel, pageIndex: Int): PdfDocumentModel {
        if (doc.pages.size <= 1 || pageIndex !in doc.pages.indices) return doc
        val mutable = doc.pages.toMutableList()
        mutable.removeAt(pageIndex)
        return doc.copy(pages = reindexPages(mutable), isModified = true)
    }

    private fun reindexPages(pages: List<PdfPageModel>): List<PdfPageModel> {
        return pages.mapIndexed { newIdx, p ->
            p.copy(
                pageIndex = newIdx,
                elements = p.elements.map { e ->
                    when (e) {
                        is PdfTextElement -> e.copy(pageIndex = newIdx)
                        is PdfImageElement -> e.copy(pageIndex = newIdx)
                        is PdfShapeElement -> e.copy(pageIndex = newIdx)
                        is PdfTableElement -> e.copy(pageIndex = newIdx)
                    }
                }
            )
        }
    }

    // 4. Genuine PDF Merge & Split via PDFBox
    fun mergePdfFiles(files: List<File>, outputFile: File): Result<File> = runCatching {
        require(files.isNotEmpty()) { "No PDF files provided to merge." }
        val merger = PDFMergerUtility()
        merger.destinationFileName = outputFile.absolutePath
        for (f in files) {
            merger.addSource(f)
        }
        merger.mergeDocuments(null)
        outputFile
    }

    fun splitPdfFile(sourceFile: File, pageIndices: List<Int>, outputFile: File): Result<File> = runCatching {
        val src = PDDocument.load(sourceFile)
        val out = PDDocument()
        try {
            for (idx in pageIndices) {
                if (idx in 0 until src.numberOfPages) {
                    out.importPage(src.getPage(idx))
                }
            }
            FileOutputStream(outputFile).use { out.save(it) }
        } finally {
            out.close()
            src.close()
        }
        outputFile
    }

    // 5. Extract All Embedded Images as PNGs
    fun extractAllImages(document: PdfDocumentModel, outDir: File): List<File> {
        if (!outDir.exists()) outDir.mkdirs()
        val files = mutableListOf<File>()
        for (page in document.pages) {
            for ((idx, img) in page.activeElements.filterIsInstance<PdfImageElement>().withIndex()) {
                val bmp = img.bitmap ?: continue
                val f = File(outDir, "${document.title.take(16).replace(Regex("[^A-Za-z0-9_]"), "_")}_p${page.pageIndex + 1}_img${idx + 1}.png")
                FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                files.add(f)
            }
        }
        return files
    }

    // 6. Document Comparison
    fun compareDocuments(a: PdfDocumentModel, b: PdfDocumentModel): DocumentComparisonResult {
        val maxPages = maxOf(a.pageCount, b.pageCount)
        val modifiedPages = mutableListOf<Int>()
        var added = 0
        var removed = 0
        for (i in 0 until maxPages) {
            val pa = a.getPage(i)
            val pb = b.getPage(i)
            if (pa == null || pb == null) {
                modifiedPages.add(i)
                continue
            }
            val textsA = pa.activeElements.filterIsInstance<PdfTextElement>().map { it.text.trim() }.toSet()
            val textsB = pb.activeElements.filterIsInstance<PdfTextElement>().map { it.text.trim() }.toSet()
            val diffAdded = textsB - textsA
            val diffRemoved = textsA - textsB
            if (diffAdded.isNotEmpty() || diffRemoved.isNotEmpty() || pa.rotation != pb.rotation) {
                modifiedPages.add(i)
                added += diffAdded.size
                removed += diffRemoved.size
            }
        }
        val summary = if (modifiedPages.isEmpty()) {
            "No structural or text differences detected across $maxPages page(s)."
        } else {
            "${modifiedPages.size} page(s) changed (+$added added, -$removed removed text blocks)."
        }
        return DocumentComparisonResult(a.pageCount, b.pageCount, modifiedPages, added, removed, summary)
    }

    // 7. Reusable Signature / Stamp / Object Asset Library
    fun saveReusableAsset(context: Context, name: String, kind: String, bitmap: Bitmap): ReusableAssetEntry {
        val dir = File(context.filesDir, "asset_library/$kind")
        if (!dir.exists()) dir.mkdirs()
        val id = UUID.randomUUID().toString().take(8)
        val cleanName = name.ifBlank { kind }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = File(dir, "${cleanName}_$id.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return ReusableAssetEntry(id, name.ifBlank { kind }, kind, file.absolutePath, System.currentTimeMillis())
    }

    fun listReusableAssets(context: Context, kind: String? = null): List<ReusableAssetEntry> {
        val root = File(context.filesDir, "asset_library")
        if (!root.exists()) return emptyList()
        val dirs = if (kind != null) listOf(File(root, kind)) else root.listFiles()?.filter { it.isDirectory } ?: emptyList()
        val entries = mutableListOf<ReusableAssetEntry>()
        for (d in dirs) {
            if (!d.exists()) continue
            d.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }?.forEach { f ->
                entries.add(
                    ReusableAssetEntry(
                        id = f.nameWithoutExtension.takeLast(8),
                        name = f.nameWithoutExtension.substringBeforeLast("_").replace("_", " "),
                        kind = d.name,
                        filePath = f.absolutePath,
                        createdAtMs = f.lastModified()
                    )
                )
            }
        }
        return entries.sortedByDescending { it.createdAtMs }
    }

    fun loadAssetBitmap(entry: ReusableAssetEntry): Bitmap? {
        return try { BitmapFactory.decodeFile(entry.filePath) } catch (_: Exception) { null }
    }

    // 8. Custom TTF Font Import & Listing
    fun importCustomFont(context: Context, uri: Uri, displayName: String): Result<File> = runCatching {
        val fontsDir = File(context.filesDir, "custom_fonts")
        if (!fontsDir.exists()) fontsDir.mkdirs()
        val clean = displayName.removeSuffix(".ttf").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(fontsDir, "$clean.ttf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Unable to read selected font file.")
        PdfExporter.setCustomFontsDirectory(fontsDir)
        target
    }

    fun listCustomFonts(context: Context): List<String> {
        val fontsDir = File(context.filesDir, "custom_fonts")
        if (!fontsDir.exists()) return emptyList()
        PdfExporter.setCustomFontsDirectory(fontsDir)
        return fontsDir.listFiles { f -> f.isFile && f.extension.equals("ttf", ignoreCase = true) }
            ?.map { it.nameWithoutExtension }?.sorted() ?: emptyList()
    }

    // 9. Autosave & Project Version History snapshots
    fun saveVersionSnapshot(context: Context, document: PdfDocumentModel, label: String = "Auto"): Result<File> = runCatching {
        val cleanTitle = document.title.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(context.filesDir, "version_history/$cleanTitle")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "v_${System.currentTimeMillis()}_${label.replace(Regex("[^A-Za-z0-9_-]"), "_")}.pdf")
        PdfExporter.export(context, document, file).getOrThrow()
        // Keep newest 10 snapshots per document to manage storage
        val all = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        if (all.size > 10) all.drop(10).forEach { it.delete() }
        file
    }

    fun listVersionSnapshots(context: Context, title: String): List<File> {
        val cleanTitle = title.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(context.filesDir, "version_history/$cleanTitle")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.extension.equals("pdf", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
    }
}
