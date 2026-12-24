package com.example.ai.workspace

import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

data class FileInspectionReport(
    val fileName: String,
    val extension: String,
    val sizeBytes: Long,
    val category: String,
    val isEditableDirectly: Boolean,
    val summary: String,
    val previewExcerpt: String = "",
    val limitationNote: String? = null
)

/**
 * Inspects uploaded files safely across text, source code, markup, Office OOXML archives,
 * ZIPs, PDFs, and images without claiming editability for unsupported binary formats.
 */
object UniversalFileInspector {

    private val TEXT_CODE_EXTS = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "yaml", "yml", "xml",
        "html", "htm", "css", "js", "jsx", "ts", "tsx", "kt", "kts", "java",
        "py", "gradle", "properties", "toml", "sql", "svg"
    )
    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "heic", "heif")
    private val OOXML_EXTS = setOf("docx", "xlsx", "pptx")

    fun inspect(file: File, maxPreviewChars: Int = 2400): FileInspectionReport {
        val name = file.name
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val size = if (file.exists()) file.length() else 0L

        return when {
            ext == "pdf" -> FileInspectionReport(
                fileName = name,
                extension = ext,
                sizeBytes = size,
                category = "PDF Document",
                isEditableDirectly = true,
                summary = "Native PDF (${formatSize(size)}). Opens directly in LibreDraw's PDF Editor preserving original content."
            )
            ext in IMAGE_EXTS -> FileInspectionReport(
                fileName = name,
                extension = ext,
                sizeBytes = size,
                category = "Raster Image",
                isEditableDirectly = true,
                summary = "Raster image (${ext.uppercase()}, ${formatSize(size)}). Opens in LibreDraw's Image Editor & supports multimodal vision analysis."
            )
            ext == "zip" -> {
                val entries = SafeZipManager.listContents(file).getOrElse { emptyList() }
                val execCount = entries.count { it.isPotentiallyExecutable }
                val preview = entries.take(25).joinToString("\n") {
                    if (it.isDirectory) "${it.path}/" else "${it.path} (${formatSize(it.uncompressedSize)})"
                }
                FileInspectionReport(
                    fileName = name,
                    extension = ext,
                    sizeBytes = size,
                    category = "ZIP Archive",
                    isEditableDirectly = true,
                    summary = "ZIP archive with ${entries.size} entries (${formatSize(size)})${if (execCount > 0) ", $execCount script/binary file(s) flagged (never executed)" else ""}.",
                    previewExcerpt = preview
                )
            }
            ext in OOXML_EXTS -> {
                val entryCount = runCatching {
                    ZipFile(file).use { zf ->
                        val names = mutableListOf<String>()
                        val en = zf.entries()
                        while (en.hasMoreElements() && names.size < 20) names.add(en.nextElement().name)
                        names
                    }
                }.getOrDefault(emptyList())
                val docKind = when (ext) {
                    "docx" -> "Word Document (DOCX)"
                    "xlsx" -> "Excel Spreadsheet (XLSX)"
                    else -> "PowerPoint Presentation (PPTX)"
                }
                FileInspectionReport(
                    fileName = name,
                    extension = ext,
                    sizeBytes = size,
                    category = docKind,
                    isEditableDirectly = false,
                    summary = "Inspected $docKind (${formatSize(size)}, ${entryCount.size}+ internal OpenXML parts).",
                    previewExcerpt = entryCount.joinToString("\n"),
                    limitationNote = "LibreDraw can inspect and generate new editable $ext files via Document Builder, but does not yet provide an interactive visual $ext canvas editor."
                )
            }
            ext in TEXT_CODE_EXTS -> {
                val text = runCatching {
                    file.inputStream().bufferedReader(Charsets.UTF_8).use { reader ->
                        val buf = CharArray(maxPreviewChars)
                        val n = reader.read(buf)
                        if (n > 0) String(buf, 0, n) else ""
                    }
                }.getOrDefault("")
                val lines = text.lines().size
                val category = when (ext) {
                    "kt", "kts", "java" -> "JVM / Android Source Code"
                    "js", "jsx", "ts", "tsx", "html", "css" -> "Web Source Code"
                    "py" -> "Python Source Code"
                    "svg" -> "SVG Vector Markup"
                    "csv", "tsv" -> "Tabular Data"
                    else -> "Structured Text / Config"
                }
                FileInspectionReport(
                    fileName = name,
                    extension = ext,
                    sizeBytes = size,
                    category = category,
                    isEditableDirectly = ext != "svg",
                    summary = "$category (${formatSize(size)}, previewing $lines line(s)).",
                    previewExcerpt = text,
                    limitationNote = if (ext == "svg") "SVG markup can be inspected or regenerated as text; there is no visual SVG canvas editor yet." else null
                )
            }
            else -> FileInspectionReport(
                fileName = name,
                extension = ext.ifBlank { "unknown" },
                sizeBytes = size,
                category = "Unsupported / Binary File",
                isEditableDirectly = false,
                summary = "Detected file '$name' (${formatSize(size)}). No editing adapter is registered for '.$ext'.",
                limitationNote = "Convert to PDF, PNG/JPG, ZIP, or a supported text/code format before editing."
            )
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "%.1f MB".format(bytes / (1024f * 1024f))
    }
}
