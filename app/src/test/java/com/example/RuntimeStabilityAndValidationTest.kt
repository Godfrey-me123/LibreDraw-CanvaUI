package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ModelLifecycleStatus
import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.ai.OnnxModelStatus
import com.example.ai.PaddleOcrEngine
import com.example.diagnostics.CrashDiagnostics
import com.example.pdf.PdfParser
import com.example.ui.components.AiProvidersDialog
import com.example.viewmodel.PdfEditorViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RuntimeStabilityAndValidationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var tempDir: File
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempDir = Files.createTempDirectory("libredraw_stability_test").toFile()
        OnnxModelManager.setModelsDirectoryForTest(tempDir)
    }

    @After
    fun tearDown() {
        OnnxModelManager.releaseSessionIfIdle()
        OnnxModelManager.setModelsDirectoryForTest(null)
        tempDir.deleteRecursively()
    }

    @Test
    fun crashDiagnostics_recordsFatalReportAndCleansStaleTempFiles() {
        CrashDiagnostics.install(app)
        CrashDiagnostics.recordFatalException(
            Thread.currentThread(),
            OutOfMemoryError("Simulated heap pressure during PDF decode")
        )
        val reports = CrashDiagnostics.listCrashReports()
        assertTrue("Expected at least one persisted crash report", reports.isNotEmpty())
        val content = reports.first().readText(Charsets.UTF_8)
        assertTrue(content.contains("OutOfMemoryError"))
        assertTrue(content.contains("memory=java="))
        assertTrue(content.contains("activeModel="))

        // Create stale and fresh temp artifacts under filesDir/ai_models
        val aiModels = File(app.filesDir, "ai_models").apply { mkdirs() }
        val staleImporting = File(aiModels, "lama_inpaint.onnx.importing").apply {
            writeBytes(ByteArray(32))
            setLastModified(System.currentTimeMillis() - 120_000L)
        }
        val staleDownloading = File(aiModels, "paddleocr_rec.onnx.downloading").apply {
            writeBytes(ByteArray(32))
            setLastModified(System.currentTimeMillis() - 120_000L)
        }
        val staleZipDir = File(aiModels, "zip_extract_old").apply {
            mkdirs()
            File(this, "part.onnx").writeBytes(ByteArray(16))
            setLastModified(System.currentTimeMillis() - 120_000L)
        }
        val freshDownloading = File(aiModels, "active.onnx.downloading").apply {
            writeBytes(ByteArray(32))
            setLastModified(System.currentTimeMillis())
        }

        CrashDiagnostics.clearTemporaryFiles(app)

        assertFalse("Stale .importing should be deleted", staleImporting.exists())
        assertFalse("Stale .downloading should be deleted", staleDownloading.exists())
        assertFalse("Stale zip_extract_* should be deleted", staleZipDir.exists())
        assertTrue("Fresh in-progress .downloading must be preserved", freshDownloading.exists())
        freshDownloading.delete()
    }

    @Test
    fun pdfParser_downsampleBitmapIfNeeded_capsLargeImagesAndPreservesAspect() {
        assertNull(PdfParser.downsampleBitmapIfNeeded(null))

        val small = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val same = PdfParser.downsampleBitmapIfNeeded(small, maxEdgePx = 2048)
        assertSame("Small bitmap should not be reallocated", small, same)

        val large = Bitmap.createBitmap(4096, 2048, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val scaled = PdfParser.downsampleBitmapIfNeeded(large, maxEdgePx = 2048)
        assertNotNull(scaled)
        assertEquals(2048, scaled!!.width)
        assertEquals(1024, scaled.height)
    }

    @Test
    fun onnxModelManager_strictValidationRejectsGarbageAndTracksFailureStates() {
        // 1. Missing model
        val missingStatus = OnnxModelManager.getAllModelStatuses().first { it.slot == OnnxModelSlot.LAMA_INPAINT }
        assertEquals(ModelLifecycleStatus.MISSING, missingStatus.lifecycleStatus)
        assertFalse(OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT))

        // 2. HTML error page masquerading as .onnx
        val lamaFile = OnnxModelManager.getModelFile(OnnxModelSlot.LAMA_INPAINT)
        lamaFile.parentFile?.mkdirs()
        lamaFile.writeText("<!DOCTYPE html><html><body>404 Not Found" + "x".repeat(2048) + "</body></html>")
        assertFalse(OnnxModelManager.looksLikeValidBinaryModelFile(lamaFile))
        val badStatus = OnnxModelManager.getAllModelStatuses().first { it.slot == OnnxModelSlot.LAMA_INPAINT }
        assertEquals(ModelLifecycleStatus.FILE_VALIDATION_FAILED, badStatus.lifecycleStatus)
        assertFalse(OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT))

        // 3. Binary file without passing smoke test is NEVER marked READY
        val binary = ByteArray(2048) { ((it * 17) and 0xFF).toByte() }
        binary[0] = 0x08
        binary[1] = 0x07
        lamaFile.writeBytes(binary)
        assertTrue(OnnxModelManager.looksLikeValidBinaryModelFile(lamaFile))
        assertFalse("File existence alone must never mark model ready", OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT))
        val importedOrFallback = OnnxModelManager.getAllModelStatuses().first { it.slot == OnnxModelSlot.LAMA_INPAINT }
        assertTrue(importedOrFallback.lifecycleStatus != ModelLifecycleStatus.READY)

        // 4. Explicit inference failure transitions to INFERENCE_FAILED and clears cleanly
        OnnxModelManager.recordInferenceFailure(OnnxModelSlot.LAMA_INPAINT, "Tensor shape mismatch")
        val failedStatus = OnnxModelManager.getAllModelStatuses().first { it.slot == OnnxModelSlot.LAMA_INPAINT }
        assertEquals(ModelLifecycleStatus.INFERENCE_FAILED, failedStatus.lifecycleStatus)
        assertTrue(failedStatus.statusSummary.contains("Tensor shape mismatch"))
        assertFalse(OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT))

        OnnxModelManager.clearInferenceFailure(OnnxModelSlot.LAMA_INPAINT)
        val clearedStatus = OnnxModelManager.getAllModelStatuses().first { it.slot == OnnxModelSlot.LAMA_INPAINT }
        assertTrue(clearedStatus.lifecycleStatus != ModelLifecycleStatus.INFERENCE_FAILED)

        // 5. Session refcounting stays safe and idempotent
        assertEquals(0, OnnxModelManager.activeSessionRefCount())
        OnnxModelManager.releaseSessionIfIdle()
        OnnxModelManager.releaseSessionIfIdle()
        assertEquals(0, OnnxModelManager.activeSessionRefCount())
    }

    @Test
    fun paddleOcrDictionaryValidation_enforcesFormatAndTokenCount() {
        // Missing dictionary
        assertFalse(OnnxModelManager.validatePaddleOcrDictionary().valid)

        val dictFile = OnnxModelManager.getPaddleOcrDictionaryFile()
        dictFile.parentFile?.mkdirs()

        // Empty file
        dictFile.writeText("")
        assertFalse(OnnxModelManager.validatePaddleOcrDictionary().valid)

        // Binary null bytes
        dictFile.writeBytes(byteArrayOf('a'.code.toByte(), 0, 'b'.code.toByte()))
        assertFalse(OnnxModelManager.validatePaddleOcrDictionary().valid)

        // Too few tokens
        dictFile.writeText("a\nb\nc\n")
        val tooFew = OnnxModelManager.validatePaddleOcrDictionary()
        assertFalse(tooFew.valid)
        assertEquals(3, tooFew.entryCount)

        // Invalid prose / long non-character lines
        dictFile.writeText((1..20).joinToString("\n") { "this_is_not_a_single_ocr_token_line_$it" })
        assertFalse(OnnxModelManager.validatePaddleOcrDictionary().valid)

        // Valid character dictionary
        val validChars = ('0'..'9').toList() + ('A'..'Z').toList()
        dictFile.writeText(validChars.joinToString("\n"))
        val ok = OnnxModelManager.validatePaddleOcrDictionary()
        assertTrue("Expected valid dictionary, got: ${ok.error}", ok.valid)
        assertEquals(validChars.size, ok.entryCount)
        assertTrue(OnnxModelManager.hasPaddleOcrDictionary())
        assertTrue(OnnxModelManager.loadPaddleOcrDictionary().contains("A"))
    }

    @Test
    fun mobileSamPairResolver_neverGuessesFromFileSizeAlone() {
        val a = File(tempDir, "model_a.onnx").apply { writeBytes(ByteArray(40_000) { 1 }) }
        val b = File(tempDir, "model_b.onnx").apply { writeBytes(ByteArray(16_000) { 2 }) }
        val res = OnnxModelManager.resolveMobileSamPairRoles(listOf(a, b), manifestJson = null, tensorRoleResolver = null)
        assertTrue("Ambiguous SAM files must fail instead of guessing by size", res.isFailure)

        val named = OnnxModelManager.resolveMobileSamPairRoles(
            listOf(a, b),
            manifestJson = """{"encoder":"model_a.onnx","decoder":"model_b.onnx"}"""
        )
        assertTrue(named.isSuccess)
        assertEquals(a, named.getOrThrow().first)
        assertEquals(b, named.getOrThrow().second)
    }

    @Test
    fun viewModel_lifecycleCleanupAndMissingValidationStayStable() {
        val vm = PdfEditorViewModel(app)
        vm.validateOnnxModel(OnnxModelSlot.LAMA_INPAINT)
        vm.closeDocument()
        assertNull(vm.uiState.value.document)
        assertEquals(0, OnnxModelManager.activeSessionRefCount())

        // Invoke protected onCleared() to confirm cancellation & cache cleanup never throw
        val onClearedMethod = vm.javaClass.getDeclaredMethod("onCleared")
        onClearedMethod.isAccessible = true
        onClearedMethod.invoke(vm)
        assertEquals(0, OnnxModelManager.activeSessionRefCount())
    }

    @Test
    fun aiProvidersDialog_showsValidationControlsAndOmitsOllamaAndComfyUi() {
        val statuses = listOf(
            OnnxModelStatus(
                slot = OnnxModelSlot.PADDLE_OCR_DET,
                installed = true,
                fileSizeBytes = 5_000_000L,
                runtimeAvailable = true,
                filePath = "/tmp/det.onnx",
                statusSummary = "File validation failed — corrupted or invalid file",
                lifecycleStatus = ModelLifecycleStatus.FILE_VALIDATION_FAILED
            ),
            OnnxModelStatus(
                slot = OnnxModelSlot.PADDLE_OCR_REC,
                installed = true,
                fileSizeBytes = 12_000_000L,
                runtimeAvailable = true,
                filePath = "/tmp/rec.onnx",
                statusSummary = "Missing dictionary (${PaddleOcrEngine.DICT_FILENAME})",
                lifecycleStatus = ModelLifecycleStatus.DOWNLOADED
            ),
            OnnxModelStatus(
                slot = OnnxModelSlot.MOBILE_SAM_ENCODER,
                installed = false,
                fileSizeBytes = 0L,
                runtimeAvailable = true,
                filePath = "/tmp/sam_enc.onnx",
                statusSummary = "Missing — using OpenCV GrabCut / Contour Matting",
                lifecycleStatus = ModelLifecycleStatus.MISSING
            ),
            OnnxModelStatus(
                slot = OnnxModelSlot.LAMA_INPAINT,
                installed = true,
                fileSizeBytes = 198_000_000L,
                runtimeAvailable = true,
                filePath = "/tmp/lama.onnx",
                statusSummary = "Inference failed: shape mismatch",
                lifecycleStatus = ModelLifecycleStatus.INFERENCE_FAILED
            )
        )

        composeRule.setContent {
            MaterialTheme {
                AiProvidersDialog(
                    onnxStatuses = statuses,
                    providers = emptyList(),
                    onImportPaddleDict = {},
                    onValidateOnnxModel = {},
                    onSaveProvider = {},
                    onProbeProvider = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("File validation failed").assertIsDisplayed()
        composeRule.onNodeWithText("Missing dictionary").assertExists()
        composeRule.onNodeWithText("Missing").assertExists()
        composeRule.onNodeWithText("Inference failed").assertExists()
        composeRule.onNodeWithTag("btn_import_paddle_dict").assertExists()
        composeRule.onNodeWithTag("btn_validate_onnx_${OnnxModelSlot.LAMA_INPAINT.id}").assertExists()

        // Ensure unwanted LAN provider copy is gone from the dialog
        assertTrue(
            "Dialog must not mention Ollama",
            composeRule.onAllNodesWithText("Ollama", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "Dialog must not mention ComfyUI",
            composeRule.onAllNodesWithText("ComfyUI", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithText("Gemini", substring = true).assertExists()
    }
}
