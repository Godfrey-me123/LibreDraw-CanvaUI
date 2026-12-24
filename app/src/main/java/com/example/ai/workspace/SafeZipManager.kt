package com.example.ai.workspace

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ZipEntryInfo(
    val path: String,
    val isDirectory: Boolean,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val isNestedZip: Boolean,
    val isPotentiallyExecutable: Boolean
)

data class ZipExtractReport(
    val outputDir: File,
    val extractedCount: Int,
    val totalBytesExtracted: Long,
    val skippedUnsafeEntries: List<String>,
    val flaggedExecutableEntries: List<String>,
    val nestedArchivesDetected: List<String>
)

/**
 * Security-hardened ZIP archive utility using Android's built-in `java.util.zip`.
 * - Rejects ZIP Slip path traversal (`../`, absolute paths, drive letters).
 * - Caps individual file size, total expanded size, entry count, and nested archive depth.
 * - Flags scripts/binaries without ever executing them.
 * - Never overwrites original user archives.
 */
object SafeZipManager {

    const val MAX_ENTRY_BYTES: Long = 25L * 1024L * 1024L
    const val MAX_TOTAL_BYTES: Long = 150L * 1024L * 1024L
    const val MAX_ENTRIES: Int = 4000
    const val MAX_NESTED_DEPTH: Int = 3

    private val EXECUTABLE_EXTENSIONS = setOf(
        "sh", "bat", "cmd", "exe", "dll", "so", "dex", "apk", "jar", "py", "js", "ps1", "vbs", "msi"
    )
    private val EXCLUDED_BUILD_DIRS = setOf(".gradle", "build", ".git", "node_modules", "__pycache__", ".idea")

