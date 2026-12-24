package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiProcessingOrchestrator
import com.example.ai.LayoutReconstructionEngine
import com.example.ai.LocalAiProviderConfig
import com.example.ai.LocalAiProviderManager
import com.example.ai.LocalAiProviderType
import com.example.ai.ObjectClassificationEngine
import com.example.ai.ObjectSegmentationEngine
import com.example.ai.OnnxModelManager
import com.example.ai.QualityAssuranceEngine
import com.example.ai.ReconstructedObject
import com.example.ai.RecoveryInfo
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.PdfColorSpaceType
import com.example.model.PdfDocumentModel
import com.example.model.PdfExportMode
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.pdf.BackgroundInpaintingEngine
import com.example.pdf.ExportOptions
import com.example.pdf.PdfExporter
import com.example.pdf.PdfToolsEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiReconstructionAndToolsTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        OnnxModelManager.initialize(context)
    }

    private fun fillRect(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        val w = bmp.width
        val h = bmp.height
        for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(h)) {
            for (x in left.coerceAtLeast(0) until right.coerceAtMost(w)) {
                bmp.setPixel(x, y, color)
            }
        }
    }

    private fun fillCircle(bmp: Bitmap, cx: Int, cy: Int, r: Int, color: Int) {
        val w = bmp.width
        val h = bmp.height
        val r2 = r * r
        for (y in (cy - r).coerceAtLeast(0)..(cy + r).coerceAtMost(h - 1)) {
            for (x in (cx - r).coerceAtLeast(0)..(cx + r).coerceAtMost(w - 1)) {
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy <= r2) bmp.setPixel(x, y, color)
            }
        }
    }

    private fun createSyntheticPageBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        fillRect(bmp, 30, 30, 90, 80, Color.RED)
        fillCircle(bmp, 150, 140, 25, Color.BLUE)
        return bmp
    }

    @Test
    fun testPointBoxAndAutoSegmentationAndTransparentPng() {
        val bmp = createSyntheticPageBitmap()

        // Point segmentation on the red rectangle
        val pointResult = ObjectSegmentationEngine.segmentAtPoint(
            sourceBitmap = bmp,
            pointPdfX = 60f,
            pointPdfY = 55f,
            pageWidthPt = 200f,
            pageHeightPt = 200f,
            pageIndex = 0
        )
        assertNotNull("Point segmentation should find the red foreground object", pointResult)
        assertTrue(pointResult!!.boundingBoxPdf.width > 10f && pointResult.boundingBoxPdf.height > 10f)
        assertNotNull(pointResult.alphaMaskFullRes)

        // Box segmentation around blue circle
        val boxResult = ObjectSegmentationEngine.segmentInBox(
            sourceBitmap = bmp,
            boxPdfRect = PdfRect(120f, 110f, 180f, 170f),
            pageWidthPt = 200f,
            pageHeightPt = 200f
        )
        assertNotNull("Box segmentation should isolate the blue circle", boxResult)

        // Auto detect foreground objects
        val detected = ObjectSegmentationEngine.autoDetectForegroundObjects(
            sourceBitmap = bmp,
            pageWidthPt = 200f,
            pageHeightPt = 200f,
            pageIndex = 0,
            startZIndex = 1
        )
        assertTrue("Auto-detect should discover foreground objects", detected.isNotEmpty())

        // Mask brush stroke & transparent PNG encoding
        val refinedMask = ObjectSegmentationEngine.applyMaskBrushStroke(
            existingMask = pointResult.alphaMaskFullRes,
            centerX = 10f,
            centerY = 10f,
            radiusPx = 8f,
            addToMask = false
        )
        val pngBytes = ObjectSegmentationEngine.encodeTransparentPng(pointResult.extractedTransparentBitmap)
        assertTrue("Transparent PNG bytes should be valid PNG header", pngBytes.size > 16)
        assertEquals(0x89.toByte(), pngBytes[0])
        assertEquals('P'.code.toByte(), pngBytes[1])
        assertEquals('N'.code.toByte(), pngBytes[2])
        assertEquals('G'.code.toByte(), pngBytes[3])
        assertNotNull(refinedMask)
    }

    @Test
    fun testObjectClassificationHeuristics() {
        val pageW = 612f
        val pageH = 792f

        // Text element
        val textClass = ObjectClassificationEngine.classify(
            bitmap = null,
            boundsPdf = PdfRect.fromLtwh(50f, 50f, 200f, 20f),
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            hasTextContent = true
        )
        assertEquals(LayerCategory.TEXT, textClass.category)

        // Thin horizontal vector line
        val lineClass = ObjectClassificationEngine.classify(
            bitmap = null,
            boundsPdf = PdfRect.fromLtwh(40f, 100f, 400f, 2f),
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            isVectorShape = true
        )
        assertEquals(LayerCategory.LINE, lineClass.category)

        // Dark sparse wide stroke on transparent background -> signature candidate
        val sigBmp = Bitmap.createBitmap(160, 40, Bitmap.Config.ARGB_8888)
        sigBmp.eraseColor(Color.TRANSPARENT)
        for (x in 15..140) {
            val y = 20 + ((kotlin.math.sin(x / 10.0) * 8).toInt())
            fillRect(sigBmp, x, y, x + 2, y + 6, Color.BLACK)
        }
        val sigClass = ObjectClassificationEngine.classify(
            bitmap = sigBmp,
            boundsPdf = PdfRect.fromLtwh(60f, 600f, 160f, 40f),
            pageWidthPt = pageW,
            pageHeightPt = pageH
        )
        assertEquals(LayerCategory.SIGNATURE, sigClass.category)
    }

    @Test
    fun testLayoutReconstructionAndQaEngine() {
        val page = PdfPageModel(pageIndex = 0, widthPt = 612f, heightPt = 792f)
        val headerObj = ReconstructedObject(
            category = LayerCategory.TEXT,
            pageIndex = 0,
            originalCoords = PdfRect.fromLtwh(36f, 24f, 200f, 24f),
            zIndex = 0,
            confidenceScore = 0.92f,
            originalSourceRef = "ocr:0",
            reconstructedAssetRef = "text:0",
            recoveryInfo = RecoveryInfo(0, PdfRect.fromLtwh(36f, 24f, 200f, 24f)),
            origin = ElementOrigin.RECONSTRUCTED_OCR,
            textContent = "Header Title",
            label = "Header"
        )
        val lowConfObj = ReconstructedObject(
            category = LayerCategory.IMAGES,
            pageIndex = 0,
            originalCoords = PdfRect.fromLtwh(100f, 200f, 80f, 80f),
            zIndex = 1,
            confidenceScore = 0.45f,
            originalSourceRef = "seg:1",
            reconstructedAssetRef = "img:1",
            recoveryInfo = RecoveryInfo(0, PdfRect.fromLtwh(100f, 200f, 80f, 80f)),
            origin = ElementOrigin.AI_SEGMENTED,
            label = "Blurry Object"
        )

        val annotated = LayoutReconstructionEngine.analyzeAndAnnotate(listOf(lowConfObj, headerObj), page)
        assertEquals(2, annotated.size)
        val headerAfter = annotated.find { it.label == "Header" }
        assertEquals("header_0", headerAfter?.suggestedGroupKey)

        val qa = QualityAssuranceEngine.inspect(page, annotated)
        assertEquals(1, qa.lowConfidenceCount)
        assertEquals(1, qa.missingMaskCount)
        assertFalse("Should not auto-accept when missing mask & low confidence exist", qa.passedAutoAccept)
    }

    @Test
    fun testInpaintWithMaskRestoresForegroundRegion() {
        val src = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        fillRect(src, 30, 30, 50, 50, Color.RED)

        val mask = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        mask.eraseColor(Color.TRANSPARENT)
        fillRect(mask, 28, 28, 52, 52, Color.WHITE)

        val result = BackgroundInpaintingEngine.inpaintWithMask(src, mask, dilatePx = 2)
        val centerPixel = result.cleanedBitmap.getPixel(40, 40)
        // After diffusion from surrounding white pixels, center should be bright/white, not red
        assertTrue(
            "Inpainted pixel should shift significantly toward white background (green=${Color.green(centerPixel)})",
            Color.green(centerPixel) > 200 && Color.blue(centerPixel) > 200
        )
    }

    @Test
    fun testAiOrchestratorMagicWorkflows() = runBlocking {
        val bmp = createSyntheticPageBitmap()
        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 200f,
            heightPt = 200f,
            pageBackgroundBitmap = bmp
        )
        val orchestrator = AiProcessingOrchestrator()

        val grabResult = orchestrator.runMagicGrab(
            page = page,
            sourceBitmap = bmp,
            pointPdf = 60f to 55f,
            inpaintBackground = true
        )
        assertFalse(grabResult.cancelled)
        assertTrue("Magic Grab should extract at least 1 object", grabResult.unifiedObjects.isNotEmpty())
        assertNotNull("Magic Grab with inpainting should reconstruct background", grabResult.reconstructedBackground)

        val eraseResult = orchestrator.runMagicEraser(
            page = page,
            sourceBitmap = bmp,
            boxPdf = PdfRect.fromLtwh(25f, 25f, 70f, 60f)
        )
        assertFalse(eraseResult.cancelled)
        assertNotNull("Magic Eraser should produce a cleaned background", eraseResult.reconstructedBackground)
    }

    @Test
    fun testPdfExporterAllModesAndValidationWithCmykAndVectors() {
        val imgBmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(37, 99, 235))
        }
        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 612f,
            heightPt = 792f,
            elements = listOf(
                PdfTextElement(
                    pageIndex = 0,
                    bounds = PdfRect.fromLtwh(50f, 60f, 250f, 30f),
                    text = "CMYK Print Test",
                    fontFamily = "Arial",
                    fontSizePt = 16f,
                    colorSpaceType = PdfColorSpaceType.DEVICE_CMYK,
                    cmykComponents = floatArrayOf(0f, 0.8f, 0.8f, 0.1f)
                ),
                PdfShapeElement(
                    pageIndex = 0,
                    bounds = PdfRect.fromLtwh(50f, 120f, 140f, 40f),
                    shapeType = ShapeType.ARROW,
                    strokeColorArgb = 0xFF000000L,
                    strokeWidthPt = 2f
                ),
                PdfShapeElement(
                    pageIndex = 0,
                    bounds = PdfRect.fromLtwh(220f, 120f, 80f, 80f),
                    shapeType = ShapeType.CIRCLE,
                    fillColorArgb = 0x33FF0000L,
                    strokeColorArgb = 0xFFFF0000L
                ),
                PdfImageElement(
                    pageIndex = 0,
                    bounds = PdfRect.fromLtwh(50f, 220f, 80f, 80f),
                    bitmap = imgBmp
                )
            )
        )
        val doc = PdfDocumentModel(title = "ExportModesTest.pdf", pages = listOf(page))

        val modesToTest = listOf(
            PdfExportMode.ORIGINAL_FIDELITY,
            PdfExportMode.EDITABLE_PDF,
            PdfExportMode.PDF_X4_PRINT,
            PdfExportMode.HIGH_QUALITY_PRINT,
            PdfExportMode.CONTROLLED_COMPRESSION
        )
        for (mode in modesToTest) {
            val outFile = File(context.cacheDir, "test_${mode.name}.pdf")
            val result = PdfExporter.exportWithOptions(
                context = context,
                model = doc,
                outputFile = outFile,
                options = ExportOptions(mode = mode, jpegQuality = 0.80f)
            )
            assertTrue("Export failed for mode $mode: ${result.exceptionOrNull()?.message}", result.isSuccess)
            assertTrue("Exported file empty for mode $mode", outFile.length() > 100L)

            val validation = PdfExporter.validateExport(doc, outFile, mode)
            assertTrue("Page count mismatch for $mode", validation.pageCountMatch)
            assertTrue("Dimensions mismatch for $mode", validation.dimensionsPreserved)
            assertTrue("Rotation mismatch for $mode", validation.rotationPreserved)
            outFile.delete()
        }
    }

    @Test
    fun testPdfToolsEngineSearchReplacePageOpsAndMergeSplit() {
        val page0 = PdfPageModel(
            pageIndex = 0,
            widthPt = 612f,
            heightPt = 792f,
            elements = listOf(
                PdfTextElement(
                    pageIndex = 0,
                    bounds = PdfRect.fromLtwh(40f, 40f, 200f, 24f),
                    text = "Hello LibreDraw Invoice"
                ),
                PdfImageElement(
                    pageIndex = 0,
                    bounds = PdfRect.fromLtwh(40f, 100f, 60f, 60f),
                    bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
                )
            )
        )
        val original = PdfDocumentModel(title = "ToolsTest.pdf", pages = listOf(page0))

        // Search
        val hits = PdfToolsEngine.search(original, "libredraw", caseSensitive = false)
        assertEquals(1, hits.size)

        // Find & Replace
        val (replaced, count) = PdfToolsEngine.findAndReplace(original, "Invoice", "Receipt")
        assertEquals(1, count)
        assertEquals(1, PdfToolsEngine.search(replaced, "Receipt").size)

        // Compare
        val comp = PdfToolsEngine.compareDocuments(original, replaced)
        assertEquals(listOf(0), comp.modifiedPages)
        assertEquals(1, comp.textAddedCount)
        assertEquals(1, comp.textRemovedCount)

        // Rotate, crop, duplicate, delete
        val rotated = PdfToolsEngine.rotatePage(replaced, 0, 90)
        assertEquals(90, rotated.getPage(0)?.rotation)
        val cropped = PdfToolsEngine.cropPage(rotated, 0, 0.1f)
        assertNotNull(cropped.getPage(0)?.cropBoxPt)
        val duplicated = PdfToolsEngine.duplicatePage(cropped, 0)
        assertEquals(2, duplicated.pageCount)
        val deleted = PdfToolsEngine.deletePage(duplicated, 1)
        assertEquals(1, deleted.pageCount)

        // Extract images
        val imgDir = File(context.cacheDir, "test_extract_imgs")
        val extracted = PdfToolsEngine.extractAllImages(original, imgDir)
        assertEquals(1, extracted.size)
        extracted.forEach { it.delete() }
        imgDir.delete()

        // Merge & split real PDFs
        val pdfA = File(context.cacheDir, "merge_a.pdf")
        val pdfB = File(context.cacheDir, "merge_b.pdf")
        val merged = File(context.cacheDir, "merged_out.pdf")
        val split = File(context.cacheDir, "split_out.pdf")
        PdfExporter.export(context, original, pdfA).getOrThrow()
        PdfExporter.export(context, replaced, pdfB).getOrThrow()

        val mergeRes = PdfToolsEngine.mergePdfFiles(listOf(pdfA, pdfB), merged)
        assertTrue("Merge should succeed: ${mergeRes.exceptionOrNull()?.message}", mergeRes.isSuccess)
        assertTrue(merged.length() > 100L)

        val splitRes = PdfToolsEngine.splitPdfFile(merged, listOf(1), split)
        assertTrue("Split should succeed: ${splitRes.exceptionOrNull()?.message}", splitRes.isSuccess)
        assertTrue(split.length() > 100L)

        listOf(pdfA, pdfB, merged, split).forEach { it.delete() }
    }

    @Test
    fun testOnnxManagerAndLocalAiProviderSecurityGuard() = runBlocking {
        val statuses = OnnxModelManager.getAllModelStatuses()
        assertTrue("Should list optional ONNX model slots", statuses.size >= 4)

        val mgr = LocalAiProviderManager(context)
        val routed = mgr.routeTask(com.example.ai.AgentCapability.OBJECT_SEGMENTATION)
        assertEquals("Default route must stay on-device offline", LocalAiProviderType.ON_DEVICE_DEFAULT, routed.type)

        // Public cloud URL must be rejected by LAN-only guard
        val probePublic = mgr.probeProvider(
            LocalAiProviderConfig(
                type = LocalAiProviderType.OLLAMA,
                enabled = true,
                baseUrl = "https://example.com:11434"
            )
        )
        assertFalse("Public non-LAN URL must be blocked", probePublic.reachable)
        assertTrue(
            "Error should explain LAN restriction, got: ${probePublic.statusMessage}",
            probePublic.statusMessage.contains("local", ignoreCase = true)
        )
    }
}
