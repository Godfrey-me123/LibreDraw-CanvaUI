package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.AgentContext
import com.example.ai.ModelLifecycleStatus
import com.example.ai.OcrAgent
import com.example.ai.OcrMode
import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.ai.PaddleOcrBox
import com.example.ai.PaddleOcrEngine
import com.example.ai.PaddleOcrLine
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PaddleOcrEngineTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("paddle_ocr_test").toFile()
        OnnxModelManager.setModelsDirectoryForTest(tempDir)
    }

    @After
    fun tearDown() {
        OnnxModelManager.releaseActiveSession()
        OnnxModelManager.setModelsDirectoryForTest(null)
        tempDir.deleteRecursively()
    }

    @Test
    fun detPreprocess_preservesAspectRatioAndMultiplesOf32() {
        val bmp = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)

        val (tensor, info) = PaddleOcrEngine.prepareDetTensor(bmp, maxSideLen = 960)
        assertEquals(0, info.resizedWidth % 32)
        assertEquals(0, info.resizedHeight % 32)
        assertEquals(960, info.resizedWidth)
        assertEquals(640, info.resizedHeight)
        assertEquals(3 * info.resizedWidth * info.resizedHeight, tensor.size)
        // White pixel R normalized: (1.0 - 0.485) / 0.229 ≈ 2.2489
        assertEquals((1f - 0.485f) / 0.229f, tensor[0], 1e-3f)
    }

    @Test
    fun dbNetDecode_extractsBoxesFiltersNoiseAndMapsCoords() {
        val info = PaddleOcrEngine.computeDetDimensions(400, 200, maxSideLen = 400)
        val w = 64
        val h = 32
        val map = FloatArray(w * h) { 0.05f }

        // High-confidence horizontal text box
        for (y in 4..8) {
            for (x in 6..26) {
                map[y * w + x] = 0.92f
            }
        }
        // Low-confidence noise blob (must be rejected)
        for (y in 20..22) {
            for (x in 40..44) {
                map[y * w + x] = 0.35f
            }
        }

        val boxes = PaddleOcrEngine.decodeDbNetProbabilityMap(
            probMap = map,
            mapW = w,
            mapH = h,
            info = info,
            pixelThreshold = 0.3f,
            boxScoreThreshold = 0.5f,
            unclipRatio = 1.5f
        )
        assertEquals(1, boxes.size)
        val box = boxes.first()
        assertTrue(box.confidence > 0.85f)
        assertFalse(box.rotated90)
        assertTrue(box.leftPx < 60 && box.rightPx > 150)
        assertTrue(box.topPx < 40 && box.bottomPx > 45)

        // Empty map returns empty list
        val empty = PaddleOcrEngine.decodeDbNetProbabilityMap(FloatArray(w * h), w, h, info)
        assertTrue(empty.isEmpty())
    }

    @Test
    fun cropAndOrient_rotatesVerticalBoxAndPrepsRecTensor() {
        val src = Bitmap.createBitmap(120, 200, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(128, 128, 128))
        val verticalBox = PaddleOcrBox(leftPx = 20, topPx = 10, rightPx = 40, bottomPx = 110, confidence = 0.9f, rotated90 = true)
        val crop = PaddleOcrEngine.cropAndOrientTextLine(src, verticalBox, paddingPx = 0)
        // Rotated 90° so width > height
        assertTrue(crop.width > crop.height)

        val (recTensor, recH, recW) = PaddleOcrEngine.prepareRecTensor(crop, recHeight = 48)
        assertEquals(48, recH)
        assertTrue(recW >= 48)
        assertEquals(3 * recH * recW, recTensor.size)
    }

    @Test
    fun ctcGreedyDecode_collapsesDuplicatesSkipsBlanksAndScoresConfidence() {
        val dict = listOf("H", "E", "L", "O", " ")
        // Vocab = blank(0), H(1), E(2), L(3), O(4), ' '(5)
        val vocab = 6
        val steps = 8
        val seq = intArrayOf(0, 1, 1, 2, 3, 0, 3, 4) // -> "HELLO"
        val logits = FloatArray(steps * vocab) { -5f }
        for (t in 0 until steps) {
            logits[t * vocab + seq[t]] = 6f
        }
        val (text, conf) = PaddleOcrEngine.decodeCtcGreedy(logits, steps, vocab, dict)
        assertEquals("HELLO", text)
        assertTrue("Expected high softmax confidence, got $conf", conf > 0.95f)

        // All blank sequence produces empty text and 0 confidence
        val blankLogits = FloatArray(steps * vocab) { -5f }
        for (t in 0 until steps) blankLogits[t * vocab] = 5f
        val (emptyText, emptyConf) = PaddleOcrEngine.decodeCtcGreedy(blankLogits, steps, vocab, dict)
        assertEquals("", emptyText)
        assertEquals(0f, emptyConf, 1e-5f)
    }

    @Test
    fun columnAwareReadingOrder_readsHeaderThenLeftColumnThenRightColumnThenFooter() {
        val lines = listOf(
            PaddleOcrLine("Right 2", 0.9f, PaddleOcrBox(0, 0, 10, 10, 0.9f), PdfRect(330f, 160f, 520f, 178f)),
            PaddleOcrLine("Left 2", 0.9f, PaddleOcrBox(0, 0, 10, 10, 0.9f), PdfRect(40f, 160f, 220f, 178f)),
            PaddleOcrLine("Header", 0.9f, PaddleOcrBox(0, 0, 10, 10, 0.9f), PdfRect(40f, 20f, 550f, 44f)),
            PaddleOcrLine("Right 1", 0.9f, PaddleOcrBox(0, 0, 10, 10, 0.9f), PdfRect(330f, 100f, 520f, 118f)),
            PaddleOcrLine("Left 1", 0.9f, PaddleOcrBox(0, 0, 10, 10, 0.9f), PdfRect(40f, 100f, 220f, 118f)),
            PaddleOcrLine("Footer", 0.9f, PaddleOcrBox(0, 0, 10, 10, 0.9f), PdfRect(40f, 700f, 550f, 720f))
        )
        val ordered = PaddleOcrEngine.sortColumnAwareReadingOrder(lines, pageWidthPt = 600f)
        assertEquals(
            listOf("Header", "Left 1", "Left 2", "Right 1", "Right 2", "Footer"),
            ordered.map { it.text }
        )
    }

    @Test
    fun mapBoxToPagePoints_scalesAccurately() {
        val box = PaddleOcrBox(leftPx = 100, topPx = 200, rightPx = 300, bottomPx = 260, confidence = 0.88f)
        val pdf = PaddleOcrEngine.mapBoxToPagePoints(box, imageWidthPx = 1000, imageHeightPx = 1000, pageWidthPt = 600f, pageHeightPt = 800f)
        assertEquals(60f, pdf.left, 1e-3f)
        assertEquals(160f, pdf.top, 1e-3f)
        assertEquals(180f, pdf.right, 1e-3f)
        assertEquals(208f, pdf.bottom, 1e-3f)
    }

    @Test
    fun separateDirectoriesAndMissingDictionary_neverMarkReadyAndOcrAgentStaysHonest() = runBlocking {
        val detFile = OnnxModelManager.getModelFile(OnnxModelSlot.PADDLE_OCR_DET)
        val recFile = OnnxModelManager.getModelFile(OnnxModelSlot.PADDLE_OCR_REC)
        assertNotEquals(detFile.parentFile?.absolutePath, recFile.parentFile?.absolutePath)

        detFile.parentFile?.mkdirs()
        recFile.parentFile?.mkdirs()
        detFile.writeBytes(ByteArray(2048) { 1 })
        recFile.writeBytes(ByteArray(2048) { 2 })

        // Without dictionary, rec status MUST be DOWNLOADED (never READY)
        val statuses = OnnxModelManager.getAllModelStatuses()
        val recStatus = statuses.first { it.slot == OnnxModelSlot.PADDLE_OCR_REC }
        assertEquals(ModelLifecycleStatus.DOWNLOADED, recStatus.lifecycleStatus)
        assertTrue(recStatus.statusSummary.contains("dictionary", ignoreCase = true))
        assertFalse(OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_REC))

        // OcrAgent in ADVANCED_PADDLE mode must honestly report fallback instead of pretending PaddleOCR ran
        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 200f,
            heightPt = 100f,
            pageBackgroundBitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        )
        val agent = OcrAgent(ocrMode = OcrMode.ADVANCED_PADDLE)
        val res = agent.execute(AgentContext(page = page, sourceBitmap = page.pageBackgroundBitmap))
        assertFalse("Must never falsely claim PaddleOCR ran without ready weights/runtime", res.backendUsed.equals("PaddleOCR ONNX", ignoreCase = true))
        assertTrue(res.warnings.any { it.contains("dictionary", ignoreCase = true) || it.contains("fallback", ignoreCase = true) })
    }
}
