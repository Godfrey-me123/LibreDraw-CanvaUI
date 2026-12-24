package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.model.ImageFitMode
import com.example.model.PdfImageElement
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.pdf.PdfExporter
import com.example.pdf.PdfParser
import com.example.pdf.SamplePdfProvider
import com.example.pdf.TextConsolidationEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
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
class LibreOfficeDrawPdfTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
    }

    @Test
    fun testPdfImportAndObjectReconstruction() {
        // 1. Generate & parse real invoice PDF
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val document = PdfParser.parse(context, sampleFile)

        assertNotNull("Document must not be null", document)
        assertTrue("Document must have at least 1 page", document.pageCount >= 1)

        val page = document.getPage(0)
        assertNotNull("Page 0 must exist", page)
        assertEquals("Letter width should be 612pt", 612f, page!!.widthPt, 1f)
        assertEquals("Letter height should be 792pt", 792f, page.heightPt, 1f)

        // Verify text elements extracted
        val textElements = page.elements.filterIsInstance<PdfTextElement>()
        assertTrue("Must extract text elements", textElements.isNotEmpty())

        val invoiceTitle = textElements.find { it.text.contains("INVOICE") }
        assertNotNull("Must find INVOICE title element", invoiceTitle)
        assertTrue("Title should be bold", invoiceTitle!!.isBold)
        assertTrue("Title font size should be >= 18pt", invoiceTitle.fontSizePt >= 18f)

        // Verify images extracted independently
        val imageElements = page.elements.filterIsInstance<PdfImageElement>()
        assertTrue("Must extract logo image element", imageElements.isNotEmpty())
        val logo = imageElements.first()
        assertTrue("Logo width must be > 50pt", logo.bounds.width > 50f)
        assertTrue("Logo height must be > 20pt", logo.bounds.height > 20f)

        // Verify vector shapes extracted
        val shapeElements = page.elements.filterIsInstance<PdfShapeElement>()
        assertTrue("Must extract vector shapes or table borders", shapeElements.isNotEmpty())
    }

    @Test
    fun testTextReplacementPreservesPositionAndNeighbours() {
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val document = PdfParser.parse(context, sampleFile)
        val page = document.getPage(0)!!

        val textElements = page.elements.filterIsInstance<PdfTextElement>()
        val targetElem = textElements.first { it.text.contains("INVOICE") }
        val neighbourElem = textElements.first { it.id != targetElem.id }

        val originalTargetBounds = targetElem.bounds
        val originalNeighbourBounds = neighbourElem.bounds

        // Replace text
        val replacedText = "EXPENSE REPORT #EXP-9999"
        val updatedTarget = targetElem.copy(text = replacedText, isModified = true)
        val updatedPage = page.withUpdatedElement(updatedTarget)

        // Verify target position is strictly retained
        val foundUpdated = updatedPage.findElementById(targetElem.id) as PdfTextElement
        assertEquals("Target left must be retained", originalTargetBounds.left, foundUpdated.bounds.left, 0.001f)
        assertEquals("Target top must be retained", originalTargetBounds.top, foundUpdated.bounds.top, 0.001f)
        assertEquals("Target width must be retained", originalTargetBounds.width, foundUpdated.bounds.width, 0.001f)
        assertEquals("Target height must be retained", originalTargetBounds.height, foundUpdated.bounds.height, 0.001f)
        assertEquals("Text must be replaced", replacedText, foundUpdated.text)

        // Verify neighbour position is completely untouched
        val foundNeighbour = updatedPage.findElementById(neighbourElem.id) as PdfTextElement
        assertEquals("Neighbour left must not move", originalNeighbourBounds.left, foundNeighbour.bounds.left, 0.001f)
        assertEquals("Neighbour top must not move", originalNeighbourBounds.top, foundNeighbour.bounds.top, 0.001f)
    }

    @Test
    fun testImageReplacementPreservesBoundsAndGeometry() {
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val document = PdfParser.parse(context, sampleFile)
        val page = document.getPage(0)!!

        val originalImage = page.elements.filterIsInstance<PdfImageElement>().first()
        val originalBounds = originalImage.bounds
        val originalZIndex = originalImage.zIndex

        // Create a new replacement bitmap (green 200x200)
        val newBitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        newBitmap.eraseColor(Color.GREEN)

        // Replace the image
        val replacedImage = originalImage.copy(
            bitmap = newBitmap,
            fitMode = ImageFitMode.FILL_CROP,
            isReplaced = true,
            isModified = true
        )
        val updatedPage = page.withUpdatedElement(replacedImage)

        val retrieved = updatedPage.findElementById(originalImage.id) as PdfImageElement
        assertTrue("Must be marked replaced", retrieved.isReplaced)
        assertEquals("Left coordinate must be retained", originalBounds.left, retrieved.bounds.left, 0.001f)
        assertEquals("Top coordinate must be retained", originalBounds.top, retrieved.bounds.top, 0.001f)
        assertEquals("Width must be retained", originalBounds.width, retrieved.bounds.width, 0.001f)
        assertEquals("Height must be retained", originalBounds.height, retrieved.bounds.height, 0.001f)
        assertEquals("ZIndex must be retained", originalZIndex, retrieved.zIndex)
        assertNotNull("Bitmap must be present", retrieved.bitmap)
    }

    @Test
    fun testTextConsolidationWorkflow() {
        // Create 2 adjacent text elements on same line
        val elem1 = PdfTextElement(
            pageIndex = 0,
            bounds = PdfRect(50f, 100f, 150f, 120f),
            text = "LibreOffice Draw",
            fontSizePt = 12f,
            fontFamily = "Helvetica"
        )
        val elem2 = PdfTextElement(
            pageIndex = 0,
            bounds = PdfRect(155f, 100f, 260f, 120f),
            text = "PDF Object Editor",
            fontSizePt = 12f,
            fontFamily = "Helvetica"
        )

        val related = TextConsolidationEngine.findRelatedFragments(elem1, listOf(elem1, elem2))
        assertEquals("Must find both adjacent fragments", 2, related.size)

        val consolidated = TextConsolidationEngine.consolidate(related)
        assertTrue("Consolidated text must contain text from both fragments", consolidated.text.contains("LibreOffice Draw"))
        assertTrue("Consolidated text must contain text from both fragments", consolidated.text.contains("PDF Object Editor"))
        assertTrue("Union left should match elem1 left", consolidated.bounds.left <= 50f)
        assertTrue("Union right should match elem2 right", consolidated.bounds.right >= 260f)
        assertTrue("Must be marked as consolidated", consolidated.isConsolidated)
    }

    @Test
    fun testExportGenuinePdfRoundTrip() {
        // 1. Load sample document
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.NEWSLETTER_BROCHURE)
        val originalDoc = PdfParser.parse(context, sampleFile)
        val page0 = originalDoc.getPage(0)!!

        // 2. Select and replace a text object
        val headline = page0.elements.filterIsInstance<PdfTextElement>().first { it.text.contains("Future") }
        val editedHeadline = headline.copy(
            text = "Revolutionary Native PDF Editor",
            fontSizePt = 20f,
            isBold = true,
            isModified = true
        )
        val modifiedDoc = originalDoc.withUpdatedPage(page0.withUpdatedElement(editedHeadline))

        // 3. Export to a genuine PDF
        val exportedFile = File(context.cacheDir, "test_exported_roundtrip.pdf")
        if (exportedFile.exists()) exportedFile.delete()

        val exportResult = PdfExporter.export(context, modifiedDoc, exportedFile)
        assertTrue("Export must succeed", exportResult.isSuccess)
        assertTrue("Exported file must exist and have content", exportedFile.exists() && exportedFile.length() > 0)

        // 4. Reopen the exported PDF with PdfParser and verify true selectable text
        val reloadedDoc = PdfParser.parse(context, exportedFile)
        assertNotNull("Reloaded doc must not be null", reloadedDoc)
        assertEquals("Page count must be preserved", originalDoc.pageCount, reloadedDoc.pageCount)

        val reloadedPage = reloadedDoc.getPage(0)!!
        val reloadedTexts = reloadedPage.elements.filterIsInstance<PdfTextElement>()
        assertTrue("Reloaded page must contain real selectable text objects", reloadedTexts.isNotEmpty())

        val foundEdited = reloadedTexts.any { it.text.contains("Revolutionary") || it.text.contains("Native PDF") }
        assertTrue("Edited replacement text must be present as genuine selectable PDF text in reloaded document", foundEdited)

        // Verify untouched text like "TECH & DESIGN" is preserved
        val foundUntouched = reloadedTexts.any { it.text.contains("TECH") || it.text.contains("DESIGN") }
        assertTrue("Untouched headers must remain intact in reloaded document", foundUntouched)
    }

    @Test
    fun testScannedDocumentDetection() {
        val scannedFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.SCANNED_AGREEMENT)
        val doc = PdfParser.parse(context, scannedFile)
        val page = doc.getPage(0)!!

        assertTrue("Must detect page as scanned document page", page.isScannedPage)
        val imageElements = page.elements.filterIsInstance<PdfImageElement>()
        assertTrue("Must extract scanned page background image", imageElements.isNotEmpty())
    }

    @Test
    fun testArialLiberationSerifTimesNewRomanFontsExport() {
        val emptyPage = com.example.model.PdfPageModel(
            pageIndex = 0,
            widthPt = 612f,
            heightPt = 792f
        )
        val doc = com.example.model.PdfDocumentModel(
            title = "Fonts Test",
            pages = listOf(emptyPage)
        )

        val elemArial = PdfTextElement(
            pageIndex = 0,
            bounds = PdfRect(50f, 100f, 400f, 125f),
            text = "Arial Typography Heading",
            fontFamily = "Arial",
            fontSizePt = 16f,
            isBold = true
        )
        val elemLiberation = PdfTextElement(
            pageIndex = 0,
            bounds = PdfRect(50f, 140f, 400f, 165f),
            text = "Liberation Serif Document Clause",
            fontFamily = "Liberation Serif",
            fontSizePt = 14f,
            isItalic = true
        )
        val elemTimes = PdfTextElement(
            pageIndex = 0,
            bounds = PdfRect(50f, 180f, 400f, 205f),
            text = "Times New Roman Formal Paragraph",
            fontFamily = "Times New Roman",
            fontSizePt = 14f
        )

        val updatedPage = emptyPage.withAddedElement(elemArial)
            .withAddedElement(elemLiberation)
            .withAddedElement(elemTimes)

        val modifiedDoc = doc.withUpdatedPage(updatedPage)
        val exportFile = File(context.cacheDir, "test_fonts_export.pdf")
        if (exportFile.exists()) exportFile.delete()

        val result = PdfExporter.export(context, modifiedDoc, exportFile)
        assertTrue("Export with custom fonts must succeed", result.isSuccess)

        val reloadedDoc = PdfParser.parse(context, exportFile)
        val reloadedTexts = reloadedDoc.getPage(0)!!.elements.filterIsInstance<PdfTextElement>()
        assertTrue(reloadedTexts.any { it.text.contains("Arial") })
        assertTrue(reloadedTexts.any { it.text.contains("Liberation") })
        assertTrue(reloadedTexts.any { it.text.contains("Times New Roman") })
    }

    @Test
    fun testRecentFilesManagerPersistence() {
        val manager = com.example.pdf.RecentFilesManager(context)
        manager.clearRecents()

        val mockUri1 = android.net.Uri.parse("content://media/external/file/101")
        val mockUri2 = android.net.Uri.parse("content://media/external/file/102")

        manager.addRecentFile(mockUri1, "Contract_2026.pdf", 3)
        manager.addRecentFile(mockUri2, "Financial_Report.pdf", 12)

        val recents = manager.getRecentFiles()
        assertEquals(2, recents.size)
        assertEquals("Financial_Report.pdf", recents[0].displayName)
        assertEquals(12, recents[0].pageCount)
        assertEquals("Contract_2026.pdf", recents[1].displayName)
        assertEquals(3, recents[1].pageCount)
    }

    @Test
    fun testMultiPageImportAndExportPreservation() {
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val doc = PdfParser.parse(context, sampleFile)

        assertTrue("Invoice sample should have 2 pages (Page 1 first, scroll to Page 2)", doc.pageCount >= 2)
        val page1 = doc.getPage(0)!!
        val page2 = doc.getPage(1)!!

        assertTrue(page1.elements.filterIsInstance<PdfTextElement>().any { it.text.contains("INVOICE") })
        assertTrue(page2.elements.filterIsInstance<PdfTextElement>().any { it.text.contains("PAYMENT TERMS") })

        val exportFile = File(context.cacheDir, "test_multipage_export.pdf")
        if (exportFile.exists()) exportFile.delete()
        val exportResult = PdfExporter.export(context, doc, exportFile)
        assertTrue("Multi-page export must succeed", exportResult.isSuccess)

        val reloaded = PdfParser.parse(context, exportFile)
        assertEquals("Exported PDF must retain all pages", doc.pageCount, reloaded.pageCount)
        assertTrue(reloaded.getPage(1)!!.elements.filterIsInstance<PdfTextElement>().any { it.text.contains("PAYMENT TERMS") })
    }

    @Test
    fun testFitPageAndFitWidthPreserveAspectRatioWithoutCropping() {
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val doc = PdfParser.parse(context, sampleFile)
        val layout = com.example.pdf.ViewportTransform.buildLayout(doc)
        val page0 = doc.getPage(0)!!

        // Portrait phone viewport (1080x1920)
        val fitPagePortrait = com.example.pdf.ViewportTransform.computeFitPageScale(
            pageWidthPt = page0.widthPt,
            pageHeightPt = page0.heightPt,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1920f,
            marginPx = 48f
        )
        assertTrue("Fitted page width must fit inside viewport", page0.widthPt * fitPagePortrait <= 1080f - 47f)
        assertTrue("Fitted page height must fit inside viewport", page0.heightPt * fitPagePortrait <= 1920f - 47f)

        // Landscape / shorter viewport (1280x720) - Fit Page must constrain by height so page isn't cropped
        val fitPageLandscape = com.example.pdf.ViewportTransform.computeFitPageScale(
            pageWidthPt = page0.widthPt,
            pageHeightPt = page0.heightPt,
            viewportWidthPx = 1280f,
            viewportHeightPx = 720f,
            marginPx = 48f
        )
        assertTrue("Full page height must fit within shorter viewport", page0.heightPt * fitPageLandscape <= 720f - 47f)
        assertTrue("Full page width must fit within landscape viewport", page0.widthPt * fitPageLandscape <= 1280f - 47f)

        val panLandscape = com.example.pdf.ViewportTransform.computePanForPage(
            layout = layout,
            pageIndex = 0,
            scale = fitPageLandscape,
            viewportWidthPx = 1280f,
            viewportHeightPx = 720f,
            paddingPx = 24f
        )
        val pageScreenWidth = page0.widthPt * fitPageLandscape
        val expectedCenteredX = (1280f - pageScreenWidth) / 2f
        assertEquals("Page must be centered horizontally", expectedCenteredX, panLandscape.x, 1f)
    }

    @Test
    fun testPinchZoomAroundMidpointKeepsDocumentAnchorInvariant() {
        val initialScale = 1.2f
        val initialPan = androidx.compose.ui.geometry.Offset(80f, 120f)
        val midpoint = androidx.compose.ui.geometry.Offset(410f, 650f)

        // Document coordinate under finger midpoint before zoom
        val docXBefore = (midpoint.x - initialPan.x) / initialScale
        val docYBefore = (midpoint.y - initialPan.y) / initialScale

        // Pinch out (zoom in 2.2x)
        val (zoomedInScale, zoomedInPan) = com.example.pdf.ViewportTransform.zoomAroundPoint(
            currentScale = initialScale,
            currentPan = initialPan,
            zoomFactor = 2.2f,
            centroid = midpoint
        )
        val docXAfterIn = (midpoint.x - zoomedInPan.x) / zoomedInScale
        val docYAfterIn = (midpoint.y - zoomedInPan.y) / zoomedInScale
        assertEquals("X beneath midpoint must stay fixed on pinch-out", docXBefore, docXAfterIn, 0.01f)
        assertEquals("Y beneath midpoint must stay fixed on pinch-out", docYBefore, docYAfterIn, 0.01f)

        // Pinch in (zoom out 0.5x)
        val (zoomedOutScale, zoomedOutPan) = com.example.pdf.ViewportTransform.zoomAroundPoint(
            currentScale = zoomedInScale,
            currentPan = zoomedInPan,
            zoomFactor = 0.5f,
            centroid = midpoint
        )
        val docXAfterOut = (midpoint.x - zoomedOutPan.x) / zoomedOutScale
        val docYAfterOut = (midpoint.y - zoomedOutPan.y) / zoomedOutScale
        assertEquals("X beneath midpoint must stay fixed on pinch-in", docXBefore, docXAfterOut, 0.01f)
        assertEquals("Y beneath midpoint must stay fixed on pinch-in", docYBefore, docYAfterOut, 0.01f)
    }

    @Test
    fun testFreePanClampingAndMultiPageVisibility() {
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val doc = PdfParser.parse(context, sampleFile)
        val layout = com.example.pdf.ViewportTransform.buildLayout(doc)
        val highZoom = 3.0f
        val vpW = 1080f
        val vpH = 1920f
        val pad = 32f

        // Extreme downward/rightward pan (positive overflow) clamps back so doc top-left remains visible
        val clampedTopLeft = com.example.pdf.ViewportTransform.clampPan(
            pan = androidx.compose.ui.geometry.Offset(5000f, 5000f),
            scale = highZoom,
            layout = layout,
            viewportWidthPx = vpW,
            viewportHeightPx = vpH,
            paddingPx = pad
        )
        assertEquals(pad, clampedTopLeft.x, 0.1f)
        assertEquals(pad, clampedTopLeft.y, 0.1f)
        assertEquals(0, com.example.pdf.ViewportTransform.findVisiblePageIndex(layout, clampedTopLeft, highZoom, vpH))

        // Extreme leftward/upward pan clamps to bottom-right edge of Page 2 without losing document
        val clampedBottomRight = com.example.pdf.ViewportTransform.clampPan(
            pan = androidx.compose.ui.geometry.Offset(-50000f, -50000f),
            scale = highZoom,
            layout = layout,
            viewportWidthPx = vpW,
            viewportHeightPx = vpH,
            paddingPx = pad
        )
        assertTrue("Right edge must stay visible inside viewport", clampedBottomRight.x + layout.maxPageWidthPt * highZoom >= vpW - pad - 1f)
        assertTrue("Bottom edge must stay visible inside viewport", clampedBottomRight.y + layout.totalHeightPt * highZoom >= vpH - pad - 1f)
        assertEquals(1, com.example.pdf.ViewportTransform.findVisiblePageIndex(layout, clampedBottomRight, highZoom, vpH))
    }

    @Test
    fun testHandleHitTestingRemainsAlignedAtAllZoomLevels() {
        val bounds = PdfRect(100f, 200f, 300f, 280f)
        val pageTopLeft = androidx.compose.ui.geometry.Offset(40f, 60f)
        val rotHandleOffsetPx = 48f

        for (zoom in listOf(0.5f, 1.0f, 3.5f)) {
            val screenRect = com.example.pdf.PdfCoordinateTransformer.pdfRectToScreenRect(bounds, pageTopLeft, zoom)

            // Test bottom-right resize handle alignment
            val brHit = com.example.pdf.PdfCoordinateTransformer.hitTestHandle(
                touchScreenPoint = androidx.compose.ui.geometry.Offset(screenRect.right, screenRect.bottom),
                bounds = bounds,
                rotationDeg = 0f,
                pageTopLeftOnScreen = pageTopLeft,
                scale = zoom,
                touchRadiusPx = 36f,
                rotationHandleOffsetPx = rotHandleOffsetPx
            )
            assertEquals("Bottom-right handle must align at zoom=$zoom", com.example.model.HandleType.BOTTOM_RIGHT, brHit)

            // Test rotation handle alignment using exact screen-space offset
            val rotHit = com.example.pdf.PdfCoordinateTransformer.hitTestHandle(
                touchScreenPoint = androidx.compose.ui.geometry.Offset(screenRect.center.x, screenRect.top - rotHandleOffsetPx),
                bounds = bounds,
                rotationDeg = 0f,
                pageTopLeftOnScreen = pageTopLeft,
                scale = zoom,
                touchRadiusPx = 36f,
                rotationHandleOffsetPx = rotHandleOffsetPx
            )
            assertEquals("Rotation handle must align at zoom=$zoom", com.example.model.HandleType.ROTATE, rotHit)
        }
    }

    @Test
    fun testZoomAndPanNeverAlterExportedPdfGeometryOrPageDimensions() {
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val originalDoc = PdfParser.parse(context, sampleFile)
        val page0 = originalDoc.getPage(0)!!
        val page1 = originalDoc.getPage(1)!!

        // Snapshot untouched object coordinates and page dimensions before viewing transforms
        val untouchedTextsPage0 = page0.elements.filterIsInstance<PdfTextElement>()
        val targetText = untouchedTextsPage0.first { it.text.contains("INVOICE") }
        val otherText = untouchedTextsPage0.first { it.id != targetText.id }
        val originalPage0Size = page0.widthPt to page0.heightPt
        val originalPage1Size = page1.widthPt to page1.heightPt
        val originalOtherBounds = otherText.bounds

        // Simulate Fit Page, Fit Width, high pinch zoom & 2D pan transforms
        val layout = com.example.pdf.ViewportTransform.buildLayout(originalDoc)
        val fitScale = com.example.pdf.ViewportTransform.computeFitPageScale(page0.widthPt, page0.heightPt, 1080f, 1920f, 28f)
        val fitPan = com.example.pdf.ViewportTransform.computePanForPage(layout, 0, fitScale, 1080f, 1920f, 14f)
        val (zoomedScale, zoomedPan) = com.example.pdf.ViewportTransform.zoomAroundPoint(
            fitScale,
            fitPan,
            zoomFactor = 3.5f,
            centroid = androidx.compose.ui.geometry.Offset(540f, 800f)
        )
        com.example.pdf.ViewportTransform.clampPan(zoomedPan, zoomedScale, layout, 1080f, 1920f, 14f)

        // Edit one text item using PDF coordinates while zoomed
        val editedTarget = targetText.copy(text = "INVOICE #2026-ZOOM", isModified = true)
        val modifiedDoc = originalDoc.withUpdatedPage(page0.withUpdatedElement(editedTarget))

        // Verify untouched element in modifiedDoc is bit-for-bit identical after viewing transforms
        val untouchedInModified = modifiedDoc.getPage(0)!!.findElementById(otherText.id)!!
        assertEquals(originalOtherBounds.left, untouchedInModified.bounds.left, 0.0001f)
        assertEquals(originalOtherBounds.top, untouchedInModified.bounds.top, 0.0001f)
        assertEquals(originalOtherBounds.right, untouchedInModified.bounds.right, 0.0001f)
        assertEquals(originalOtherBounds.bottom, untouchedInModified.bounds.bottom, 0.0001f)

        val outFile = File(context.cacheDir, "test_zoom_pan_geometry_preserved.pdf")
        if (outFile.exists()) outFile.delete()
        val exportResult = PdfExporter.export(context, modifiedDoc, outFile)
        assertTrue("Export after zoom/pan must succeed", exportResult.isSuccess)

        val reloaded = PdfParser.parse(context, outFile)
        assertEquals(originalPage0Size.first, reloaded.getPage(0)!!.widthPt, 0.5f)
        assertEquals(originalPage0Size.second, reloaded.getPage(0)!!.heightPt, 0.5f)
        assertEquals(originalPage1Size.first, reloaded.getPage(1)!!.widthPt, 0.5f)
        assertEquals(originalPage1Size.second, reloaded.getPage(1)!!.heightPt, 0.5f)

        val reloadedOther = reloaded.getPage(0)!!.elements
            .filterIsInstance<PdfTextElement>()
            .firstOrNull { it.text == otherText.text }
        assertNotNull("Untouched text must be preserved in exported PDF", reloadedOther)
        assertEquals("Untouched left must remain unchanged", originalOtherBounds.left, reloadedOther!!.bounds.left, 2f)
        assertEquals("Untouched top must remain within ascent tolerance", originalOtherBounds.top, reloadedOther.bounds.top, 5f)
        assertEquals("Untouched font size must remain unchanged", otherText.fontSizePt, reloadedOther.fontSizePt, 0.5f)
    }

    @Test
    fun testFullyFlattenedPdfClassificationInpaintingAndBorderReconstruction() {
        val doc = com.tom_roush.pdfbox.pdmodel.PDDocument()
        val pdPage = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.LETTER)
        doc.addPage(pdPage)

        // Create a tinted flattened raster bitmap (light blue-grey paper 210, 225, 240) with dark text + divider line
        val bmp = Bitmap.createBitmap(612, 792, Bitmap.Config.ARGB_8888)
        val paperColor = Color.rgb(210, 225, 240)
        bmp.eraseColor(paperColor)

        val inkColor = Color.rgb(25, 35, 50)
        // Paint crisp pixel regions directly (Robolectric legacy ShadowCanvas stubs drawText/drawRect, whereas setPixel writes directly)
        for (y in 88..108) {
            for (x in 60..145) bmp.setPixel(x, y, inkColor)
            for (x in 160..255) bmp.setPixel(x, y, inkColor)
        }
        // Horizontal divider line spanning >35% of width
        for (y in 130..133) {
            for (x in 60..540) bmp.setPixel(x, y, inkColor)
        }
        // Second text region
        for (y in 182..198) {
            for (x in 60..190) bmp.setPixel(x, y, inkColor)
            for (x in 205..310) bmp.setPixel(x, y, inkColor)
        }

        val imgXObj = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bmp)
        val stream = com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, pdPage)
        stream.drawImage(imgXObj, 0f, 0f, 612f, 792f)
        stream.close()

        val flattenedFile = File(context.cacheDir, "test_flattened_tinted.pdf")
        doc.save(flattenedFile)
        doc.close()

        val parsed = PdfParser.parse(context, flattenedFile)
        val page = parsed.getPage(0)!!
        assertEquals(
            "Pure raster PDF must be classified as FLATTENED_IMAGE",
            com.example.model.PageContentClassification.FLATTENED_IMAGE,
            page.contentClassification
        )

        // Reconstruct text bands & borders via FlattenedReconstructionEngine
        val result = kotlinx.coroutines.runBlocking {
            com.example.pdf.FlattenedReconstructionEngine.reconstructPage(page)
        }
        assertTrue("Must detect text region(s) from flattened image", result.textElements.isNotEmpty())
        assertTrue("Must detect divider border line", result.shapeElements.isNotEmpty())
        assertTrue(
            "Reconstructed text must have RECONSTRUCTED_OCR origin",
            result.textElements.all { it.origin == com.example.model.ElementOrigin.RECONSTRUCTED_OCR }
        )

        // Verify background inpainting cleans region with matching tinted paper (NOT pure white #FFFFFF)
        val regionToClean = PdfRect(55f, 80f, 380f, 122f)
        val inpainted = com.example.pdf.BackgroundInpaintingEngine.inpaintRegion(
            sourceBitmap = bmp,
            regionPdfRect = regionToClean,
            pageWidthPt = 612f,
            pageHeightPt = 792f
        )
        val centerCleanedPx = inpainted.cleanedBitmap.getPixel(200, 100)
        assertTrue(
            "Inpainted pixel blue channel should match tinted paper (~240) and not stamp pure white R=255",
            Color.red(centerCleanedPx) < 235 && Color.blue(centerCleanedPx) > 220
        )
    }

    @Test
    fun testMixedNativeAndFlattenedPdfClassification() {
        val doc = com.tom_roush.pdfbox.pdmodel.PDDocument()
        val pdPage = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.LETTER)
        doc.addPage(pdPage)

        val bgBmp = Bitmap.createBitmap(400, 520, Bitmap.Config.ARGB_8888)
        bgBmp.eraseColor(Color.rgb(245, 245, 250))
        val bgXObj = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bgBmp)

        val stream = com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, pdPage)
        stream.drawImage(bgXObj, 0f, 0f, 612f, 792f)
        stream.beginText()
        stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 16f)
        stream.newLineAtOffset(72f, 700f)
        stream.showText("Native Overlay Vector Heading")
        stream.endText()
        stream.close()

        val mixedFile = File(context.cacheDir, "test_mixed_pdf.pdf")
        doc.save(mixedFile)
        doc.close()

        val parsed = PdfParser.parse(context, mixedFile)
        val page = parsed.getPage(0)!!
        assertEquals(
            "Page with full raster image + native text must classify as MIXED_NATIVE_AND_FLATTENED",
            com.example.model.PageContentClassification.MIXED_NATIVE_AND_FLATTENED,
            page.contentClassification
        )
    }

    @Test
    fun testTablesBordersAndMultiImageExportFidelity() {
        val doc = com.tom_roush.pdfbox.pdmodel.PDDocument()
        val pdPage = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.LETTER)
        doc.addPage(pdPage)

        val img1 = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val img2 = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val xObj1 = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, img1)
        val xObj2 = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, img2)

        val stream = com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, pdPage)
        stream.drawImage(xObj1, 50f, 680f, 60f, 60f)
        stream.drawImage(xObj2, 130f, 680f, 60f, 60f)

        // Draw table borders
        stream.setStrokingColor(30, 41, 59)
        stream.setLineWidth(1.5f)
        stream.addRect(50f, 450f, 500f, 150f)
        stream.stroke()
        stream.moveTo(50f, 550f)
        stream.lineTo(550f, 550f)
        stream.stroke()

        stream.beginText()
        stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 12f)
        stream.newLineAtOffset(60f, 570f)
        stream.showText("Column A | Column B")
        stream.endText()
        stream.close()

        val tableFile = File(context.cacheDir, "test_tables_multi_image.pdf")
        doc.save(tableFile)
        doc.close()

        val parsed = PdfParser.parse(context, tableFile)
        val page = parsed.getPage(0)!!
        val imgs = page.elements.filterIsInstance<PdfImageElement>()
        val shapes = page.elements.filterIsInstance<PdfShapeElement>()
        assertEquals("Must extract both independent images", 2, imgs.size)
        assertTrue("Must extract table rectangle & border line", shapes.size >= 2)

        // Crop + opacity on image 1 and export
        val croppedImg1 = imgs[0].copy(
            opacity = 0.7f,
            cropNormalizedRect = PdfRect(0.1f, 0.1f, 0.9f, 0.9f),
            isModified = true
        )
        val updatedDoc = parsed.withUpdatedPage(page.withUpdatedElement(croppedImg1))
        val out = File(context.cacheDir, "test_tables_multi_image_out.pdf")
        val res = PdfExporter.export(context, updatedDoc, out)
        assertTrue("Export with cropped translucent image & table vectors must succeed", res.isSuccess)
    }

    @Test
    fun testViewModelStudioWorkflowClipboardGroupsLayersBackgroundAndHome() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = com.example.viewmodel.PdfEditorViewModel(app)

        // 1. Starts on Home Dashboard
        assertEquals(com.example.model.StudioScreen.HOME, vm.uiState.value.currentScreen)

        // 2. Create blank multi-page document
        vm.createBlankDocument(
            title = "Studio Blueprint",
            widthPt = 612f,
            heightPt = 792f,
            pageCount = 2,
            bgColorArgb = 0xFFFFFBF0L
        )
        assertEquals(com.example.model.StudioScreen.EDITOR, vm.uiState.value.currentScreen)
        assertEquals(2, vm.uiState.value.document?.pageCount)

        // 3. Insert text + 2 shapes
        vm.insertNewTextElement()
        vm.finishTextEditing()
        vm.insertNewShapeElement(ShapeType.RECTANGLE)
        val rectId = vm.uiState.value.singleSelectedElement!!.id
        vm.insertNewShapeElement(ShapeType.CIRCLE)
        val circleId = vm.uiState.value.singleSelectedElement!!.id

        // 4. Multi-select & Group + Align
        vm.selectLayerElements(setOf(rectId, circleId))
        vm.groupSelected()
        val page0AfterGroup = vm.uiState.value.currentPage!!
        assertEquals(1, page0AfterGroup.groups.size)
        val groupId = page0AfterGroup.groups.first().id
        assertTrue(page0AfterGroup.findElementById(rectId)!!.groupId == groupId)
        vm.alignSelected(com.example.viewmodel.AlignMode.LEFT)
        val alignedRect = vm.uiState.value.currentPage!!.findElementById(rectId)!!
        val alignedCircle = vm.uiState.value.currentPage!!.findElementById(circleId)!!
        assertEquals(alignedRect.bounds.left, alignedCircle.bounds.left, 0.01f)

        // 5. Group Lock propagates to members
        vm.toggleGroupLock(groupId)
        assertTrue(vm.uiState.value.currentPage!!.isEffectivelyLocked(alignedRect))
        vm.toggleGroupLock(groupId)

        // 6. Layer visibility, rename, reorder & undo/redo
        vm.toggleElementVisibility(circleId)
        assertFalse(vm.uiState.value.currentPage!!.visibleActiveElements.any { it.id == circleId })
        vm.toggleElementVisibility(circleId)
        vm.renameElement(rectId, "Primary Card")
        assertEquals("Primary Card", vm.uiState.value.currentPage!!.findElementById(rectId)!!.displayName)

        // 7. Copy vector group members across pages & across documents
        vm.selectLayerElements(setOf(rectId, circleId))
        vm.copySelected()
        vm.selectPage(1, requestScroll = false)
        vm.paste()
        assertEquals(2, vm.uiState.value.currentPage!!.activeElements.size)

        // Cut from page 1 -> create new doc -> paste across documents!
        val pastedIds = vm.uiState.value.selectedElementIds
        assertEquals(2, pastedIds.size)
        vm.cutSelected()
        assertEquals(0, vm.uiState.value.currentPage!!.activeElements.size)

        vm.createBlankDocument(title = "Target Document", pageCount = 1)
        vm.paste()
        assertEquals(
            "Clipboard must paste objects cleanly across documents",
            2,
            vm.uiState.value.currentPage!!.activeElements.size
        )

        // 8. Background color, remove (preserves elements), restore original
        vm.setPageBackgroundColor(0xFFE0F2FEL, applyToAllPages = true)
        assertEquals(0xFFE0F2FEL, vm.uiState.value.currentPage!!.backgroundConfig.colorArgb)
        vm.removePageBackground(applyToAllPages = false)
        assertTrue(vm.uiState.value.currentPage!!.backgroundConfig.isRemoved)
        assertEquals(2, vm.uiState.value.currentPage!!.activeElements.size)
        vm.restoreOriginalBackground(applyToAllPages = false)
        assertFalse(vm.uiState.value.currentPage!!.backgroundConfig.isRemoved)

        // 9. Undo / Redo & Navigate back to Home preserving working copy
        assertTrue(vm.uiState.value.canUndo)
        vm.undo()
        assertTrue(vm.uiState.value.canRedo)
        vm.redo()
        vm.navigateToHome()
        assertEquals(com.example.model.StudioScreen.HOME, vm.uiState.value.currentScreen)
        assertNotNull("Active working document must remain preserved when returning Home", vm.uiState.value.document)
        vm.resumeActiveDocument()
        assertEquals(com.example.model.StudioScreen.EDITOR, vm.uiState.value.currentScreen)

        // 10. Thumbnail generator & SavedProjectsManager check
        val thumb = com.example.pdf.PdfThumbnailProvider.renderPageModelThumbnail(vm.uiState.value.currentPage!!, 120)
        assertTrue(thumb.width > 0 && thumb.height > 0)

        val savedMgr = com.example.pdf.SavedProjectsManager(context)
        val tmpSave = File(context.filesDir, "saved_pdfs/unit_saved_test.pdf").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        savedMgr.recordSavedProject(tmpSave, "Unit Saved Project", 2, "Native Editable")
        assertTrue(savedMgr.getSavedProjects().any { it.title == "Unit Saved Project" })
    }
}
