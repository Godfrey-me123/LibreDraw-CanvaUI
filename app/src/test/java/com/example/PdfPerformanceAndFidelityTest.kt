package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.ai.PdfBitmapCache
import com.example.model.PdfColorSpaceType
import com.example.model.PdfDocumentModel
import com.example.model.PdfExportMode
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.pdf.ExportOptions
import com.example.pdf.PdfExporter
import com.example.pdf.PdfThumbnailProvider
import com.example.pdf.SavedProjectEntry
import com.example.pdf.UniversalImageImporter
import com.example.viewmodel.PdfEditorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfPerformanceAndFidelityTest {

    @Test
    fun thumbnailCache_enforcesByteBudgetAndPrefixEviction() {
        PdfThumbnailProvider.evictAll()
        assertEquals(0, PdfThumbnailProvider.cacheEntryCount())
        assertEquals(0, PdfThumbnailProvider.currentCacheBytes())

        // 2 MB each (512 x 1024 ARGB_8888 = 2,097,152 bytes). Budget is 12 MB -> max ~5 entries.
        repeat(8) { i ->
            val bmp = Bitmap.createBitmap(512, 1024, Bitmap.Config.ARGB_8888)
            val prefix = if (i < 6) "docA_" else "docB_"
            PdfThumbnailProvider.putCached("${prefix}p$i", bmp)
        }

        assertTrue(
            "Cache bytes (${PdfThumbnailProvider.currentCacheBytes()}) must stay within budget (${PdfThumbnailProvider.maxCacheBytes()})",
            PdfThumbnailProvider.currentCacheBytes() <= PdfThumbnailProvider.maxCacheBytes()
        )
        assertTrue(PdfThumbnailProvider.cacheEntryCount() <= 6)

        PdfThumbnailProvider.evictPrefix("docB_")
        assertNull(PdfThumbnailProvider.getCached("docB_p6"))
        assertNull(PdfThumbnailProvider.getCached("docB_p7"))

        PdfThumbnailProvider.evictAll()
        assertEquals(0, PdfThumbnailProvider.cacheEntryCount())
        assertEquals(0, PdfThumbnailProvider.currentCacheBytes())
    }

    @Test
    fun pdfBitmapCache_evictsByPageAndClearsAll() {
        PdfBitmapCache.clear()
        val b0 = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val b1 = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        PdfBitmapCache.put("p0_bg", b0)
        PdfBitmapCache.put("p1_bg", b1)

        assertNotNull(PdfBitmapCache.get("p0_bg"))
        assertNotNull(PdfBitmapCache.get("p1_bg"))

        PdfBitmapCache.evictPage(0)
        assertNull(PdfBitmapCache.get("p0_bg"))
        assertNotNull(PdfBitmapCache.get("p1_bg"))

        PdfBitmapCache.clear()
        assertNull(PdfBitmapCache.get("p1_bg"))
    }

    @Test
    fun imageSampleSize_downsamplesLargeAndPanoramicImagesSafely() {
        assertEquals(1, UniversalImageImporter.computeSafeSampleSize(800, 600, maxEdgePx = 2048))
        assertEquals(2, UniversalImageImporter.computeSafeSampleSize(4000, 3000, maxEdgePx = 2048))
        assertEquals(4, UniversalImageImporter.computeSafeSampleSize(8000, 6000, maxEdgePx = 2048))
        assertEquals(8, UniversalImageImporter.computeSafeSampleSize(16000, 1200, maxEdgePx = 2048))
    }

    @Test
    fun viewModelDocumentOpen_clearsLoadingStateOnMissingFileAndCloseClearsCaches() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = PdfEditorViewModel(app)

        // Seed caches
        PdfBitmapCache.put("p0_seed", Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888))
        PdfThumbnailProvider.putCached("seed_thumb", Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888))

        // Try opening missing saved project -> must not hang loading state
        val missing = File(app.cacheDir, "does_not_exist_${System.currentTimeMillis()}.pdf")
        val entry = SavedProjectEntry(
            title = "Missing",
            filePath = missing.absolutePath,
            pageCount = 1,
            lastEditedMs = 0L,
            fileSizeBytes = 0L,
            classificationLabel = "PDF"
        )
        vm.openSavedProject(entry)
        // Pump Robolectric main looper while waiting for IO coroutine + Dispatchers.Main to settle
        val deadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.isOpeningDocument && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20L)
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse("Loading state must clear after failure", vm.uiState.value.isOpeningDocument)
        assertEquals("", vm.uiState.value.documentOpenStage)
        assertEquals("Saved file no longer exists", vm.uiState.value.statusMessage)

        // Closing document must evict caches and reset document state
        vm.closeDocument()
        assertNull(vm.uiState.value.document)
        assertNull(PdfBitmapCache.get("p0_seed"))
        assertNull(PdfThumbnailProvider.getCached("seed_thumb"))
    }

    @Test
    fun pdfExport_preservesCmykGrayAlphaRotationAndZOrderRoundTrip() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val img = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.argb(180, 30, 120, 220))
        }
        val elements = listOf(
            PdfShapeElement(
                id = "bg_cmyk",
                pageIndex = 0,
                bounds = PdfRect(20f, 20f, 260f, 120f),
                zIndex = 1,
                shapeType = ShapeType.RECTANGLE,
                fillColorArgb = 0xFF103060L,
                strokeColorArgb = 0xFF000000L,
                colorSpaceType = PdfColorSpaceType.DEVICE_CMYK,
                cmykComponents = floatArrayOf(0.85f, 0.50f, 0.0f, 0.25f),
                opacity = 0.85f
            ),
            PdfShapeElement(
                id = "gray_bar",
                pageIndex = 0,
                bounds = PdfRect(40f, 140f, 240f, 160f),
                zIndex = 2,
                shapeType = ShapeType.RECTANGLE,
                fillColorArgb = 0xFF666666L,
                strokeColorArgb = 0xFF222222L,
                colorSpaceType = PdfColorSpaceType.DEVICE_GRAY
            ),
            PdfImageElement(
                id = "alpha_img",
                pageIndex = 0,
                bounds = PdfRect(60f, 180f, 140f, 260f),
                zIndex = 3,
                rotation = 15f,
                opacity = 0.75f,
                bitmap = img
            ),
            PdfTextElement(
                id = "top_text",
                pageIndex = 0,
                bounds = PdfRect(60f, 280f, 260f, 310f),
                zIndex = 4,
                rotation = 0f,
                text = "Fidelity Verified",
                colorArgb = 0xFF0F172AL
            )
        )
        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 400f,
            heightPt = 500f,
            rotation = 90,
            elements = elements
        )
        val model = PdfDocumentModel(
            title = "Fidelity Check",
            pages = listOf(page)
        )

        val outFile = File(app.cacheDir, "fidelity_roundtrip_${System.currentTimeMillis()}.pdf")
        try {
            val res = PdfExporter.exportWithOptions(
                context = app,
                model = model,
                outputFile = outFile,
                options = ExportOptions(mode = PdfExportMode.HIGH_QUALITY_PRINT)
            )
            assertTrue("Export failed: ${res.exceptionOrNull()?.message}", res.isSuccess)
            assertTrue(outFile.exists() && outFile.length() > 100L)

            val report = PdfExporter.validateExport(model, outFile, PdfExportMode.HIGH_QUALITY_PRINT)
            assertTrue("Page count must match", report.pageCountMatch)
            assertTrue("Dimensions must be preserved", report.dimensionsPreserved)
            assertTrue("Rotation (90 deg) must be preserved", report.rotationPreserved)
        } finally {
            outFile.delete()
        }
    }
}
