package com.example

import android.app.Application
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiModelPackageManager
import com.example.ai.AiPackageFileEntry
import com.example.ai.AiPackageInstallReport
import com.example.ai.AiPackageManifest
import com.example.ai.ModelLifecycleStatus
import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.ai.PaddleOcrEngine
import com.example.ai.RemotePackageDownloadProgress
import com.example.ui.components.AiProvidersDialog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiModelPackageManagerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempDir = Files.createTempDirectory("libredraw_pkg_mgr_test").toFile()
        OnnxModelManager.setModelsDirectoryForTest(tempDir)
    }

    @After
    fun tearDown() {
        OnnxModelManager.releaseSessionIfIdle()
        OnnxModelManager.setModelsDirectoryForTest(null)
        tempDir.deleteRecursively()
    }

    private fun validBinaryModel(seed: Int): ByteArray {
        val bytes = ByteArray(2048) { ((it * 31 + seed) and 0xFF).toByte() }
        bytes[0] = 0x08
        bytes[1] = 0x07
        return bytes
    }

    private fun validDictText(): String =
        (('0'..'9').toList() + ('A'..'Z').toList()).joinToString("\n")

    @Test
    fun dependencyInventory_coversAllFiveSlotsWithExactAssets() {
        for (slot in OnnxModelSlot.entries) {
            val specs = AiModelPackageManager.specsForSlot(slot)
            assertTrue("Slot ${slot.id} must declare required ONNX spec", specs.any { it.required && it.canonicalFileName == slot.fileName })
            assertTrue("Slot ${slot.id} must declare optional config spec", specs.any { !it.required && it.canonicalFileName.contains("config") })
        }
        val recSpecs = AiModelPackageManager.specsForSlot(OnnxModelSlot.PADDLE_OCR_REC)
        assertTrue(recSpecs.any { it.required && it.canonicalFileName == PaddleOcrEngine.DICT_FILENAME })
    }

    @Test
    fun manifestParser_validatesSchemaAndRejectsUnsafeOrDuplicateEntries() {
        val validJson = """
            {
              "schemaVersion": 1,
              "packageId": "libredraw-core",
              "packageVersion": "1.2.0",
              "license": "Apache-2.0",
              "files": [
                {
                  "slotId": "paddleocr_det",
                  "kind": "onnx",
                  "fileName": "paddleocr_det.onnx",
                  "sizeBytes": 2048,
                  "sha256": "${"a".repeat(64)}",
                  "inputs": [{"name": "x", "dtype": "float32", "shape": [1,3,-1,-1]}],
                  "outputs": [{"name": "sigmoid_0.tmp_0", "dtype": "float32", "shape": [1,1,-1,-1]}]
                }
              ]
            }
        """.trimIndent()
        assertTrue(AiModelPackageManager.parsePackageManifest(validJson).isSuccess)

        val traversal = validJson.replace("paddleocr_det.onnx", "../evil.onnx")
        assertTrue(AiModelPackageManager.parsePackageManifest(traversal).isFailure)

        val badSha = validJson.replace("a".repeat(64), "not-a-sha")
        assertTrue(AiModelPackageManager.parsePackageManifest(badSha).isFailure)

        val unknownSlot = validJson.replace("paddleocr_det", "ollama_magic")
        assertTrue(AiModelPackageManager.parsePackageManifest(unknownSlot).isFailure)

        val dupJson = """
            {"packageId":"p","files":[
              {"slotId":"lama_inpaint","kind":"onnx","fileName":"a.onnx"},
              {"slotId":"lama_inpaint","kind":"onnx","fileName":"b.onnx"}
            ]}
        """.trimIndent()
        assertTrue(AiModelPackageManager.parsePackageManifest(dupJson).isFailure)
    }

    @Test
    fun configValidation_andSecureHttpsUrlChecks_workStrictly() {
        val yaml = File(tempDir, "det_config.yaml").apply { writeText("max_side_len: 960\ndb_thresh: 0.3\n") }
        assertTrue(AiModelPackageManager.validateConfigFile(yaml).isSuccess)

        val json = File(tempDir, "sam_config.json").apply { writeText("""{"input_size": 1024}""") }
        assertTrue(AiModelPackageManager.validateConfigFile(json).isSuccess)

        val badYaml = File(tempDir, "bad.yaml").apply { writeText("just plain text without pairs") }
        assertTrue(AiModelPackageManager.validateConfigFile(badYaml).isFailure)

        val binCfg = File(tempDir, "bin.yaml").apply { writeBytes(byteArrayOf('a'.code.toByte(), 0, 'b'.code.toByte())) }
        assertTrue(AiModelPackageManager.validateConfigFile(binCfg).isFailure)

        assertNotNull(AiModelPackageManager.validateSecureRemoteUrl("http://example.org/manifest.json"))
        assertNotNull(AiModelPackageManager.validateSecureRemoteUrl("https://127.0.0.1/manifest.json"))
        assertNotNull(AiModelPackageManager.validateSecureRemoteUrl("https://localhost/manifest.json"))
        assertNotNull(AiModelPackageManager.validateSecureRemoteUrl("https://169.254.169.254/latest"))
        assertNotNull(AiModelPackageManager.validateSecureRemoteUrl("https://192.168.1.50/manifest.json"))
        assertEquals(null, AiModelPackageManager.validateSecureRemoteUrl("https://example.org/libredraw/manifest.json"))
    }

    @Test
    fun stagedPackageInstall_verifiesChecksumsAndPreservesWorkingModelOnFailure() {
        val stage = File(tempDir, "stage").apply { mkdirs() }
        val backup = File(tempDir, "backup")

        val goodDet = File(stage, "paddleocr_det.onnx").apply { writeBytes(validBinaryModel(1)) }
        val goodRec = File(stage, "paddleocr_rec.onnx").apply { writeBytes(validBinaryModel(2)) }
        val goodDict = File(stage, PaddleOcrEngine.DICT_FILENAME).apply { writeText(validDictText()) }
        val goodCfg = File(stage, "paddleocr_rec_config.yaml").apply { writeText("rec_height: 48\n") }

        val manifest = AiPackageManifest(
            schemaVersion = 1,
            packageId = "paddle-pack",
            packageVersion = "1.0.0",
            description = "Test package",
            license = "Apache-2.0",
            attribution = "PaddleOCR",
            minAppVersion = "1.0",
            totalSizeBytes = goodDet.length() + goodRec.length() + goodDict.length() + goodCfg.length(),
            files = listOf(
                AiPackageFileEntry("paddleocr_det", "onnx", goodDet.name, goodDet.length(), AiModelPackageManager.computeSha256(goodDet)),
                AiPackageFileEntry("paddleocr_rec", "onnx", goodRec.name, goodRec.length(), AiModelPackageManager.computeSha256(goodRec)),
                AiPackageFileEntry("paddleocr_rec", "dictionary", goodDict.name, goodDict.length(), AiModelPackageManager.computeSha256(goodDict)),
                AiPackageFileEntry("paddleocr_rec", "config", goodCfg.name, goodCfg.length(), AiModelPackageManager.computeSha256(goodCfg), required = false)
            )
        )

        val okReport = AiModelPackageManager.installStagedPackage(
            sourceLabel = "Test ZIP",
            manifest = manifest,
            stagedFilesByLowerName = mapOf(
                goodDet.name.lowercase() to goodDet,
                goodRec.name.lowercase() to goodRec,
                goodDict.name.lowercase() to goodDict,
                goodCfg.name.lowercase() to goodCfg
            ),
            backupDir = backup
        )
        assertTrue(okReport.summary, okReport.success)
        assertTrue(okReport.items.all { it.checksumVerified && it.installed })
        assertFalse("Host without ORT must not falsely mark model READY", OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_DET))

        // Capture working det bytes, then attempt bad checksum replacement — must preserve working bytes!
        val originalBytes = OnnxModelManager.getModelFile(OnnxModelSlot.PADDLE_OCR_DET).readBytes()
        val corruptDet = File(stage, "paddleocr_det.onnx").apply { writeBytes(validBinaryModel(99)) }
        val badChecksumReport = AiModelPackageManager.installStagedPackage(
            sourceLabel = "Corrupt ZIP",
            manifest = manifest,
            stagedFilesByLowerName = mapOf(
                corruptDet.name.lowercase() to corruptDet,
                goodRec.name.lowercase() to goodRec,
                goodDict.name.lowercase() to goodDict,
                goodCfg.name.lowercase() to goodCfg
            ),
            backupDir = backup
        )
        assertFalse(badChecksumReport.success)
        assertTrue(badChecksumReport.errors.any { it.contains("SHA-256", ignoreCase = true) })
        assertTrue(originalBytes.contentEquals(OnnxModelManager.getModelFile(OnnxModelSlot.PADDLE_OCR_DET).readBytes()))

        // Verify persistence after simulated restart (fresh status query)
        val statusesAfterRestart = OnnxModelManager.getAllModelStatuses()
        val recStatus = statusesAfterRestart.first { it.slot == OnnxModelSlot.PADDLE_OCR_REC }
        assertTrue(recStatus.installed)
        assertTrue(recStatus.hasDictionaryFile)
        assertTrue(recStatus.hasConfigFile)
        assertTrue(recStatus.missingComponents.isEmpty())
    }

    @Test
    fun stagedPackageInstall_rejectsIncompatibleMobileSamAndBadDictionary() {
        val stage = File(tempDir, "stage_sam").apply { mkdirs() }
        val enc = File(stage, "mobilesam_encoder.onnx").apply { writeBytes(validBinaryModel(10)) }
        val dec = File(stage, "mobilesam_decoder.onnx").apply { writeBytes(validBinaryModel(11)) }

        val badSamManifest = AiPackageManifest(
            schemaVersion = 1,
            packageId = "sam-mismatch",
            packageVersion = "1.0",
            description = "",
            license = "Apache-2.0",
            attribution = "",
            minAppVersion = "1.0",
            totalSizeBytes = enc.length() + dec.length(),
            files = listOf(
                AiPackageFileEntry("mobilesam_encoder", "onnx", enc.name, enc.length(), AiModelPackageManager.computeSha256(enc), compatibilityGroup = "vit_t"),
                AiPackageFileEntry("mobilesam_decoder", "onnx", dec.name, dec.length(), AiModelPackageManager.computeSha256(dec), compatibilityGroup = "vit_h")
            )
        )
        val samReport = AiModelPackageManager.installStagedPackage(
            sourceLabel = "Bad SAM",
            manifest = badSamManifest,
            stagedFilesByLowerName = mapOf(enc.name.lowercase() to enc, dec.name.lowercase() to dec),
            backupDir = File(tempDir, "bak_sam")
        )
        assertFalse(samReport.success)
        assertTrue(samReport.errors.any { it.contains("compatibilityGroup", ignoreCase = true) })
        assertFalse(OnnxModelManager.isModelInstalled(OnnxModelSlot.MOBILE_SAM_ENCODER))

        // Bad dictionary (<10 tokens) must abort without installing
        val badDict = File(stage, PaddleOcrEngine.DICT_FILENAME).apply { writeText("a\nb\nc\n") }
        val badDictManifest = AiPackageManifest(
            schemaVersion = 1,
            packageId = "bad-dict",
            packageVersion = "1.0",
            description = "",
            license = "Apache-2.0",
            attribution = "",
            minAppVersion = "1.0",
            totalSizeBytes = badDict.length(),
            files = listOf(
                AiPackageFileEntry("paddleocr_rec", "dictionary", badDict.name, badDict.length(), AiModelPackageManager.computeSha256(badDict))
            )
        )
        val dictReport = AiModelPackageManager.installStagedPackage(
            sourceLabel = "Bad Dict",
            manifest = badDictManifest,
            stagedFilesByLowerName = mapOf(badDict.name.lowercase() to badDict),
            backupDir = File(tempDir, "bak_dict")
        )
        assertFalse(dictReport.success)
        assertFalse(OnnxModelManager.hasPaddleOcrDictionary())
    }

    @Test
    fun completePackageZip_rejectsMissingManifestAndPathTraversal() = runBlocking {
        // 1. Missing manifest ZIP
        val noManifestZip = File(tempDir, "no_manifest.zip")
        ZipOutputStream(FileOutputStream(noManifestZip)).use { zos ->
            zos.putNextEntry(ZipEntry("lama_inpaint.onnx"))
            zos.write(validBinaryModel(5))
            zos.closeEntry()
        }
        val r1 = AiModelPackageManager.installCompletePackageZip(app, Uri.fromFile(noManifestZip))
        assertFalse(r1.success)
        assertTrue(r1.errors.any { it.contains("manifest.json", ignoreCase = true) })

        // 2. Path traversal ZIP
        val traversalZip = File(tempDir, "traversal.zip")
        ZipOutputStream(FileOutputStream(traversalZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../escape.onnx"))
            zos.write(validBinaryModel(6))
            zos.closeEntry()
        }
        val r2 = AiModelPackageManager.installCompletePackageZip(app, Uri.fromFile(traversalZip))
        assertFalse(r2.success)
        assertTrue(r2.errors.any { it.contains("unsafe", ignoreCase = true) || it.contains("traversal", ignoreCase = true) })
    }

    @Test
    fun statusDiagnostics_reflectDownloadingDownloadAvailableAndIncomplete() {
        val avail = OnnxModelManager.getAllModelStatuses(downloadAvailable = true)
        assertTrue(avail.all { it.lifecycleStatus == ModelLifecycleStatus.DOWNLOAD_AVAILABLE })

        val dl = OnnxModelManager.getAllModelStatuses(downloadingSlots = setOf(OnnxModelSlot.LAMA_INPAINT))
        assertEquals(ModelLifecycleStatus.DOWNLOADING, dl.first { it.slot == OnnxModelSlot.LAMA_INPAINT }.lifecycleStatus)

        // Installing only MobileSAM encoder must report INCOMPLETE
        val enc = OnnxModelManager.getModelFile(OnnxModelSlot.MOBILE_SAM_ENCODER)
        enc.parentFile?.mkdirs()
        enc.writeBytes(validBinaryModel(20))
        val samStatus = OnnxModelManager.getAllModelStatuses().first { it.slot == OnnxModelSlot.MOBILE_SAM_ENCODER }
        assertEquals(ModelLifecycleStatus.INCOMPLETE, samStatus.lifecycleStatus)
    }

    @Test
    fun aiProvidersDialog_displaysPackageManagerControlsConfirmProgressAndReport() {
        val statuses = OnnxModelManager.getAllModelStatuses(downloadAvailable = true)
        val pending = AiPackageManifest(
            schemaVersion = 1,
            packageId = "recommended",
            packageVersion = "2.0.0",
            description = "Full pack",
            license = "Apache-2.0",
            attribution = "Upstream authors",
            minAppVersion = "1.0",
            totalSizeBytes = 25L * 1024L * 1024L,
            files = listOf(
                AiPackageFileEntry("paddleocr_det", "onnx", "paddleocr_det.onnx", 5_000_000L, "b".repeat(64))
            )
        )
        val report = AiPackageInstallReport(
            success = true,
            sourceLabel = "ZIP Package",
            packageVersion = "2.0.0",
            licenseSummary = "Apache-2.0",
            summary = "Installed 1 verified file(s)."
        )

        composeRule.setContent {
            MaterialTheme {
                AiProvidersDialog(
                    onnxStatuses = statuses,
                    providers = emptyList(),
                    pendingRemoteManifest = pending,
                    packageDownloadProgress = RemotePackageDownloadProgress(
                        fileName = "paddleocr_det.onnx",
                        fileIndex = 1,
                        totalFiles = 2,
                        fileBytesRead = 1_000_000L,
                        fileTotalBytes = 5_000_000L,
                        overallBytesRead = 1_000_000L,
                        overallTotalBytes = 10_000_000L,
                        statusText = "Downloading paddleocr_det.onnx (1/2)…"
                    ),
                    packageInstallReport = report,
                    onImportCompletePackageZip = {},
                    onFetchRemoteManifest = {},
                    onConfirmRemoteDownload = {},
                    onCancelRemoteDownload = {},
                    onImportModelConfig = {},
                    onImportPaddleDict = {},
                    onSaveProvider = {},
                    onProbeProvider = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_import_complete_ai_zip").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_download_recommended_pkg").assertIsDisplayed()
        composeRule.onNodeWithTag("card_confirm_remote_pkg").assertExists()
        composeRule.onNodeWithTag("card_pkg_download_progress").assertExists()
        composeRule.onNodeWithTag("btn_cancel_pkg_download").assertExists()
        composeRule.onNodeWithTag("card_pkg_install_report").assertExists()
        composeRule.onNodeWithTag("btn_import_config_${OnnxModelSlot.PADDLE_OCR_DET.id}").assertExists()
        composeRule.onNodeWithTag("btn_import_paddle_dict").assertExists()
        assertTrue(
            composeRule.onAllNodesWithText("Download available", substring = true)
                .fetchSemanticsNodes().size >= 5
        )

        assertTrue(composeRule.onAllNodesWithText("Ollama", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("ComfyUI", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
    }
}
