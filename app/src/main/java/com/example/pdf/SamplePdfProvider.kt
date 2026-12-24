package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.io.FileOutputStream

object SamplePdfProvider {

    enum class SampleType {
        INVOICE_BUSINESS,
        NEWSLETTER_BROCHURE,
        SCANNED_AGREEMENT
    }

    @Synchronized
    fun getSampleFile(context: Context, type: SampleType): File {
        val fileName = when (type) {
            SampleType.INVOICE_BUSINESS -> "sample_invoice_v2.pdf"
            SampleType.NEWSLETTER_BROCHURE -> "sample_newsletter_v2.pdf"
            SampleType.SCANNED_AGREEMENT -> "sample_scanned_v2.pdf"
        }
        val file = File(context.cacheDir, fileName)
        if (!file.exists() || file.length() == 0L) {
            val tempFile = File(context.cacheDir, "$fileName.tmp")
            if (tempFile.exists()) tempFile.delete()
            try {
                when (type) {
                    SampleType.INVOICE_BUSINESS -> generateInvoicePdf(context, tempFile)
                    SampleType.NEWSLETTER_BROCHURE -> generateNewsletterPdf(context, tempFile)
                    SampleType.SCANNED_AGREEMENT -> generateScannedPdf(context, tempFile)
                }
                if (tempFile.exists() && tempFile.length() > 0L) {
                    if (file.exists()) file.delete()
                    if (!tempFile.renameTo(file)) {
                        tempFile.copyTo(file, overwrite = true)
                        tempFile.delete()
                    }
                }
            } catch (e: Exception) {
                if (tempFile.exists()) tempFile.delete()
                throw e
            }
        }
        return file
    }

    private fun generateInvoicePdf(context: Context, targetFile: File) {
        val document = PDDocument()
        val page = PDPage(PDRectangle.LETTER) // 612 x 792 pt
        document.addPage(page)

        // Create a sample company logo bitmap
        val logoBitmap = Bitmap.createBitmap(160, 60, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(logoBitmap)
        canvas.drawColor(Color.rgb(37, 99, 235)) // Blue
        val paint = Paint().apply {
            color = Color.WHITE
            textSize = 22f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("ACME CORP", 80f, 38f, paint)
        val logoXObject = LosslessFactory.createFromImage(document, logoBitmap)

        val contentStream = PDPageContentStream(document, page)

        // Draw header logo image
        contentStream.drawImage(logoXObject, 50f, 700f, 130f, 50f)

        // Draw Title
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 22f)
        contentStream.setNonStrokingColor(30, 41, 59)
        contentStream.newLineAtOffset(380f, 725f)
        contentStream.showText("INVOICE #INV-2026")
        contentStream.endText()

        // Draw Metadata
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(380f, 705f)
        contentStream.showText("Date: December 18, 2026")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_OBLIQUE, 11f)
        contentStream.newLineAtOffset(380f, 690f)
        contentStream.showText("Due: Upon Receipt")
        contentStream.endText()

        // Bill to section
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 12f)
        contentStream.newLineAtOffset(50f, 640f)
        contentStream.showText("BILLED TO:")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(50f, 622f)
        contentStream.showText("Global Enterprise Solutions Ltd.")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(50f, 606f)
        contentStream.showText("452 Innovation Blvd, Suite 800")
        contentStream.endText()

        // Table Header Rectangle
        contentStream.setNonStrokingColor(241, 245, 249)
        contentStream.addRect(50f, 545f, 512f, 26f)
        contentStream.fill()

