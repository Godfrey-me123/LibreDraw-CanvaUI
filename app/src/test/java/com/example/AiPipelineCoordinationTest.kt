package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.AgentCapability
import com.example.ai.AgentContext
import com.example.ai.AgentResult
import com.example.ai.AiProcessingOrchestrator
import com.example.ai.AiReconstructionAgent
import com.example.ai.RecoveryInfo
import com.example.ai.ReconstructedObject
import com.example.ai.SceneBackgroundJson
import com.example.ai.SceneJsonDocument
import com.example.ai.SceneLayerJson
import com.example.ai.StageStatus
import com.example.ai.TableReconstructionEngine
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfTableCell
import com.example.model.PdfTextElement
import com.example.model.TextAlignment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiPipelineCoordinationTest {

    private fun fakeAgent(
        cap: AgentCapability,
        agentName: String,
        backend: String,
        executionOrder: MutableList<String>,
        onExecute: (AgentContext) -> AgentResult
    ): AiReconstructionAgent = object : AiReconstructionAgent {
        override val name: String = agentName
        override val capability: AgentCapability = cap
        override fun isAvailable(): Boolean = true
        override fun activeBackendDescription(): String = backend
        override suspend fun execute(context: AgentContext): AgentResult {
            executionOrder.add(cap.name)
            return onExecute(context)
        }
    }

    private fun samplePage(): PdfPageModel {
        val nativeText = PdfTextElement(
            id = "native_t1",
            pageIndex = 0,
            bounds = PdfRect(20f, 20f, 200f, 44f),
            text = "Native Header",
            origin = ElementOrigin.NATIVE_PDF
        )
        return PdfPageModel(
            pageIndex = 0,
            widthPt = 600f,
            heightPt = 800f,
            elements = listOf(nativeText)
        )
    }

    @Test
    fun coordinatedPipeline_executesStagesInOrderAndPreservesOrigins() = runBlocking {
        val order = mutableListOf<String>()
        var tableReceivedOcr = false

        val ocrObj = ReconstructedObject(
            id = "ocr_1",
            category = LayerCategory.TEXT,
            pageIndex = 0,
            originalCoords = PdfRect(50f, 100f, 250f, 140f),
            zIndex = 2,
            confidenceScore = 0.94f,
            originalSourceRef = "ocr",
            reconstructedAssetRef = "ocr_1",
            recoveryInfo = RecoveryInfo(0, PdfRect(50f, 100f, 250f, 140f), engineBackendUsed = "PaddleOCR"),
            origin = ElementOrigin.RECONSTRUCTED_OCR,
            label = "Detected Line",
            textContent = "Invoice #1042"
        )
        val photoObj = ReconstructedObject(
            id = "seg_1",
            category = LayerCategory.IMAGES,
            pageIndex = 0,
            originalCoords = PdfRect(300f, 100f, 500f, 300f),
            zIndex = 1,
            confidenceScore = 0.89f,
            originalSourceRef = "sam",
            reconstructedAssetRef = "seg_1",
            recoveryInfo = RecoveryInfo(0, PdfRect(300f, 100f, 500f, 300f), engineBackendUsed = "MobileSAM"),
            origin = ElementOrigin.AI_SEGMENTED,
            label = "Cutout"
        )

        val agents = mapOf(
            AgentCapability.PDF_EXTRACTION to fakeAgent(AgentCapability.PDF_EXTRACTION, "PDF", "PDFBox", order) {
                AgentResult("PDF", AgentCapability.PDF_EXTRACTION, "PDFBox")
            },
            AgentCapability.OCR to fakeAgent(AgentCapability.OCR, "OCR", "PaddleOCR", order) {
                AgentResult("OCR", AgentCapability.OCR, "PaddleOCR", objects = listOf(ocrObj))
            },
            AgentCapability.VECTOR_RECOGNITION to fakeAgent(AgentCapability.VECTOR_RECOGNITION, "Vec", "OnDevice", order) {
                AgentResult("Vec", AgentCapability.VECTOR_RECOGNITION, "OnDevice")
            },
            AgentCapability.TABLE_AND_FORM_RECOGNITION to fakeAgent(AgentCapability.TABLE_AND_FORM_RECOGNITION, "Table", "Grid", order) { ctx ->
                tableReceivedOcr = ctx.existingObjects.any { it.textContent == "Invoice #1042" }
                AgentResult("Table", AgentCapability.TABLE_AND_FORM_RECOGNITION, "Grid")
            },
            AgentCapability.OBJECT_SEGMENTATION to fakeAgent(AgentCapability.OBJECT_SEGMENTATION, "Seg", "MobileSAM", order) {
                AgentResult("Seg", AgentCapability.OBJECT_SEGMENTATION, "MobileSAM", objects = listOf(photoObj))
            },
            AgentCapability.OBJECT_CLASSIFICATION to fakeAgent(AgentCapability.OBJECT_CLASSIFICATION, "Classify", "Semantic", order) { ctx ->
                AgentResult("Classify", AgentCapability.OBJECT_CLASSIFICATION, "Semantic", objects = ctx.existingObjects)
            },
            AgentCapability.LAYOUT_RECONSTRUCTION to fakeAgent(AgentCapability.LAYOUT_RECONSTRUCTION, "Layout", "Spatial", order) { ctx ->
                AgentResult("Layout", AgentCapability.LAYOUT_RECONSTRUCTION, "Spatial", objects = ctx.existingObjects)
            },
            AgentCapability.QUALITY_ASSURANCE to fakeAgent(AgentCapability.QUALITY_ASSURANCE, "QA", "Diff", order) {
                AgentResult("QA", AgentCapability.QUALITY_ASSURANCE, "Diff")
            }
        )

        val sceneDoc = SceneJsonDocument(
            pageWidthPt = 600f,
            pageHeightPt = 800f,
            background = SceneBackgroundJson(),
            layers = listOf(
                // Overlaps OCR object with DIFFERENT text — Gemini must NOT overwrite OCR text!
                SceneLayerJson(
                    role = "HEADLINE_TEXT",
                    label = "Invoice Title",
                    text = "WRONG GEMINI TEXT",
                    xNorm = 50f / 600f,
                    yNorm = 100f / 800f,
                    wNorm = 200f / 600f,
                    hNorm = 40f / 800f
                ),
                // Overlaps segmented object — Gemini SHOULD enrich its semantic category/label
                SceneLayerJson(
                    role = "PERSON",
                    label = "Portrait Subject",
                    xNorm = 300f / 600f,
                    yNorm = 100f / 800f,
                    wNorm = 200f / 600f,
                    hNorm = 200f / 800f
                )
            )
        )

        val orchestrator = AiProcessingOrchestrator(agents)
        val bmp = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888)
        val res = orchestrator.runCoordinatedReconstruction(
            page = samplePage(),
            sourceBitmap = bmp,
            enableSemanticScene = true,
            inpaintBackground = false,
            sceneAnalyzer = { _, _, _ -> Result.success(sceneDoc) }
        )

        assertFalse(res.cancelled)
        assertFalse(res.partialResult)
        assertEquals(1, res.nativePreservedCount)
        assertEquals("PaddleOCR", res.ocrBackendUsed)
        assertEquals(1, res.ocrObjectCount)
        assertTrue("Table stage must receive observed OCR lines", tableReceivedOcr)
        assertEquals(
            listOf(
                "PDF_EXTRACTION",
                "OCR",
                "VECTOR_RECOGNITION",
                "TABLE_AND_FORM_RECOGNITION",
                "OBJECT_SEGMENTATION",
                "OBJECT_CLASSIFICATION",
                "LAYOUT_RECONSTRUCTION",
                "QUALITY_ASSURANCE"
            ),
            order
        )

        val matchedOcr = res.unifiedObjects.first { it.id == "ocr_1" }
        assertEquals("Invoice #1042", matchedOcr.textContent)
        assertEquals(ElementOrigin.RECONSTRUCTED_OCR, matchedOcr.origin)
        assertEquals(LayerCategory.TEXT, matchedOcr.category)
        assertEquals("Invoice Title", matchedOcr.label)

        val matchedSeg = res.unifiedObjects.first { it.id == "seg_1" }
        assertEquals(LayerCategory.PERSON, matchedSeg.category)
        assertEquals("Portrait Subject", matchedSeg.label)
        assertEquals(ElementOrigin.AI_SEGMENTED, matchedSeg.origin)
        assertTrue(res.originCounts[ElementOrigin.RECONSTRUCTED_OCR] == 1)
        assertTrue(res.originCounts[ElementOrigin.AI_SEGMENTED] == 1)
    }

    @Test
    fun coordinatedPipeline_handlesStageFailureWithPartialResults() = runBlocking {
        val order = mutableListOf<String>()
        val ocrObj = ReconstructedObject(
            id = "ocr_keep",
            category = LayerCategory.TEXT,
            pageIndex = 0,
            originalCoords = PdfRect(10f, 10f, 120f, 30f),
            zIndex = 1,
            confidenceScore = 0.90f,
            originalSourceRef = "ocr",
            reconstructedAssetRef = "ocr_keep",
            recoveryInfo = RecoveryInfo(0, PdfRect(10f, 10f, 120f, 30f)),
            origin = ElementOrigin.RECONSTRUCTED_OCR,
            textContent = "Kept text"
        )
        val agents = mapOf(
            AgentCapability.OCR to fakeAgent(AgentCapability.OCR, "OCR", "ML Kit", order) {
                AgentResult("OCR", AgentCapability.OCR, "ML Kit", objects = listOf(ocrObj))
            },
            AgentCapability.OBJECT_SEGMENTATION to fakeAgent(AgentCapability.OBJECT_SEGMENTATION, "Seg", "SAM", order) {
                throw IllegalStateException("Decoder crashed")
            }
        )
        val orchestrator = AiProcessingOrchestrator(agents)
        val bmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        val res = orchestrator.runCoordinatedReconstruction(
            page = samplePage(),
            sourceBitmap = bmp,
            enableSemanticScene = true,
            sceneAnalyzer = { _, _, _ -> Result.failure(RuntimeException("Offline")) }
        )

        assertFalse(res.cancelled)
        assertTrue(res.partialResult)
        assertTrue(res.needsUserReview)
        assertEquals(1, res.unifiedObjects.size)
        assertEquals("Kept text", res.unifiedObjects.first().textContent)
        assertEquals(StageStatus.FAILED, res.stageRecords.first { it.stageName == "Semantic Scene Analysis" }.status)
        assertEquals(StageStatus.FAILED, res.stageRecords.first { it.stageName == "Object Segmentation" }.status)
        assertEquals(StageStatus.SUCCEEDED, res.stageRecords.first { it.stageName == "OCR Geometry & Text" }.status)
    }

    @Test
    fun coordinatedPipeline_handlesCancellationCleanly() = runBlocking {
        val order = mutableListOf<String>()
        val agents = mapOf(
            AgentCapability.OCR to fakeAgent(AgentCapability.OCR, "OCR", "ML Kit", order) {
                throw CancellationException("User switched page")
            }
        )
        val orchestrator = AiProcessingOrchestrator(agents)
        val res = orchestrator.runCoordinatedReconstruction(
            page = samplePage(),
            sourceBitmap = null,
            enableSemanticScene = false
        )

        assertTrue(res.cancelled)
        assertTrue(res.partialResult)
        assertTrue(res.needsUserReview)
        assertTrue(res.stageRecords.any { it.status == StageStatus.CANCELLED })
        assertFalse(orchestrator.state.value.isRunning)
    }

    @Test
    fun tableReconstruction_alignmentHeuristicsAndConfidenceScoring() {
        assertTrue(TableReconstructionEngine.isNumericCellValue("$1,250.00"))
        assertTrue(TableReconstructionEngine.isNumericCellValue("42.5%"))
        assertTrue(TableReconstructionEngine.isNumericCellValue("-199"))
        assertFalse(TableReconstructionEngine.isNumericCellValue("Description"))

        val cellPdf = PdfRect(100f, 100f, 220f, 124f)
        val rightNumeric = com.example.ai.TextLineObservation("$99.00", PdfRect(175f, 104f, 212f, 118f))
        assertEquals(
            TextAlignment.RIGHT,
            TableReconstructionEngine.resolveCellAlignment("$99.00", listOf(rightNumeric), cellPdf)
        )
        val centeredHeader = com.example.ai.TextLineObservation("TOTAL", PdfRect(140f, 104f, 180f, 118f))
        assertEquals(
            TextAlignment.CENTER,
            TableReconstructionEngine.resolveCellAlignment("TOTAL", listOf(centeredHeader), cellPdf)
        )
        val leftText = com.example.ai.TextLineObservation("Widget A", PdfRect(104f, 104f, 155f, 118f))
        assertEquals(
            TextAlignment.LEFT,
            TableReconstructionEngine.resolveCellAlignment("Widget A", listOf(leftText), cellPdf)
        )

        val validCells = listOf(
            PdfTableCell(row = 0, col = 0, colSpan = 2),
            PdfTableCell(row = 1, col = 0),
            PdfTableCell(row = 1, col = 1)
        )
        val goodConf = TableReconstructionEngine.computeTableConfidence(2, 2, validCells, hasBorderContrast = true, outerWidthPt = 200f, outerHeightPt = 80f)
        assertTrue("Expected good confidence for valid bordered table, got $goodConf", goodConf >= 0.72f)

        val badCells = listOf(PdfTableCell(row = 0, col = 0, colSpan = 1)) // gap in 2x2 coverage
        val poorConf = TableReconstructionEngine.computeTableConfidence(2, 2, badCells, hasBorderContrast = false, outerWidthPt = 40f, outerHeightPt = 24f)
        assertTrue("Expected low confidence for broken/unbordered table, got $poorConf", poorConf < 0.55f)
    }

    @Test
    fun tableReconstruction_extractsBorderedGridWithHeaderFillAndRowMajorOrder() {
        val w = 240
        val h = 120
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val px = IntArray(w * h) { Color.WHITE }

        // Draw shaded header band (rows 10..45, cols 20..220)
        for (y in 12..44) {
            for (x in 22..218) {
                px[y * w + x] = Color.rgb(210, 224, 240)
            }
        }
        // Horizontal dark border lines at y = 10, 45, 80, 110
        for (ly in listOf(10, 45, 80, 110)) {
            for (dy in 0..1) {
                for (x in 20..220) {
                    px[(ly + dy) * w + x] = Color.BLACK
                }
            }
        }
        // Vertical dark border lines at x = 20, 120, 220
        for (lx in listOf(20, 120, 220)) {
            for (dx in 0..1) {
                for (y in 10..111) {
                    px[y * w + (lx + dx)] = Color.BLACK
                }
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)

        val textObs = listOf(
            com.example.ai.TextLineObservation("Item", PdfRect(40f, 20f, 80f, 36f), isBold = true),
            com.example.ai.TextLineObservation("Price", PdfRect(150f, 20f, 190f, 36f), isBold = true),
            com.example.ai.TextLineObservation("Book", PdfRect(28f, 55f, 70f, 70f)),
            com.example.ai.TextLineObservation("$24.00", PdfRect(175f, 55f, 212f, 70f))
        )
        val extracted = TableReconstructionEngine.extractTables(
            sourceBitmap = bmp,
            pageIndex = 0,
            pageWidthPt = 240f,
            pageHeightPt = 120f,
            startZIndex = 1,
            observedTextLines = textObs
        )
        assertTrue("Expected at least 1 reconstructed table", extracted.isNotEmpty())
        val tbl = extracted.first().tableElement
        assertNotNull(tbl)
        assertNotNull("Original table crop fallback must be preserved", tbl!!.originalTableCropBitmap)
        // Header cells should detect non-white tint fill
        val headerCell = tbl.cells.firstOrNull { it.row == 0 && it.col == 0 }
        assertNotNull(headerCell?.fillColorArgb)
        // Verify row-major cell reading order
        for (i in 0 until tbl.cells.size - 1) {
            val a = tbl.cells[i]
            val b = tbl.cells[i + 1]
            assertTrue(a.row < b.row || (a.row == b.row && a.col <= b.col))
        }
        // Check bound OCR text
        assertTrue(tbl.cells.any { it.text.contains("Item") })
        assertTrue(tbl.cells.any { it.text.contains("$24.00") && it.alignment == TextAlignment.RIGHT })
    }
}
