package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ObjectSegmentationEngine
import com.example.model.PdfColorSpaceType
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextRenderCategory
import com.example.pdf.ExportOptions
import com.example.pdf.PdfExporter
import com.example.pdf.PdfParser
import com.example.pdf.SamplePdfProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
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
class PdfFidelityRepairTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
    }

    @Test
    fun testClippingPathDoesNotProduceSolidBlackBox() {
        // Create a PDF with a clipping path: re W n (append rectangle, clip, endpath without fill)
        val file = File(context.cacheDir, "test_clip_path.pdf")
        val doc = PDDocument()
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)

        PDPageContentStream(doc, page).use { stream ->
            // Simulate typical vector clipping path in PDF (e.g. from Chrome, Illustrator, LibreOffice)
            stream.addRect(50f, 50f, 400f, 600f)
            stream.clip()
            // In raw PDF this is `re W n`. In PDFBox, stream.clip() + no fill followed by normal draw
            stream.setFont(PDType1Font.HELVETICA_BOLD, 18f)
            stream.beginText()
            stream.newLineAtOffset(100f, 700f)
            stream.showText("Clipped Content Text")
            stream.endText()
        }
        doc.save(file)
        doc.close()

        val parsed = PdfParser.parse(context, file)
        assertNotNull(parsed)
        val p0 = parsed.getPage(0)
        assertNotNull(p0)

        // Ensure there is NO giant black shape with bounds equal to 400x600 filling the page!
        val shapes = p0!!.elements.filterIsInstance<PdfShapeElement>()
        val giantBlackBoxes = shapes.filter { shape ->
            shape.fillColorArgb == 0xFF000000.toLong() &&
                shape.bounds.width >= 350f && shape.bounds.height >= 500f
        }
        assertTrue("Parser must NOT turn clipping path into solid black fill rectangle", giantBlackBoxes.isEmpty())

        // Check diagnostics are present
        assertNotNull("Page diagnostics must be emitted", p0.diagnostics)
        assertTrue("Diagnostics should count parsed elements", p0.diagnostics!!.totalElementsParsed >= 1)
    }

    @Test
    fun testHairlineRulesPreservedAndNotFiltered() {
        val file = File(context.cacheDir, "test_hairlines.pdf")
        val doc = PDDocument()
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)

        PDPageContentStream(doc, page).use { stream ->
            stream.setLineWidth(0.5f) // Hairline rule
            stream.moveTo(50f, 500f)
            stream.lineTo(550f, 500f)
            stream.stroke()

            stream.setLineWidth(0.25f) // Ultra-thin border
            stream.moveTo(50f, 300f)
            stream.lineTo(550f, 300f)
            stream.stroke()
        }
        doc.save(file)
        doc.close()

        val parsed = PdfParser.parse(context, file)
        val p0 = parsed.getPage(0)!!
        val shapes = p0.elements.filterIsInstance<PdfShapeElement>()

        assertTrue("Hairline lines must be extracted and preserved", shapes.isNotEmpty())
        assertTrue("Should detect hairline property", shapes.any { it.isHairline })
    }

    @Test
    fun testSampleInvoiceParsingAndDiagnostics() {
        val sampleFile = SamplePdfProvider.getSampleFile(context, SamplePdfProvider.SampleType.INVOICE_BUSINESS)
        val doc = PdfParser.parse(context, sampleFile)
        val p0 = doc.getPage(0)
        assertNotNull(p0)
        val diag = p0!!.diagnostics
        assertNotNull("Diagnostics must be available", diag)
        assertTrue("Diagnostic element count > 0", diag!!.totalElementsParsed > 0)

        // Verify text render category is populated
        val texts = p0.elements.filterIsInstance<PdfTextElement>()
        assertTrue("Texts found", texts.isNotEmpty())
        assertTrue("Text elements have render categories assigned", texts.all { it.renderCategory != null })
    }

    @Test
    fun testBulkMaskOperationsAndFringeDecontamination() {
        val w = 100
        val h = 100
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(200, 50, 50)) // Reddish foreground

        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        mask.eraseColor(Color.TRANSPARENT)
        // Center 50x50 white mask
        for (y in 25 until 75) {
            for (x in 25 until 75) {
                mask.setPixel(x, y, Color.WHITE)
            }
        }

        val applied = ObjectSegmentationEngine.applyAlphaMask(src, mask)
        assertEquals(w, applied.width)
        assertEquals(h, applied.height)
        assertEquals(0, Color.alpha(applied.getPixel(10, 10)))
        assertEquals(255, Color.alpha(applied.getPixel(50, 50)))

        // Test mask inversion
        val inverted = ObjectSegmentationEngine.invertMask(mask)
        assertEquals(255, Color.alpha(inverted.getPixel(10, 10)))
        assertEquals(0, Color.alpha(inverted.getPixel(50, 50)))

        // Test mask expansion
        val expanded = ObjectSegmentationEngine.expandContractMask(mask, 3)
        assertTrue("Expanded mask should have white pixel near original boundary", Color.alpha(expanded.getPixel(23, 23)) > 0)

        // Test cutout with decontamination
        val cutout = ObjectSegmentationEngine.extractMaskedCutout(src, mask, 25, 25, 50, 50, estimatedBgColor = Color.WHITE)
        assertEquals(50, cutout.width)
        assertEquals(50, cutout.height)
        assertEquals(255, Color.alpha(cutout.getPixel(25, 25)))
    }
}