        // Table Header Text
        contentStream.setNonStrokingColor(15, 23, 42)
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 10f)
        contentStream.newLineAtOffset(60f, 554f)
        contentStream.showText("DESCRIPTION")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 10f)
        contentStream.newLineAtOffset(360f, 554f)
        contentStream.showText("QTY")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 10f)
        contentStream.newLineAtOffset(420f, 554f)
        contentStream.showText("RATE")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 10f)
        contentStream.newLineAtOffset(490f, 554f)
        contentStream.showText("AMOUNT")
        contentStream.endText()

        // Line Item 1
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(60f, 520f)
        contentStream.showText("Mobile PDF Object Editor Development")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(365f, 520f)
        contentStream.showText("1")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(415f, 520f)
        contentStream.showText("$3,200.00")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 11f)
        contentStream.newLineAtOffset(485f, 520f)
        contentStream.showText("$3,200.00")
        contentStream.endText()

        // Line Item 2
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(60f, 490f)
        contentStream.showText("LibreOffice Draw Interactive Engine")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(365f, 490f)
        contentStream.showText("1")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA, 11f)
        contentStream.newLineAtOffset(415f, 490f)
        contentStream.showText("$1,850.00")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 11f)
        contentStream.newLineAtOffset(485f, 490f)
        contentStream.showText("$1,850.00")
        contentStream.endText()

        // Divider Line
        contentStream.setStrokingColor(203, 213, 225)
        contentStream.setLineWidth(1f)
        contentStream.moveTo(50f, 460f)
        contentStream.lineTo(562f, 460f)
        contentStream.stroke()

        // Total
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 14f)
        contentStream.setNonStrokingColor(15, 23, 42)
        contentStream.newLineAtOffset(370f, 420f)
        contentStream.showText("TOTAL DUE:")
        contentStream.endText()

        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_BOLD, 16f)
        contentStream.setNonStrokingColor(37, 99, 235)
        contentStream.newLineAtOffset(480f, 420f)
        contentStream.showText("$5,050.00")
        contentStream.endText()

        // Footer terms
        contentStream.beginText()
        contentStream.setFont(PDType1Font.HELVETICA_OBLIQUE, 9f)
        contentStream.setNonStrokingColor(100, 116, 139)
        contentStream.newLineAtOffset(50f, 80f)
        contentStream.showText("Thank you for your business. Wire transfer payments accepted within 30 days.")
        contentStream.endText()

        contentStream.close()

        // Page 2: Payment Terms & Remittance Details
        val page2 = PDPage(PDRectangle.LETTER)
        document.addPage(page2)
        val stream2 = PDPageContentStream(document, page2)

        stream2.setNonStrokingColor(248, 250, 252)
        stream2.addRect(50f, 660f, 512f, 80f)
        stream2.fill()

        stream2.beginText()
        stream2.setFont(PDType1Font.HELVETICA_BOLD, 18f)
        stream2.setNonStrokingColor(30, 41, 59)
        stream2.newLineAtOffset(65f, 705f)
        stream2.showText("PAGE 2 - PAYMENT TERMS & REMITTANCE")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.HELVETICA, 11f)
        stream2.setNonStrokingColor(71, 85, 105)
        stream2.newLineAtOffset(65f, 678f)
        stream2.showText("Invoice Reference: #INV-2026 • Global Enterprise Solutions Ltd.")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.HELVETICA_BOLD, 13f)
        stream2.setNonStrokingColor(15, 23, 42)
        stream2.newLineAtOffset(50f, 610f)
        stream2.showText("1. Wire Transfer Instructions")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.HELVETICA, 11f)
        stream2.setNonStrokingColor(51, 65, 85)
        stream2.newLineAtOffset(50f, 588f)
        stream2.showText("Bank Name: First National Enterprise Bank")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.HELVETICA, 11f)
        stream2.newLineAtOffset(50f, 570f)
        stream2.showText("Account Number: 4009-8821-7734 • Routing: 021000021")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.HELVETICA_BOLD, 13f)
        stream2.setNonStrokingColor(15, 23, 42)
        stream2.newLineAtOffset(50f, 520f)
        stream2.showText("2. Authorized Signatory")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.TIMES_ITALIC, 12f)
        stream2.setNonStrokingColor(37, 99, 235)
        stream2.newLineAtOffset(50f, 495f)
        stream2.showText("Approved by Finance Department, ACME Corp")
        stream2.endText()

        stream2.close()
        document.save(FileOutputStream(targetFile))
        document.close()
    }

    private fun generateNewsletterPdf(context: Context, targetFile: File) {
        val document = PDDocument()
        val page = PDPage(PDRectangle.LETTER)
        document.addPage(page)

        // Banner Graphic Bitmap
        val bannerBitmap = Bitmap.createBitmap(400, 160, Bitmap.Config.ARGB_8888)
        val bCanvas = Canvas(bannerBitmap)
        bCanvas.drawColor(Color.rgb(16, 185, 129)) // Emerald
        val bPaint = Paint().apply {
            color = Color.WHITE
            textSize = 28f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        bCanvas.drawText("CREATIVE STUDIO", 200f, 90f, bPaint)
        val bannerXObj = LosslessFactory.createFromImage(document, bannerBitmap)

        val stream = PDPageContentStream(document, page)

        // Header Shape Banner
        stream.setNonStrokingColor(15, 23, 42)
        stream.addRect(0f, 712f, 612f, 80f)
        stream.fill()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA_BOLD, 24f)
        stream.setNonStrokingColor(255, 255, 255)
        stream.newLineAtOffset(50f, 742f)
        stream.showText("TECH & DESIGN WEEKLY")
        stream.endText()

        // Embed Graphic
        stream.drawImage(bannerXObj, 50f, 490f, 240f, 110f)

        // Headline
        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA_BOLD, 18f)
        stream.setNonStrokingColor(15, 23, 42)
        stream.newLineAtOffset(310f, 580f)
        stream.showText("The Future of Native PDF Editing")
        stream.endText()

        // Article paragraph
        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 10f)
        stream.setNonStrokingColor(71, 85, 105)
        stream.newLineAtOffset(310f, 555f)
        stream.showText("Direct object manipulation bridges desktop and")
        stream.endText()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 10f)
        stream.newLineAtOffset(310f, 540f)
        stream.showText("mobile workflows with high fidelity vector rendering.")
        stream.endText()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 10f)
        stream.newLineAtOffset(310f, 525f)
        stream.showText("Users can replace text and swap images in place.")
        stream.endText()

        // Second article section
        stream.setNonStrokingColor(248, 250, 252)
        stream.addRect(50f, 260f, 512f, 190f)
        stream.fill()

        stream.setStrokingColor(226, 232, 240)
        stream.setLineWidth(1.5f)
        stream.addRect(50f, 260f, 512f, 190f)
        stream.stroke()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA_BOLD, 14f)
        stream.setNonStrokingColor(30, 41, 59)
        stream.newLineAtOffset(70f, 415f)
        stream.showText("Key Highlights: LibreOffice Draw Workflow")
        stream.endText()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 10f)
        stream.setNonStrokingColor(51, 65, 85)
        stream.newLineAtOffset(70f, 385f)
        stream.showText("• Tap any element to select rectangular boundary with 8 resize handles")
        stream.endText()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 10f)
        stream.newLineAtOffset(70f, 360f)
        stream.showText("• Double tap to edit inline text while retaining original typography")
        stream.endText()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 10f)
        stream.newLineAtOffset(70f, 335f)
        stream.showText("• In-place image replacement preserves coordinates and aspect ratio")
        stream.endText()

        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 10f)
        stream.newLineAtOffset(70f, 310f)
        stream.showText("• Text consolidation merges split fragments into single editable block")
        stream.endText()

        stream.close()

        // Page 2 of Newsletter
        val page2 = PDPage(PDRectangle.LETTER)
        document.addPage(page2)
        val stream2 = PDPageContentStream(document, page2)

        stream2.setNonStrokingColor(15, 23, 42)
        stream2.addRect(0f, 732f, 612f, 60f)
        stream2.fill()

        stream2.beginText()
        stream2.setFont(PDType1Font.HELVETICA_BOLD, 18f)
        stream2.setNonStrokingColor(255, 255, 255)
        stream2.newLineAtOffset(50f, 755f)
        stream2.showText("TECH & DESIGN WEEKLY - PAGE 2")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.TIMES_ROMAN, 16f)
        stream2.setNonStrokingColor(15, 23, 42)
        stream2.newLineAtOffset(50f, 680f)
        stream2.showText("Typography & Multi-Page Document Fidelity")
        stream2.endText()

        stream2.beginText()
        stream2.setFont(PDType1Font.TIMES_ROMAN, 11f)
        stream2.setNonStrokingColor(71, 85, 105)
        stream2.newLineAtOffset(50f, 650f)
        stream2.showText("Every page opens in full width with smooth vertical scrolling across pages.")
        stream2.endText()

        stream2.close()
        document.save(FileOutputStream(targetFile))
        document.close()
    }

    private fun generateScannedPdf(context: Context, targetFile: File) {
        val document = PDDocument()
        val page = PDPage(PDRectangle.LETTER)
        document.addPage(page)

        // Generate a simulated high-res scanned page bitmap
        val scanWidth = 1200
        val scanHeight = 1550
        val scanBitmap = Bitmap.createBitmap(scanWidth, scanHeight, Bitmap.Config.ARGB_8888)
        val sCanvas = Canvas(scanBitmap)
        // Slightly warm aged paper tone
        sCanvas.drawColor(Color.rgb(249, 248, 244))

        val sPaint = Paint().apply {
            color = Color.rgb(40, 40, 45)
            textSize = 34f
            isAntiAlias = true
        }

        // Draw scanned header
        sPaint.isFakeBoldText = true
        sPaint.textSize = 42f
        sCanvas.drawText("CONFIDENTIAL NON-DISCLOSURE AGREEMENT", 80f, 160f, sPaint)

        sPaint.isFakeBoldText = false
        sPaint.textSize = 28f
        sCanvas.drawText("This agreement is executed between the undersigned parties on this day.", 80f, 250f, sPaint)
        sCanvas.drawText("1. Confidential Information shall include all proprietary technical data.", 80f, 310f, sPaint)
        sCanvas.drawText("2. The Recipient agrees to hold all materials in strict confidence.", 80f, 370f, sPaint)
        sCanvas.drawText("3. Term: This agreement shall remain binding for 3 years from signing.", 80f, 430f, sPaint)
        sCanvas.drawText("Signature: __________________________        Date: __/__/2026", 80f, 550f, sPaint)

        // Draw scan border artifact line
        val linePaint = Paint().apply {
            color = Color.rgb(180, 180, 175)
            strokeWidth = 3f
        }
        sCanvas.drawLine(80f, 190f, 1120f, 190f, linePaint)

        val scannedXObject = LosslessFactory.createFromImage(document, scanBitmap)
        val stream = PDPageContentStream(document, page)
        // Draw the full page scanned image
        stream.drawImage(scannedXObject, 0f, 0f, 612f, 792f)
        stream.close()

        document.save(FileOutputStream(targetFile))
        document.close()
    }
}
