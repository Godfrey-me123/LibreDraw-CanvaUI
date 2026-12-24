package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.ai.DesignPreservationEngine
import com.example.ai.OnnxModelManager
import com.example.ai.TableReconstructionEngine
import com.example.ai.TextLineObservation
import com.example.ai.VisualObjectExtractors
import com.example.ai.VisualReconstructionValidator
import com.example.ai.VisualUnderstandingEngine
import com.example.model.LayerCategory
import com.example.model.PageBackgroundConfig
import com.example.model.PdfDocumentModel
import com.example.model.PdfExportMode
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.pdf.ExportOptions
import com.example.pdf.PdfExporter
import com.example.pdf.UniversalExporter
import com.example.viewmodel.PdfEditorUiState
import com.example.viewmodel.PdfEditorViewModel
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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReconstructionAccuracyBenchmarkTest {

    private lateinit var context: Context

    data class BenchmarkCategoryResult(
        val category: String,
        val objectCount: Int,
        val visualSimilarity: Float,
        val meanColorDeltaPct: Float,
        val durationMs: Long,
        val ramDeltaKb: Long,
        val backgroundType: String
    )

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        OnnxModelManager.initialize(context)
    }

    private fun newPage(w: Float = 400f, h: Float = 560f): PdfPageModel {
        return PdfPageModel(pageIndex = 0, widthPt = w, heightPt = h)
    }

    // -------------------------------------------------------------------------
    // Deterministic Pixel Raster Helpers (works reliably in Robolectric JVM)
    // -------------------------------------------------------------------------

    private fun fillRect(bmp: Bitmap, l: Int, t: Int, r: Int, b: Int, color: Int) {
        val w = bmp.width; val h = bmp.height
        for (y in t.coerceAtLeast(0) until b.coerceAtMost(h)) {
            for (x in l.coerceAtLeast(0) until r.coerceAtMost(w)) {
                bmp.setPixel(x, y, color)
            }
        }
    }

    private fun strokeRect(bmp: Bitmap, l: Int, t: Int, r: Int, b: Int, thickness: Int, color: Int) {
        fillRect(bmp, l, t, r, t + thickness, color)
        fillRect(bmp, l, b - thickness, r, b, color)
        fillRect(bmp, l, t, l + thickness, b, color)
        fillRect(bmp, r - thickness, t, r, b, color)
    }

    private fun fillCircle(bmp: Bitmap, cx: Int, cy: Int, radius: Int, color: Int) {
        val w = bmp.width; val h = bmp.height
        val r2 = radius * radius
        for (y in (cy - radius).coerceAtLeast(0)..(cy + radius).coerceAtMost(h - 1)) {
            for (x in (cx - radius).coerceAtLeast(0)..(cx + radius).coerceAtMost(w - 1)) {
                val dx = x - cx; val dy = y - cy
                if (dx * dx + dy * dy <= r2) bmp.setPixel(x, y, color)
            }
        }
    }

    private fun strokeCircle(bmp: Bitmap, cx: Int, cy: Int, radius: Int, strokeW: Int, color: Int) {
        val w = bmp.width; val h = bmp.height
        val outer2 = (radius + strokeW / 2) * (radius + strokeW / 2)
        val inner2 = (radius - strokeW / 2).coerceAtLeast(0) * (radius - strokeW / 2).coerceAtLeast(0)
        for (y in (cy - radius - strokeW).coerceAtLeast(0)..(cy + radius + strokeW).coerceAtMost(h - 1)) {
            for (x in (cx - radius - strokeW).coerceAtLeast(0)..(cx + radius + strokeW).coerceAtMost(w - 1)) {
                val d2 = (x - cx) * (x - cx) + (y - cy) * (y - cy)
                if (d2 in inner2..outer2) bmp.setPixel(x, y, color)
            }
        }
    }

    private fun drawVerticalGradient(bmp: Bitmap, topColor: Int, botColor: Int) {
        val w = bmp.width; val h = bmp.height
        val r1 = Color.red(topColor); val g1 = Color.green(topColor); val b1 = Color.blue(topColor)
        val r2 = Color.red(botColor); val g2 = Color.green(botColor); val b2 = Color.blue(botColor)
        for (y in 0 until h) {
            val t = y.toFloat() / (h - 1).coerceAtLeast(1)
            val c = Color.rgb(
                (r1 + (r2 - r1) * t).roundToInt(),
                (g1 + (g2 - g1) * t).roundToInt(),
                (b1 + (b2 - b1) * t).roundToInt()
            )
            for (x in 0 until w) bmp.setPixel(x, y, c)
        }
    }

    private fun drawCursiveSignature(bmp: Bitmap, x0: Int, y0: Int, width: Int, amp: Int, thickness: Int, color: Int) {
        val w = bmp.width; val h = bmp.height
        for (dx in 0 until width) {
            val x = x0 + dx
            val y = y0 + (sin(dx * 0.085) * amp + sin(dx * 0.21) * (amp * 0.45)).roundToInt()
            for (oy in -thickness..thickness) {
                for (ox in -thickness..thickness) {
                    val px = x + ox; val py = y + oy
                    if (px in 0 until w && py in 0 until h && hypot(ox.toDouble(), oy.toDouble()) <= thickness) {
                        bmp.setPixel(px, py, color)
                    }
                }
            }
        }
    }

    private fun drawSimulatedTextGlyphs(bmp: Bitmap, l: Int, t: Int, count: Int, charW: Int, charH: Int, strokeW: Int, color: Int) {
        var x = l
        for (i in 0 until count) {
            strokeRect(bmp, x, t, x + charW, t + charH, strokeW, color)
            x += charW + maxOf(3, strokeW + 2)
        }
    }

    // -------------------------------------------------------------------------
    // 13 Ground-Truth Pixel Fixtures
    // -------------------------------------------------------------------------

    private fun fixtureColoredCertificate(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(252, 248, 232))
        strokeRect(bmp, 18, 18, 382, 542, 6, Color.rgb(184, 134, 11))
        drawSimulatedTextGlyphs(bmp, 85, 68, 9, 18, 24, 3, Color.rgb(15, 35, 85))
        // Red circular seal bottom-right
        strokeCircle(bmp, 310, 440, 36, 5, Color.rgb(205, 30, 30))
        strokeCircle(bmp, 310, 440, 22, 4, Color.rgb(205, 30, 30))
        // Dark cursive ink signature bottom-left
        drawCursiveSignature(bmp, 60, 445, 145, 22, 2, Color.rgb(20, 28, 48))
        return bmp
    }

    private fun fixtureOfficialForm(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        fillRect(bmp, 0, 0, 400, 72, Color.rgb(30, 64, 175))
        drawSimulatedTextGlyphs(bmp, 24, 24, 10, 14, 22, 3, Color.WHITE)
        for (i in 0..4) {
            val y = 130 + i * 75
            strokeRect(bmp, 30, y - 16, 48, y + 2, 2, Color.BLACK)
            fillRect(bmp, 65, y, 365, y + 3, Color.DKGRAY)
        }
        return bmp
    }

    private fun fixtureStampedDocument(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        drawSimulatedTextGlyphs(bmp, 40, 60, 10, 14, 18, 2, Color.BLACK)
        strokeCircle(bmp, 290, 220, 42, 6, Color.rgb(210, 30, 30))
        strokeCircle(bmp, 290, 220, 28, 4, Color.rgb(210, 30, 30))
        strokeRect(bmp, 60, 320, 210, 390, 5, Color.rgb(25, 95, 220))
        return bmp
    }

    private fun fixtureSignedDocument(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(250, 250, 250))
        drawCursiveSignature(bmp, 75, 385, 200, 28, 2, Color.rgb(18, 24, 38))
        fillRect(bmp, 70, 430, 300, 433, Color.GRAY)
        return bmp
    }

    private fun fixtureIdentityCard(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 260, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(241, 245, 249))
        fillRect(bmp, 0, 0, 400, 64, Color.rgb(15, 23, 62))
        drawSimulatedTextGlyphs(bmp, 24, 20, 9, 14, 22, 3, Color.WHITE)
        fillRect(bmp, 24, 88, 120, 210, Color.rgb(59, 130, 246))
        fillCircle(bmp, 72, 126, 20, Color.rgb(254, 215, 170))
        fillCircle(bmp, 345, 120, 24, Color.rgb(16, 185, 129))
        return bmp
    }

    private fun fixturePosterGradient(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        drawVerticalGradient(bmp, Color.rgb(30, 27, 75), Color.rgb(124, 58, 237))
        drawSimulatedTextGlyphs(bmp, 55, 70, 9, 22, 32, 4, Color.WHITE)
        fillRect(bmp, 50, 175, 350, 420, Color.rgb(245, 245, 255))
        fillCircle(bmp, 200, 295, 45, Color.rgb(249, 115, 22))
        return bmp
    }

    private fun fixtureFlyerMultiPanel(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        fillRect(bmp, 0, 0, 400, 190, Color.rgb(220, 38, 38))
        fillRect(bmp, 0, 190, 400, 380, Color.rgb(254, 243, 199))
        fillRect(bmp, 0, 380, 400, 560, Color.rgb(17, 24, 39))
        fillCircle(bmp, 310, 285, 42, Color.rgb(16, 185, 129))
        drawSimulatedTextGlyphs(bmp, 36, 70, 8, 22, 28, 4, Color.WHITE)
        return bmp
    }

    private fun fixtureMultiColumnDoc(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        for (row in 0 until 7) {
            fillRect(bmp, 24, 50 + row * 34, 175, 62 + row * 34, Color.rgb(30, 41, 59))
            fillRect(bmp, 215, 50 + row * 34, 370, 62 + row * 34, Color.rgb(30, 41, 59))
        }
        return bmp
    }

    private fun fixtureComplexTable(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        // Header fill
        fillRect(bmp, 40, 60, 360, 120, Color.rgb(226, 232, 240))
        val lineColor = Color.rgb(15, 23, 42)
        // Horizontal rows (y = 60, 120, 180, 240, 300)
        for (y in listOf(60, 120, 180, 240, 300)) {
            fillRect(bmp, 40, y, 360, y + 3, lineColor)
        }
        // Columns (x = 40, 140, 250, 360); note x=140 starts at y=120 -> merged header span across (0,0)-(0,1)!
        fillRect(bmp, 40, 60, 43, 303, lineColor)
        fillRect(bmp, 140, 120, 143, 303, lineColor)
        fillRect(bmp, 250, 60, 253, 303, lineColor)
        fillRect(bmp, 357, 60, 360, 303, lineColor)
        return bmp
    }

    private fun fixtureTiltedDocument(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(215, 218, 222))
        // Skewed/rotated white paper sheet drawn pixel-by-pixel
        val cosA = 0.996f; val sinA = 0.087f // ~5 deg
        for (y in 40 until 520) {
            for (x in 35 until 365) {
                val dx = x - 200f; val dy = y - 280f
                val rx = dx * cosA + dy * sinA
                val ry = -dx * sinA + dy * cosA
                if (abs(rx) <= 145f && abs(ry) <= 210f) {
                    val onEdge = abs(rx) >= 142f || abs(ry) >= 207f
                    bmp.setPixel(x, y, if (onEdge) Color.DKGRAY else Color.WHITE)
                }
            }
        }
        strokeCircle(bmp, 270, 410, 30, 4, Color.rgb(220, 38, 38))
        return bmp
    }

    private fun fixtureOverlappingSignatureText(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        drawSimulatedTextGlyphs(bmp, 50, 195, 11, 14, 22, 2, Color.rgb(30, 41, 59))
        drawCursiveSignature(bmp, 120, 200, 160, 26, 2, Color.rgb(29, 78, 216))
        return bmp
    }

    private fun fixturePatternedBackground(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        for (y in 0 until 400) {
            for (x in 0 until 400) {
                val stripe = ((x + y) % 24) < 3
                bmp.setPixel(x, y, if (stripe) Color.rgb(226, 232, 240) else Color.rgb(248, 250, 252))
            }
        }
        fillRect(bmp, 55, 140, 345, 260, Color.rgb(15, 23, 42))
        fillCircle(bmp, 200, 200, 30, Color.rgb(250, 204, 21))
        return bmp
    }

    private fun fixtureLogosAndPhoto(): Bitmap {
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        fillCircle(bmp, 80, 80, 36, Color.rgb(37, 99, 235))
        fillRect(bmp, 66, 66, 94, 94, Color.rgb(250, 204, 21))
        // Multi-tone landscape block
        for (y in 160 until 360) {
            val t = (y - 160) / 200f
            val c = Color.rgb((5 + 240 * t).roundToInt(), (150 - 30 * t).roundToInt(), (200 - 160 * t).roundToInt())
            for (x in 40 until 360) bmp.setPixel(x, y, c)
        }
        return bmp
    }

    // -------------------------------------------------------------------------
    // Benchmark Execution across All 13 Categories
    // -------------------------------------------------------------------------

    @Test
    fun benchmarkAll13DocumentCategories_measureAccuracyAndPerformance() = runBlocking {
        val fixtures: List<Pair<String, Bitmap>> = listOf(
            "1_ColoredCertificate" to fixtureColoredCertificate(),
            "2_OfficialForm" to fixtureOfficialForm(),
            "3_StampedDocument" to fixtureStampedDocument(),
            "4_SignedDocument" to fixtureSignedDocument(),
            "5_IdentityCard" to fixtureIdentityCard(),
            "6_GradientPoster" to fixturePosterGradient(),
            "7_MultiPanelFlyer" to fixtureFlyerMultiPanel(),
            "8_MultiColumnDocument" to fixtureMultiColumnDoc(),
            "9_ComplexMergedTable" to fixtureComplexTable(),
            "10_TiltedDocument" to fixtureTiltedDocument(),
            "11_OverlappingSigText" to fixtureOverlappingSignatureText(),
            "12_PatternedBackground" to fixturePatternedBackground(),
            "13_LogosAndPhoto" to fixtureLogosAndPhoto()
        )

        val runtime = Runtime.getRuntime()
        val results = mutableListOf<BenchmarkCategoryResult>()

        for ((name, bmp) in fixtures) {
            val page = newPage(bmp.width.toFloat(), bmp.height.toFloat())
            val memBefore = (runtime.totalMemory() - runtime.freeMemory()) / 1024L
            val t0 = System.currentTimeMillis()

            val scene = VisualUnderstandingEngine.analyzeDocumentScene(page, bmp)
            val rebuild = VisualUnderstandingEngine.buildEditablePosterLayers(
                page = page,
                sourceBitmap = bmp,
                scene = scene,
                isolateFromBackground = true
            )
            val diff = VisualReconstructionValidator.compareAndValidate(
                sourceBitmap = bmp,
                page = page,
                candidates = scene.objects
            )
            val duration = System.currentTimeMillis() - t0
            val memAfter = (runtime.totalMemory() - runtime.freeMemory()) / 1024L
            val deltaKb = (memAfter - memBefore).coerceAtLeast(0L)

            assertTrue("$name should isolate >= 1 layer cleanly", rebuild.elements.isNotEmpty())
            results.add(
                BenchmarkCategoryResult(
                    category = name,
                    objectCount = rebuild.isolatedLayerCount,
                    visualSimilarity = diff.visualSimilarityScore,
                    meanColorDeltaPct = diff.meanColorDeltaPercent,
                    durationMs = duration,
                    ramDeltaKb = deltaKb,
                    backgroundType = scene.backgroundStyle.type
                )
            )
        }

        val avgSimilarity = results.map { it.visualSimilarity }.average().toFloat()
        val avgDuration = results.map { it.durationMs }.average()
        println("=== LIBREDRAW 13-CATEGORY VISUAL RECONSTRUCTION BENCHMARK ===")
        results.forEach { r ->
            println(
                "${r.category.padEnd(24)} | bg=${r.backgroundType.padEnd(10)} | objs=${r.objectCount.toString().padStart(2)} | sim=${(r.visualSimilarity * 100f).roundToInt()}% | colorDelta=${"%.1f".format(r.meanColorDeltaPct)}% | ${r.durationMs}ms"
            )
        }
        println("OVERALL AVG SIMILARITY: ${(avgSimilarity * 100f).roundToInt()}% | AVG TIME/PAGE: ${avgDuration.roundToInt()}ms")
        assertTrue("Average visual similarity across all 13 categories should remain >= 60%, got $avgSimilarity", avgSimilarity >= 0.60f)
    }

    // -------------------------------------------------------------------------
    // Targeted Invariant & Accuracy Tests
    // -------------------------------------------------------------------------

    @Test
    fun testWhiteTextOnDarkBackgroundColorAndBoldWeightFidelity() {
        val bmp = Bitmap.createBitmap(420, 180, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(12, 22, 58)) // Deep navy poster background
        drawSimulatedTextGlyphs(bmp, 40, 55, 8, 22, 34, 6, Color.WHITE)

        val whiteRectPdf = PdfRect(30f, 45f, 340f, 110f)
        val dual = DesignPreservationEngine.sampleDualModeColors(bmp, whiteRectPdf, 420f, 180f)
        val fgLum = DesignPreservationEngine.luminance(dual.foregroundColorArgb)
        val bgLum = DesignPreservationEngine.luminance(dual.backgroundColorArgb)

        assertTrue("Foreground ink luminance on dark navy poster must be bright white (>190), got $fgLum", fgLum > 190)
        assertTrue("Background luminance must remain dark navy (<70), got $bgLum", bgLum < 70)

        val typo = DesignPreservationEngine.estimateTypography(bmp, whiteRectPdf, 420f, 180f, "VIP PASS")
        assertTrue("Thick 6px stroke glyphs should detect bold weight or appropriate scale", typo.isBold || typo.fontSizePt > 16f)
    }

    @Test
    fun testPosterGradientPreservedDuringStrokeLevelInpaint() {
        val bmp = fixturePosterGradient()
        val page = newPage(400f, 560f)
        val style = DesignPreservationEngine.detectPosterBackgroundStyle(bmp)
        assertEquals("GRADIENT", style.type)
        assertNotNull(style.secondaryColorArgb)

        val scene = runBlocking { VisualUnderstandingEngine.analyzeDocumentScene(page, bmp) }
        val rebuild = VisualUnderstandingEngine.buildEditablePosterLayers(page, bmp, scene, isolateFromBackground = true)
        assertNotNull("Cleaned poster background bitmap should be produced", rebuild.cleanedBackgroundBitmap)

        // Ensure bottom-left corner of cleaned background retains rich purple gradient pixel (not wiped white!)
        val cornerPx = rebuild.cleanedBackgroundBitmap!!.getPixel(12, 540)
        assertTrue("Cleaned gradient bottom should stay vibrant purple/dark rather than flat white", Color.blue(cornerPx) > 100 && Color.red(cornerPx) < 200)
    }

    @Test
    fun testComplexTableExtractionAndInteractiveEditingRoundTrip() {
        val bmp = fixtureComplexTable()
        val observations = listOf(
            TextLineObservation("Quarterly Report", PdfRect(55f, 75f, 220f, 100f), isBold = true),
            TextLineObservation("Status", PdfRect(270f, 75f, 340f, 100f), isBold = true),
            TextLineObservation("Q1", PdfRect(55f, 140f, 100f, 160f)),
            TextLineObservation("120", PdfRect(160f, 140f, 210f, 160f)),
            TextLineObservation("OK", PdfRect(275f, 140f, 315f, 160f))
        )
        val extracted = TableReconstructionEngine.extractTables(
            sourceBitmap = bmp,
            pageIndex = 0,
            pageWidthPt = 400f,
            pageHeightPt = 400f,
            startZIndex = 1,
            observedTextLines = observations
        )
        assertTrue("Should detect structured table grid from bitmap", extracted.isNotEmpty())
        val tbl = extracted.first().tableElement
        assertNotNull(tbl)
        assertTrue("Table should have >= 2 rows and >= 2 cols", tbl!!.rows >= 2 && tbl.cols >= 2)
        assertNotNull("Table should retain originalTableCropBitmap recovery fallback", tbl.originalTableCropBitmap)

        // Merged header cell in row 0 should have colSpan >= 2!
        assertTrue("Merged header at (0,0) should detect colSpan >= 2", (tbl.coveringCellAt(0, 0)?.colSpan ?: 1) >= 2)

        // Interactive table editing: edit cell, insert/delete row, merge right, split cell, export PDF + PNG
        val edited = tbl
            .updateCellText(1, 0, "Updated Q1")
            .insertRow(tbl.rows)
            .insertColumn(tbl.cols)
            .splitCell(0, 0)

        assertEquals(tbl.rows + 1, edited.rows)
        assertEquals(tbl.cols + 1, edited.cols)
        assertEquals("Updated Q1", edited.coveringCellAt(1, 0)?.text)

        val doc = PdfDocumentModel(
            title = "TableTest",
            pages = listOf(
                PdfPageModel(
                    pageIndex = 0,
                    widthPt = 400f,
                    heightPt = 400f,
                    elements = listOf(edited),
                    backgroundConfig = PageBackgroundConfig(colorArgb = 0xFFFFFFFFL)
                )
            )
        )
        val outPdf = File(context.cacheDir, "table_roundtrip_test.pdf")
        PdfExporter.exportWithOptions(context, doc, outPdf, ExportOptions(mode = PdfExportMode.EDITABLE_PDF)).getOrThrow()
        assertTrue("PDF with interactive PdfTableElement must export cleanly", outPdf.exists() && outPdf.length() > 500L)

        val rendered = UniversalExporter.renderPageToBitmap(doc.pages.first(), transparentBackground = false, maxEdgePx = 400)
        assertEquals(400, rendered.width)
    }

    @Test
    fun testVerbatimStampAndSignatureIsolationAndSecondPassRecovery() {
        val bmp = fixtureColoredCertificate()
        val page = newPage(400f, 560f)

        val stamps = VisualObjectExtractors.extractStampAndSealRegions(bmp, 0, 400f, 560f, 1)
        val sigs = VisualObjectExtractors.extractSignatureRegions(bmp, 0, 400f, 560f, 10)
        assertTrue("Red circular seal should be isolated verbatim", stamps.isNotEmpty())
        assertTrue("Cursive ink signature should be isolated verbatim", sigs.isNotEmpty())
        assertEquals(LayerCategory.STAMP, stamps.first().category)
        assertEquals(LayerCategory.SIGNATURE, sigs.first().category)
        assertNotNull(stamps.first().alphaMask)
        assertNotNull(sigs.first().alphaMask)

        // Test 2nd-pass zoomed region re-analysis on the signature region bottom-left
        val sigRegion = PdfRect(45f, 400f, 225f, 490f)
        val pass2 = VisualReconstructionValidator.reanalyzeRegion(
            page = page,
            sourceBitmap = bmp,
            regionPdf = sigRegion,
            existingObjects = emptyList()
        )
        assertTrue("2nd-pass zoomed ROI analysis should recover ink object", pass2.isNotEmpty())
        assertNotNull("2nd-pass object should preserve transparent bitmap cutout", pass2.first().extractedBitmap)
    }

    @Test
    fun testCloudPrivacyDefaultAndConsentGate() {
        val defaultState = PdfEditorUiState()
        assertFalse("Cloud Gemini Vision MUST be disabled by default for strict offline privacy", defaultState.allowCloudGeminiVision)
        assertFalse(defaultState.showCloudConsentDialog)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = PdfEditorViewModel(app)
        vm.createBlankDocument("Consent Check")

        vm.setPageBackgroundColor(0xFFFFFFFFL, applyToAllPages = false)
        assertFalse(vm.uiState.value.allowCloudGeminiVision)
    }
}
