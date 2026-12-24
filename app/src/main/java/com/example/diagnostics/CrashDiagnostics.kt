package com.example.diagnostics

import android.content.Context
import android.os.Debug
import android.util.Log
import com.example.ai.OnnxModelManager
import com.example.ai.PdfBitmapCache
import com.example.pdf.PdfThumbnailProvider
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MemorySnapshot(
    val javaUsedMb: Long,
    val javaMaxMb: Long,
    val nativeAllocatedMb: Long,
    val thumbnailCacheMb: Long,
    val activeOnnxSlot: String
) {
    fun formatSummary(): String =
        "java=${javaUsedMb}/${javaMaxMb}MB native=${nativeAllocatedMb}MB thumbCache=${thumbnailCacheMb}MB activeModel=$activeOnnxSlot"
}

/**
 * Lightweight on-device crash & memory diagnostic logger.
 * Persists uncaught exceptions with memory telemetry to app-private filesDir/crash_reports/
 * so intermittent OOM or native/runtime failures leave concrete evidence across restarts.
 */
object CrashDiagnostics {
    private const val TAG = "LibreDrawDiagnostics"
    private const val MAX_REPORTS = 10
    private const val MAX_LOG_BYTES = 128 * 1024L

    @Volatile
    private var crashDir: File? = null
    @Volatile
    private var installed = false

    fun install(context: Context) {
        val dir = File(context.applicationContext.filesDir, "crash_reports")
        if (!dir.exists()) dir.mkdirs()
        crashDir = dir

        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                recordFatalException(thread, throwable)
            } catch (_: Throwable) {
                // Never throw inside uncaught exception handler
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    fun captureMemorySnapshot(): MemorySnapshot {
        val rt = Runtime.getRuntime()
        val javaUsed = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val javaMax = rt.maxMemory() / (1024L * 1024L)
        val nativeMb = try {
            Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
        } catch (_: Throwable) {
            0L
        }
        val thumbMb = PdfThumbnailProvider.currentCacheBytes() / (1024L * 1024L)
        return MemorySnapshot(
            javaUsedMb = javaUsed,
            javaMaxMb = javaMax,
            nativeAllocatedMb = nativeMb,
            thumbnailCacheMb = thumbMb,
            activeOnnxSlot = OnnxModelManager.activeSlotName()
        )
    }

    fun logEvent(category: String, message: String) {
        val snap = captureMemorySnapshot()
        Log.i(TAG, "[$category] $message | ${snap.formatSummary()}")
    }

    fun logError(category: String, message: String, error: Throwable? = null) {
        val snap = captureMemorySnapshot()
        Log.e(TAG, "[$category] $message | ${snap.formatSummary()}", error)
        appendToRollingLog("ERROR [$category] $message | ${snap.formatSummary()}" +
            if (error != null) "\n${error.javaClass.name}: ${error.message}" else "")
    }

    fun recordFatalException(thread: Thread, throwable: Throwable) {
        val dir = crashDir ?: return
        if (!dir.exists()) dir.mkdirs()
        val snap = captureMemorySnapshot()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val reportFile = File(dir, "crash_$stamp.txt")
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val body = buildString {
            appendLine("timestamp=${Date()}")
            appendLine("thread=${thread.name} (id=${thread.id})")
            appendLine("exception=${throwable.javaClass.name}")
            appendLine("message=${throwable.message}")
            appendLine("memory=${snap.formatSummary()}")
            appendLine("--- stacktrace ---")
            appendLine(sw.toString())
        }
        runCatching {
            reportFile.writeText(body, Charsets.UTF_8)
            pruneOldReports(dir)
        }
        Log.e(TAG, "FATAL on ${thread.name}: ${throwable.javaClass.name}: ${throwable.message} | ${snap.formatSummary()}")
    }

    fun listCrashReports(): List<File> {
        val dir = crashDir ?: return emptyList()
        return dir.listFiles { f -> f.isFile && f.name.startsWith("crash_") && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun clearTemporaryFiles(context: Context) {
        runCatching {
            val aiModels = File(context.filesDir, "ai_models")
            if (aiModels.exists()) {
                aiModels.walkTopDown().forEach { f ->
                    if (f.isFile && (f.name.endsWith(".importing") || f.name.endsWith(".downloading"))) {
                        if (System.currentTimeMillis() - f.lastModified() > 60_000L) {
                            f.delete()
                        }
                    } else if (f.isDirectory && f.name.startsWith("zip_extract_")) {
                        if (System.currentTimeMillis() - f.lastModified() > 60_000L) {
                            f.deleteRecursively()
                        }
                    }
                }
            }
            PdfBitmapCache.clear()
        }
    }

    private fun appendToRollingLog(line: String) {
        val dir = crashDir ?: return
        runCatching {
            val file = File(dir, "runtime_diagnostics.log")
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                file.writeText(line + "\n", Charsets.UTF_8)
            } else {
                file.appendText("${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())} $line\n", Charsets.UTF_8)
            }
        }
    }

    private fun pruneOldReports(dir: File) {
        val reports = dir.listFiles { f -> f.isFile && f.name.startsWith("crash_") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (reports.size > MAX_REPORTS) {
            reports.drop(MAX_REPORTS).forEach { it.delete() }
        }
    }
}
