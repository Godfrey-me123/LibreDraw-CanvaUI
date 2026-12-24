package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiProcessingOrchestrator
import com.example.ai.DocumentStructureEngine
import com.example.ai.ObjectClassificationEngine
import com.example.model.BlendModeType
import com.example.model.DocumentSourceType
import com.example.model.ElementOrigin
import com.example.model.ImageCanvasSizingMode
import com.example.model.ImageExportFormat
import com.example.model.LayerCategory
import com.example.model.PageBackgroundConfig
import com.example.model.PdfDocumentModel
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfExportMode
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.VectorAnchorPoint
import com.example.pdf.ExportOptions
import com.example.pdf.PdfExporter
import com.example.pdf.UniversalExporter
import com.example.pdf.UniversalImageImporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalImageAndDocumentTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun drawFilledRect(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        val l = left.coerceIn(0, bmp.width - 1)
        val r = right.coerceIn(0, bmp.width - 1)
        val t = top.coerceIn(0, bmp.height - 1)
        val b = bottom.coerceIn(0, bmp.height - 1)
        for (y in t..b) {
            for (x in l..r) {
                bmp.setPixel(x, y, color)
            }
        }
    }

    private fun drawHollowRect(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int, strokePx: Int, color: Int) {
        drawFilledRect(bmp, left, top, right, top + strokePx - 1, color)
        drawFilledRect(bmp, left, bottom - strokePx + 1, right, bottom, color)
        drawFilledRect(bmp, left, top, left + strokePx - 1, bottom, color)
        drawFilledRect(bmp, right - strokePx + 1, top, right, bottom, color)
    }

    private fun writeTempPng(bmp: Bitmap, name: String): File {
        val file = File(context().cacheDir, name)
        FileOutputStream(file).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            fos.flush()
        }
        return file
    }

    @Test
    fun testSafeSampleSizeAndTilingEstimation() {
        assertEquals(1, UniversalImageImporter.computeSafeSampleSize(800, 600, 2048))
        assertEquals(2, UniversalImageImporter.computeSafeSampleSize(4000, 3000, 2048))
        assertEquals(4, UniversalImageImporter.computeSafeSampleSize(8000, 2000, 2048))
        assertTrue(UniversalImageImporter.estimateTileCount(4096, 2048, 512) == 32)
    }

    @Test
    fun testResolveCanvasDimensionsNeverStretches() {
        // Portrait photo 1000x2000 -> aspect 0.5
        val portrait = UniversalImageImporter.resolveCanvasDimensions(1000, 2000, ImageCanvasSizingMode.ORIGINAL_DIMENSIONS)
        assertEquals(0.5f, portrait.widthPt / portrait.heightPt, 0.01f)
        assertEquals(0.5f, portrait.imageTargetRect.width / portrait.imageTargetRect.height, 0.01f)

        // Panoramic image 4000x800 -> aspect 5.0
        val pano = UniversalImageImporter.resolveCanvasDimensions(4000, 800, ImageCanvasSizingMode.STANDARD_LETTER)
        assertEquals(612f, pano.widthPt, 0.1f)
        assertEquals(792f, pano.heightPt, 0.1f)
        assertEquals(5.0f, pano.imageTargetRect.width / pano.imageTargetRect.height, 0.05f)

        // Square on A4
        val square = UniversalImageImporter.resolveCanvasDimensions(1200, 1200, ImageCanvasSizingMode.STANDARD_A4)
        assertEquals(1.0f, square.imageTargetRect.width / square.imageTargetRect.height, 0.01f)

        // Custom size keeps image aspect inside custom box
        val custom = UniversalImageImporter.resolveCanvasDimensions(1600, 900, ImageCanvasSizingMode.CUSTOM_SIZE, 500f, 500f)
        assertEquals(16f / 9f, custom.imageTargetRect.width / custom.imageTargetRect.height, 0.02f)
    }

    @Test
    fun testImportTransparentPngPreservesUnifiedModel() {
        val bmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        drawFilledRect(bmp, 30, 20, 90, 60, Color.rgb(16, 185, 129))
        val file = writeTempPng(bmp, "alpha_badge.png")

        val meta = UniversalImageImporter.inspectFile(file, "alpha_badge.png", "image/png")
        assertTrue(meta.hasAlphaChannel)
        assertEquals(120, meta.orientedWidthPx)
        assertEquals(80, meta.orientedHeightPx)

        val doc = UniversalImageImporter.buildDocumentFromMetadata(meta, ImageCanvasSizingMode.ORIGINAL_DIMENSIONS)
        assertEquals(DocumentSourceType.IMAGE, doc.sourceType)
        assertTrue(doc.isImageDocument)
        assertTrue(doc.hasAlphaChannel)
        assertTrue(doc.pages.first().backgroundConfig.isTransparent)
        assertEquals(1.5f, doc.pages.first().widthPt / doc.pages.first().heightPt, 0.02f)
    }

    @Test
    fun testMultiImageCompositionCreatesMultiPageUnifiedDocument() {
        val b1 = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val b2 = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val f1 = writeTempPng(b1, "comp_1.png")
        val f2 = writeTempPng(b2, "comp_2.png")

        val res = UniversalImageImporter.importMultipleImagesAsDocument(
            context = context(),
            uris = listOf(Uri.fromFile(f1), Uri.fromFile(f2)),
            title = "Two Photos"
        )
        assertTrue(res.isSuccess)
        val doc = res.getOrThrow()
        assertEquals(2, doc.pageCount)
        assertEquals(DocumentSourceType.IMAGE_COMPOSITION, doc.sourceType)
        assertTrue(doc.pages[0].heightPt > doc.pages[0].widthPt)
        assertTrue(doc.pages[1].widthPt > doc.pages[1].heightPt)
    }

    @Test
    fun testDocumentStructureTableDetection() {
        val bmp = Bitmap.createBitmap(300, 240, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        val black = Color.BLACK
        // 3 horizontal lines & 4 vertical lines => 2 rows × 3 cols = 6 cells
        for (y in listOf(40, 110, 180)) {
            drawFilledRect(bmp, 30, y, 270, y + 2, black)
        }
        for (x in listOf(30, 110, 190, 270)) {
            drawFilledRect(bmp, x, 40, x + 2, 182, black)
        }

        val grids = DocumentStructureEngine.detectTableGrids(bmp, 600f, 480f)
        assertEquals(1, grids.size)
        assertEquals(6, grids.first().cellBoundsPdf.size)

        val objects = DocumentStructureEngine.detectTableObjects(bmp, 0, 600f, 480f, 1)
        assertTrue(objects.any { it.category == LayerCategory.TABLE })
        assertEquals(6, objects.count { it.category == LayerCategory.TABLE_CELL })
    }

    @Test
    fun testDocumentStructureFormFieldsAndCheckboxes() {
        val bmp = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        // Hollow square checkbox (18x18)
        drawHollowRect(bmp, 25, 30, 42, 47, 2, Color.BLACK)
        // Horizontal underscore form field
        drawFilledRect(bmp, 60, 120, 220, 122, Color.BLACK)

        val fields = DocumentStructureEngine.detectFormFields(bmp, 0, 300f, 200f, 1)
        assertTrue(fields.any { it.category == LayerCategory.CHECKBOX })
        assertTrue(fields.any { it.category == LayerCategory.FORM_FIELD })
    }

    @Test
    fun testBackgroundRegionAnalysisAndPureKotlinBlur() {
        val bmp = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        // Top sky blue band, middle white wall, bottom grass green band
        drawFilledRect(bmp, 0, 0, 119, 35, Color.rgb(100, 180, 245))
        drawFilledRect(bmp, 0, 36, 119, 85, Color.WHITE)
        drawFilledRect(bmp, 0, 86, 119, 119, Color.rgb(70, 165, 90))
        // Crisp dark square in the center to verify blur softens edges
        drawFilledRect(bmp, 45, 45, 75, 75, Color.BLACK)

        val summary = DocumentStructureEngine.analyzeBackgroundRegions(bmp)
        assertTrue(summary.topBandKind.contains("Sky"))
        assertTrue(summary.bottomBandKind.contains("Grass"))

        val blurred = DocumentStructureEngine.blurBitmap(bmp, 6f)
        assertEquals(bmp.width, blurred.width)
        assertEquals(bmp.height, blurred.height)
        val edgePixel = blurred.getPixel(44, 60)
        // Originally pure white (255), blur must bleed dark ink into neighbor
        assertTrue(Color.red(edgePixel) < 235)
    }

    @Test
    fun testClassificationWatermarkCheckboxAndPersonHeuristic() {
        val watermark = ObjectClassificationEngine.classify(
            bitmap = null,
            boundsPdf = PdfRect.fromLtwh(100f, 250f, 300f, 60f),
            pageWidthPt = 612f,
            pageHeightPt = 792f,
            hasTextContent = true,
            textSample = "CONFIDENTIAL",
            textOpacity = 0.35f,
            textRotationDeg = 45f,
            textFontSizePt = 36f
        )
        assertEquals(LayerCategory.WATERMARK, watermark.category)

        val checkbox = ObjectClassificationEngine.classify(
            bitmap = null,
            boundsPdf = PdfRect.fromLtwh(40f, 100f, 14f, 14f),
            pageWidthPt = 612f,
            pageHeightPt = 792f,
            isVectorShape = true
        )
        assertEquals(LayerCategory.CHECKBOX, checkbox.category)

        // Synthetic upright person-like silhouette (narrower warm-toned head above wider shoulders)
        val personBmp = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        personBmp.eraseColor(Color.TRANSPARENT)
        drawFilledRect(personBmp, 36, 10, 64, 52, Color.rgb(212, 165, 130)) // head
        drawFilledRect(personBmp, 16, 62, 84, 185, Color.rgb(55, 75, 120))  // torso/legs
        val person = ObjectClassificationEngine.classify(
            bitmap = personBmp,
            boundsPdf = PdfRect.fromLtwh(100f, 100f, 140f, 280f),
            pageWidthPt = 612f,
            pageHeightPt = 792f
        )
        assertEquals(LayerCategory.PERSON, person.category)
        assertTrue(person.needsManualReview)
        assertTrue(person.confidence < 0.72f)
    }

    @Test
    fun testUniversalExporterAllFormatsAndCustomResolution() {
        val bg = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            drawFilledRect(this, 20, 20, 220, 100, Color.rgb(37, 99, 235))
        }
        val textEl = PdfTextElement(
            pageIndex = 0,
            bounds = PdfRect.fromLtwh(30f, 30f, 200f, 36f),
            text = "Unified Studio",
            fontFamily = "Arial",
            fontSizePt = 18f,
            colorArgb = 0xFFFFFFFFL,
            isFlippedH = false,
            blendMode = BlendModeType.NORMAL
        )
        val strokeEl = PdfShapeElement(
            pageIndex = 0,
            bounds = PdfRect.fromLtwh(40f, 70f, 120f, 30f),
            shapeType = ShapeType.LINE,
            strokeColorArgb = 0xFFF59E0BL,
            strokeWidthPt = 3f,
            isVectorPath = true,
            anchorPoints = listOf(VectorAnchorPoint(40f, 80f), VectorAnchorPoint(90f, 95f), VectorAnchorPoint(160f, 75f)),
            origin = ElementOrigin.VIRTUAL_OVERLAY,
            categoryOverride = LayerCategory.SIGNATURE
        )
        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 480f,
            heightPt = 240f,
            backgroundConfig = PageBackgroundConfig(colorArgb = null, imageBitmap = bg, isTransparent = true),
            elements = listOf(textEl, strokeEl)
        )
        val doc = PdfDocumentModel(
            title = "ExportTest",
            pages = listOf(page),
            sourceType = DocumentSourceType.IMAGE,
            hasAlphaChannel = true
        )

        val outDir = File(context().cacheDir, "uni_export_test").apply { mkdirs() }
        for (fmt in listOf(ImageExportFormat.PNG, ImageExportFormat.TRANSPARENT_PNG, ImageExportFormat.JPEG, ImageExportFormat.WEBP, ImageExportFormat.PDF)) {
            val outFile = File(outDir, "out_${fmt.name}.${fmt.extension}")
            val res = UniversalExporter.export(context(), doc, outFile, fmt, pageIndex = 0, quality = 90, targetMaxEdgePx = 640)
            assertTrue("Export failed for ${fmt.name}: ${res.exceptionOrNull()?.message}", res.isSuccess)
            assertTrue("Output empty for ${fmt.name}", outFile.exists() && outFile.length() > 100L)
        }

        // Verify aspect ratio preserved on custom resolution bitmap
        val scaled = UniversalExporter.scalePreservingAspect(bg, 120)
        assertEquals(120, scaled.width)
        assertEquals(60, scaled.height)
        assertTrue(abs(scaled.width.toFloat() / scaled.height - 2f) < 0.02f)

        // Single layer PNG export
        val layerFile = File(outDir, "layer_sig.png")
        val layerRes = UniversalExporter.exportSelectedLayerAsPng(strokeEl, layerFile)
        assertTrue(layerRes.isSuccess)
        assertTrue(layerFile.exists() && layerFile.length() > 50L)
    }

    @Test
    fun testOrchestratorSmartDocumentReconstruct() = runBlocking {
        val bmp = Bitmap.createBitmap(300, 240, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        // Table grid
        for (y in listOf(40, 100, 160)) {
            drawFilledRect(bmp, 30, y, 270, y + 2, Color.BLACK)
        }
        for (x in listOf(30, 150, 270)) {
            drawFilledRect(bmp, x, 40, x + 2, 162, Color.BLACK)
        }
        // Checkbox below table
        drawHollowRect(bmp, 30, 185, 46, 201, 2, Color.BLACK)

        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 600f,
            heightPt = 480f,
            isScannedPage = true,
            pageBackgroundBitmap = bmp,
            backgroundConfig = PageBackgroundConfig(imageBitmap = bmp, hasOriginalRasterBackground = true)
        )
        val orchestrator = AiProcessingOrchestrator()
        val result = orchestrator.runSmartDocumentReconstruct(page, bmp)
        assertFalse(result.cancelled)
        assertNotNull(result.qaReport)
        assertTrue(result.unifiedObjects.any { it.category == LayerCategory.TABLE })
        assertTrue(result.unifiedObjects.any { it.category == LayerCategory.TABLE_CELL })
        assertTrue(result.unifiedObjects.any { it.category == LayerCategory.CHECKBOX })
    }

    @Test
    fun testUnifiedElementFlipAndBlendModeMetadataPreserved() {
        val img = PdfImageElement(
            pageIndex = 0,
            bounds = PdfRect.fromLtwh(10f, 10f, 80f, 80f),
            originalResourceName = "Logo",
            isFlippedH = true,
            isFlippedV = false,
            blendMode = BlendModeType.MULTIPLY
        )
        val updated = img.copyWith(isFlippedV = true, blendMode = BlendModeType.OVERLAY)
        assertTrue(updated.isFlippedH)
        assertTrue(updated.isFlippedV)
        assertEquals(BlendModeType.OVERLAY, updated.blendMode)
    }

    @Test
    fun testUnifiedDocumentSourceStreamReuseAndPdfExportParity() {
        val rawImageFile = File(context().cacheDir, "raw_source_test.png")
        val bmp = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(240, 245, 255))
        drawFilledRect(bmp, 20, 20, 140, 100, Color.rgb(37, 99, 235))
        rawImageFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val pdfModel = PdfDocumentModel(title = "Doc.pdf", sourceFile = rawImageFile, sourceType = DocumentSourceType.PDF)
        val imgModel = PdfDocumentModel(title = "Photo.png", sourceFile = rawImageFile, sourceType = DocumentSourceType.IMAGE)
        val compModel = PdfDocumentModel(title = "Collage", sourceFile = rawImageFile, sourceType = DocumentSourceType.IMAGE_COMPOSITION)
        val blankModel = PdfDocumentModel(title = "Blank", sourceFile = rawImageFile, sourceType = DocumentSourceType.BLANK_CANVAS)

        assertTrue(pdfModel.supportsNativePdfStreamReuse)
        assertFalse(imgModel.supportsNativePdfStreamReuse)
        assertFalse(compModel.supportsNativePdfStreamReuse)
        assertFalse(blankModel.supportsNativePdfStreamReuse)

        // Export an IMAGE source containing flipped image, blurred background, and custom anchor-point vector path
        val overlayShape = PdfShapeElement(
            pageIndex = 0,
            bounds = PdfRect.fromLtwh(20f, 20f, 100f, 60f),
            shapeType = ShapeType.RECTANGLE,
            fillColorArgb = 0x80F59E0BL,
            strokeColorArgb = 0xFF0F172AL,
            strokeWidthPt = 2f,
            isVectorPath = true,
            isClosedPath = true,
            isFlippedH = true,
            anchorPoints = listOf(
                VectorAnchorPoint(20f, 20f),
                VectorAnchorPoint(120f, 30f),
                VectorAnchorPoint(110f, 80f)
            )
        )
        val overlayImg = PdfImageElement(
            pageIndex = 0,
            bounds = PdfRect.fromLtwh(140f, 30f, 80f, 60f),
            originalResourceName = "Cutout",
            bitmap = bmp,
            isFlippedH = true,
            isFlippedV = true
        )
        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 320f,
            heightPt = 240f,
            backgroundConfig = PageBackgroundConfig(imageBitmap = bmp, backgroundBlurRadiusPx = 4f),
            elements = listOf(overlayShape, overlayImg)
        )
        val richImageDoc = imgModel.copy(pages = listOf(page))

        val outOriginal = File(context().cacheDir, "unified_orig.pdf")
        val origRes = PdfExporter.exportWithOptions(
            context(),
            richImageDoc,
            outOriginal,
            ExportOptions(mode = PdfExportMode.ORIGINAL_FIDELITY, preserveOriginalStreams = true)
        )
        assertTrue("Original-mode export of IMAGE source failed: ${origRes.exceptionOrNull()?.message}", origRes.isSuccess)
        assertTrue(outOriginal.exists() && outOriginal.length() > 200L)

        val outFlat = File(context().cacheDir, "unified_flat.pdf")
        val flatRes = PdfExporter.exportWithOptions(
            context(),
            richImageDoc,
            outFlat,
            ExportOptions(mode = PdfExportMode.FLATTENED_FINAL, flattenDpi = 120f)
        )
        assertTrue("Flattened export of IMAGE source failed: ${flatRes.exceptionOrNull()?.message}", flatRes.isSuccess)
        assertTrue(outFlat.exists() && outFlat.length() > 200L)
    }
}
