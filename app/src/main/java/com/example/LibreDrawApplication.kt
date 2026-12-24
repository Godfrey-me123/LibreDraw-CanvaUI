package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import com.example.ai.OnnxModelManager
import com.example.ai.PdfBitmapCache
import com.example.diagnostics.CrashDiagnostics
import com.example.pdf.PdfThumbnailProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class LibreDrawApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashDiagnostics.install(applicationContext)
        CrashDiagnostics.clearTemporaryFiles(applicationContext)
        PDFBoxResourceLoader.init(applicationContext)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            CrashDiagnostics.logEvent("MemoryTrim", "level=$level — clearing caches and idle ONNX session")
            PdfBitmapCache.clear()
            PdfThumbnailProvider.evictAll()
            OnnxModelManager.releaseSessionIfIdle()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        CrashDiagnostics.logEvent("LowMemory", "Releasing caches and idle ONNX session")
        PdfBitmapCache.clear()
        PdfThumbnailProvider.evictAll()
        OnnxModelManager.releaseSessionIfIdle()
    }
}
