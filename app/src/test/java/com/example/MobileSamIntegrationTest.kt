package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.ai.OnnxInferenceRunners
import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.ai.SamPromptPoint
import com.example.model.PdfRect
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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
class MobileSamIntegrationTest {

    private lateinit var context: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = Files.createTempDirectory("mobilesam_test").toFile()
        OnnxModelManager.setModelsDirectoryForTest(tempDir)
    }

    @After
    fun tearDown() {
        OnnxModelManager.releaseActiveSession()
        OnnxModelManager.setModelsDirectoryForTest(null)
        tempDir.deleteRecursively()
    }

    @Test
    fun resolveRoles_usesManifestEvenWhenDecoderIsLarger() {
        val f1 = File(tempDir, "model_a.onnx").apply { writeBytes(ByteArray(2048) { 1 }) } // smaller
        val f2 = File(tempDir, "model_b.onnx").apply { writeBytes(ByteArray(8192) { 2 }) } // larger
        val manifest = """{"encoder":"model_a.onnx","decoder":"model_b.onnx"}"""

        val res = OnnxModelManager.resolveMobileSamPairRoles(listOf(f1, f2), manifestJson = manifest)
        assertTrue(res.isSuccess)
        val (enc, dec) = res.getOrThrow()
        assertEquals("model_a.onnx", enc.name)
        assertEquals("model_b.onnx", dec.name)
    }

    @Test
    fun resolveRoles_usesTensorMetadataOrFilenameHintsAndRejectsAmbiguousNames() {
        val a = File(tempDir, "part1.onnx").apply { writeBytes(ByteArray(2048)) }
        val b = File(tempDir, "part2.onnx").apply { writeBytes(ByteArray(2048)) }

        // Ambiguous without manifest or tensor resolver -> MUST fail (never guess by size!)
        assertTrue(OnnxModelManager.resolveMobileSamPairRoles(listOf(a, b)).isFailure)

        // With tensor role resolver -> MUST succeed
        val byTensor = OnnxModelManager.resolveMobileSamPairRoles(
            onnxFiles = listOf(a, b),
            tensorRoleResolver = { if (it.name == "part2.onnx") "encoder" else "decoder" }
        )
        assertTrue(byTensor.isSuccess)
        assertEquals("part2.onnx", byTensor.getOrThrow().first.name)
        assertEquals("part1.onnx", byTensor.getOrThrow().second.name)

        // Filename hints
        val enc = File(tempDir, "sam_image_encoder.onnx").apply { writeBytes(ByteArray(2048)) }
        val dec = File(tempDir, "sam_mask_decoder.onnx").apply { writeBytes(ByteArray(2048)) }
        val byName = OnnxModelManager.resolveMobileSamPairRoles(listOf(dec, enc))
        assertTrue(byName.isSuccess)
        assertEquals("sam_image_encoder.onnx", byName.getOrThrow().first.name)
        assertEquals("sam_mask_decoder.onnx", byName.getOrThrow().second.name)
    }

    @Test
    fun shapeCompatibility_validatesStaticAndDynamicEmbeddingDimensions() {
        assertTrue(OnnxModelManager.areSamShapesCompatible(longArrayOf(1, 256, 64, 64), longArrayOf(1, 256, 64, 64)))
        assertTrue(OnnxModelManager.areSamShapesCompatible(longArrayOf(-1, 256, 64, 64), longArrayOf(1, 256, 64, 64)))
        assertFalse(OnnxModelManager.areSamShapesCompatible(longArrayOf(1, 128, 64, 64), longArrayOf(1, 256, 64, 64)))
        assertFalse(OnnxModelManager.areSamShapesCompatible(longArrayOf(1, 256, 32, 32), longArrayOf(1, 256, 64, 64)))
        assertFalse(OnnxModelManager.areSamShapesCompatible(longArrayOf(1, 256, 64), longArrayOf(1, 256, 64, 64)))
    }

    @Test
    fun importZip_installsIntoSeparateSlotFoldersUsingManifest() = runBlocking {
        val zipFile = File(tempDir, "mobilesam_bundle.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"encoder":"x_enc.onnx","decoder":"y_dec.onnx"}""".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("x_enc.onnx"))
            zos.write(ByteArray(2048) { 11 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("y_dec.onnx"))
            zos.write(ByteArray(4096) { 22 })
            zos.closeEntry()
        }

        val res = OnnxModelManager.importMobileSamZipPackage(context, Uri.fromFile(zipFile))
        assertTrue("Expected ZIP import success but got ${res.exceptionOrNull()}", res.isSuccess)
        val (enc, dec) = res.getOrThrow()
        assertEquals(OnnxModelSlot.MOBILE_SAM_ENCODER.id, enc.parentFile?.name)
        assertEquals(OnnxModelSlot.MOBILE_SAM_DECODER.id, dec.parentFile?.name)
        assertEquals(2048L, enc.length())
        assertEquals(4096L, dec.length())
    }

    @Test
    fun promptTensors_encodePositiveNegativeAndBoxPromptsWithNonSquareLetterbox() {
        val lb = OnnxInferenceRunners.computeSamLetterbox(origW = 800, origH = 400, targetSize = 1024)
        assertEquals(1.28f, lb.scale, 1e-3f)

        val (coords, labels, count) = OnnxInferenceRunners.prepareSamPromptTensors(
            letterbox = lb,
            points = listOf(
                SamPromptPoint(100, 50, isForeground = true),
                SamPromptPoint(200, 100, isForeground = false)
            ),
            boxPx = PdfRect(10f, 20f, 300f, 200f)
        )
        assertEquals(4, count)
        assertEquals(8, coords.size)
        assertEquals(1f, labels[0], 1e-5f) // pos point
        assertEquals(0f, labels[1], 1e-5f) // neg point
        assertEquals(2f, labels[2], 1e-5f) // box top-left
        assertEquals(3f, labels[3], 1e-5f) // box bottom-right
        assertEquals(128f, coords[0], 1e-2f)
        assertEquals(64f, coords[1], 1e-2f)
    }

    @Test
    fun runMobileSamPrompts_failsHonestlyWithoutModelsInsteadOfReturningFakeRectangle() {
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val res = OnnxInferenceRunners.runMobileSamPrompts(
            sourceBitmap = bmp,
            points = listOf(SamPromptPoint(50, 50, isForeground = true)),
            boxPx = null,
            pageWidthPt = 100f,
            pageHeightPt = 100f
        )
        assertTrue(res.isFailure)
    }
}