    fun listContents(zipFile: File): Result<List<ZipEntryInfo>> = runCatching {
        if (!zipFile.exists() || !zipFile.canRead()) {
            throw IllegalArgumentException("ZIP file does not exist or cannot be read.")
        }
        val items = mutableListOf<ZipEntryInfo>()
        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            var count = 0
            while (entries.hasMoreElements() && count < MAX_ENTRIES) {
                val e = entries.nextElement()
                count++
                val norm = normalizeEntryPath(e.name) ?: continue
                val ext = norm.substringAfterLast('.', "").lowercase()
                items.add(
                    ZipEntryInfo(
                        path = norm,
                        isDirectory = e.isDirectory,
                        compressedSize = e.compressedSize,
                        uncompressedSize = e.size,
                        isNestedZip = !e.isDirectory && ext == "zip",
                        isPotentiallyExecutable = !e.isDirectory && ext in EXECUTABLE_EXTENSIONS
                    )
                )
            }
        }
        items
    }

    fun extractSafely(
        zipStream: InputStream,
        destinationDir: File,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
        maxEntryBytes: Long = MAX_ENTRY_BYTES,
        nestedDepth: Int = 0
    ): Result<ZipExtractReport> = runCatching {
        if (nestedDepth > MAX_NESTED_DEPTH) {
            throw SecurityException("Nested archive depth exceeded maximum ($MAX_NESTED_DEPTH).")
        }
        if (!destinationDir.exists()) destinationDir.mkdirs()
        val canonicalRoot = destinationDir.canonicalPath + File.separator

        var extractedCount = 0
        var totalBytes = 0L
        var entryCount = 0
        val skipped = mutableListOf<String>()
        val executables = mutableListOf<String>()
        val nested = mutableListOf<String>()
        val buffer = ByteArray(8192)

        ZipInputStream(zipStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ENTRIES) {
                    throw SecurityException("Archive contains too many entries (limit $MAX_ENTRIES).")
                }
                val safeRel = normalizeEntryPath(entry.name)
                if (safeRel == null) {
                    skipped.add(entry.name)
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }
                val target = File(destinationDir, safeRel)
                val canonicalTarget = target.canonicalPath
                if (!canonicalTarget.startsWith(canonicalRoot) && canonicalTarget != destinationDir.canonicalPath) {
                    skipped.add(entry.name)
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    var entryBytes = 0L
                    FileOutputStream(target).use { out ->
                        var read = zis.read(buffer)
                        while (read > 0) {
                            entryBytes += read
                            totalBytes += read
                            if (entryBytes > maxEntryBytes) {
                                out.close()
                                target.delete()
                                throw SecurityException("Entry '$safeRel' exceeded max file size (${maxEntryBytes / (1024 * 1024)} MB).")
                            }
                            if (totalBytes > maxTotalBytes) {
                                out.close()
                                target.delete()
                                throw SecurityException("Archive exceeded max expanded size (${maxTotalBytes / (1024 * 1024)} MB).")
                            }
                            out.write(buffer, 0, read)
                            read = zis.read(buffer)
                        }
                    }
                    extractedCount++
                    val ext = safeRel.substringAfterLast('.', "").lowercase()
                    if (ext in EXECUTABLE_EXTENSIONS) executables.add(safeRel)
                    if (ext == "zip") nested.add(safeRel)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        ZipExtractReport(
            outputDir = destinationDir,
            extractedCount = extractedCount,
            totalBytesExtracted = totalBytes,
            skippedUnsafeEntries = skipped,
            flaggedExecutableEntries = executables,
            nestedArchivesDetected = nested
        )
    }

    fun extractSelected(
        zipFile: File,
        destinationDir: File,
        selectedPaths: Set<String>
    ): Result<ZipExtractReport> = runCatching {
        val wanted = selectedPaths.mapNotNull { normalizeEntryPath(it) }.toSet()
        if (!destinationDir.exists()) destinationDir.mkdirs()
        val canonicalRoot = destinationDir.canonicalPath + File.separator
        var count = 0
        var total = 0L
        val skipped = mutableListOf<String>()
        val execs = mutableListOf<String>()
        val nested = mutableListOf<String>()
        ZipFile(zipFile).use { zf ->
            for (path in wanted) {
                val entry = zf.getEntry(path) ?: continue
                if (entry.isDirectory) continue
                val target = File(destinationDir, path)
                if (!target.canonicalPath.startsWith(canonicalRoot)) {
                    skipped.add(path)
                    continue
                }
                target.parentFile?.mkdirs()
                zf.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { out ->
                        val copied = input.copyTo(out)
                        total += copied
                    }
                }
                count++
                val ext = path.substringAfterLast('.', "").lowercase()
                if (ext in EXECUTABLE_EXTENSIONS) execs.add(path)
                if (ext == "zip") nested.add(path)
            }
        }
        ZipExtractReport(destinationDir, count, total, skipped, execs, nested)
    }

    fun createZipFromDirectory(
        sourceDir: File,
        outputZip: File,
        excludeBuildCaches: Boolean = true,
        excludedRelativePaths: Set<String> = emptySet()
    ): Result<File> = runCatching {
        if (!sourceDir.exists() || !sourceDir.isDirectory) {
            throw IllegalArgumentException("Source directory does not exist: ${sourceDir.name}")
        }
        if (outputZip.canonicalPath == sourceDir.canonicalPath) {
            throw IllegalArgumentException("Output ZIP cannot overwrite source directory.")
        }
        outputZip.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmpZip = File(outputZip.parentFile, "${outputZip.name}.tmp")
        val normalizedExcluded = excludedRelativePaths.mapNotNull { normalizeEntryPath(it) }.toSet()
        val rootPath = sourceDir.canonicalPath + File.separator

        ZipOutputStream(FileOutputStream(tmpZip)).use { zos ->
            sourceDir.walkTopDown()
                .onEnter { dir ->
                    if (!excludeBuildCaches) true
                    else dir == sourceDir || dir.name !in EXCLUDED_BUILD_DIRS
                }
                .filter { it.isFile }
                .forEach { file ->
                    val rel = file.canonicalPath.removePrefix(rootPath).replace(File.separatorChar, '/')
                    if (rel.isBlank() || rel in normalizedExcluded || file.canonicalPath == outputZip.canonicalPath) {
                        return@forEach
                    }
                    val entry = ZipEntry(rel)
                    zos.putNextEntry(entry)
                    FileInputStream(file).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
        }

        // Verify newly generated ZIP can be opened cleanly before committing
        ZipFile(tmpZip).use { zf ->
            zf.size()
        }
        if (outputZip.exists()) outputZip.delete()
        if (!tmpZip.renameTo(outputZip)) {
            tmpZip.copyTo(outputZip, overwrite = true)
            tmpZip.delete()
        }
        outputZip
    }

    fun createZipFromEntries(entries: Map<String, ByteArray>, outputZip: File): Result<File> = runCatching {
        outputZip.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmp = File(outputZip.parentFile, "${outputZip.name}.tmp")
        ZipOutputStream(FileOutputStream(tmp)).use { zos ->
            for ((rawPath, bytes) in entries) {
                val safePath = normalizeEntryPath(rawPath)
                    ?: throw SecurityException("Unsafe ZIP entry path rejected: '$rawPath'")
                zos.putNextEntry(ZipEntry(safePath))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        ZipFile(tmp).use { it.size() }
        if (outputZip.exists()) outputZip.delete()
        if (!tmp.renameTo(outputZip)) {
            tmp.copyTo(outputZip, overwrite = true)
            tmp.delete()
        }
        outputZip
    }

    /**
     * Normalizes an entry path and returns null if it contains traversal or absolute prefixes.
     */
    fun normalizeEntryPath(raw: String): String? {
        val cleaned = raw.replace('\\', '/').trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.startsWith("/") || cleaned.contains('\u0000')) return null
        if (Regex("^[A-Za-z]:").containsMatchIn(cleaned)) return null
        val parts = cleaned.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null
        return if (parts.isEmpty()) null else parts.joinToString("/")
    }
}
