package com.example.ai.agent

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.Locale

enum class DetectedFileKind(val label: String) {
    PDF("PDF Document"),
    IMAGE("Image / Photograph"),
    SVG("SVG Vector Graphic"),
    DOCX("Word Document (DOCX)"),
    XLSX("Spreadsheet (XLSX)"),
    PPTX("Presentation (PPTX)"),
    UNKNOWN("Unknown / Unsupported File")
}

sealed class FileRouteDecision {
    data class OpenInPdfEditor(val uri: Uri, val displayName: String, val kind: DetectedFileKind) : FileRouteDecision()
    data class OpenInImageEditor(val uri: Uri, val displayName: String, val kind: DetectedFileKind) : FileRouteDecision()
    data class UnsupportedWorkspace(
        val uri: Uri,
        val displayName: String,
        val kind: DetectedFileKind,
        val reason: String,
        val requiredCapability: String
    ) : FileRouteDecision()
}

/**
 * Detects real file types from MIME metadata, filename extension, and leading magic bytes,
 * then routes uploaded files to LibreDraw's actual supported workspaces without inventing
 * nonexistent viewers or modifying original bytes.
 */
object ChatFileRouter {

    fun route(context: Context, uri: Uri): FileRouteDecision {
        val displayName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "Uploaded file"
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
        val header = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(16)
                val n = stream.read(buf)
                if (n > 0) buf.copyOf(n) else ByteArray(0)
            } ?: ByteArray(0)
        }.getOrDefault(ByteArray(0))

        return routeFromMetadata(uri, displayName, mime, header)
    }

    fun routeFromMetadata(
        uri: Uri,
        displayName: String,
        mimeType: String,
        headerBytes: ByteArray
    ): FileRouteDecision {
        val kind = detectKind(displayName, mimeType.lowercase(Locale.ROOT), headerBytes)
        return when (kind) {
            DetectedFileKind.PDF -> FileRouteDecision.OpenInPdfEditor(uri, displayName, kind)
            DetectedFileKind.IMAGE -> FileRouteDecision.OpenInImageEditor(uri, displayName, kind)
            DetectedFileKind.SVG -> FileRouteDecision.UnsupportedWorkspace(
                uri = uri,
                displayName = displayName,
                kind = kind,
                reason = "LibreDraw does not yet include a native SVG vector import/rendering workspace.",
                requiredCapability = "Export the SVG as a high-resolution PNG or PDF and upload it to open directly in the editor."
            )
            DetectedFileKind.DOCX -> FileRouteDecision.UnsupportedWorkspace(
                uri = uri,
                displayName = displayName,
                kind = kind,
                reason = "LibreDraw does not yet include a native DOCX word-processing viewer/editor.",
                requiredCapability = "Convert the DOCX file to PDF and upload it to open and edit every page natively."
            )
            DetectedFileKind.XLSX -> FileRouteDecision.UnsupportedWorkspace(
                uri = uri,
                displayName = displayName,
                kind = kind,
                reason = "LibreDraw does not yet include a native XLSX spreadsheet viewer/editor.",
                requiredCapability = "Export the spreadsheet as PDF (or screenshot as PNG) to inspect and annotate in LibreDraw."
            )
            DetectedFileKind.PPTX -> FileRouteDecision.UnsupportedWorkspace(
                uri = uri,
                displayName = displayName,
                kind = kind,
                reason = "LibreDraw does not yet include a native PPTX presentation viewer/editor.",
                requiredCapability = "Export the slides as PDF to open and edit each slide inside LibreDraw."
            )
            DetectedFileKind.UNKNOWN -> FileRouteDecision.UnsupportedWorkspace(
                uri = uri,
                displayName = displayName,
                kind = kind,
                reason = "Unrecognized file format (MIME='$mimeType'). Only PDF and common raster images (PNG, JPG, WEBP, BMP, GIF, HEIC) can be opened natively.",
                requiredCapability = "Convert the file to PDF, PNG, or JPG before opening it in LibreDraw."
            )
        }
    }

    fun detectKind(displayName: String, mimeLower: String, header: ByteArray): DetectedFileKind {
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        // 1. Magic-byte detection (highest trust)
        if (header.size >= 4 && header[0] == '%'.code.toByte() && header[1] == 'P'.code.toByte() &&
            header[2] == 'D'.code.toByte() && header[3] == 'F'.code.toByte()
        ) {
            return DetectedFileKind.PDF
        }
        if (header.size >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) {
            return DetectedFileKind.IMAGE
        }
        if (header.size >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return DetectedFileKind.IMAGE
        }
        if (header.size >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) {
            return DetectedFileKind.IMAGE
        }
        if (header.size >= 3 && header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte()) {
            return DetectedFileKind.IMAGE
        }
        if (header.size >= 2 && header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()) {
            return DetectedFileKind.IMAGE
        }
        val headerAscii = runCatching { String(header, Charsets.US_ASCII).lowercase(Locale.ROOT) }.getOrDefault("")
        if ("<svg" in headerAscii) {
            return DetectedFileKind.SVG
        }

        // 2. MIME & extension fallback
        return when {
            mimeLower == "application/pdf" || ext == "pdf" -> DetectedFileKind.PDF
            mimeLower == "image/svg+xml" || ext == "svg" -> DetectedFileKind.SVG
            mimeLower.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "heic", "heif") -> DetectedFileKind.IMAGE
            mimeLower.contains("wordprocessingml") || ext in setOf("docx", "doc") -> DetectedFileKind.DOCX
            mimeLower.contains("spreadsheetml") || ext in setOf("xlsx", "xls") -> DetectedFileKind.XLSX
            mimeLower.contains("presentationml") || ext in setOf("pptx", "ppt") -> DetectedFileKind.PPTX
            else -> DetectedFileKind.UNKNOWN
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
