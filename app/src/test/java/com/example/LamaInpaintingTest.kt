package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.OnnxInferenceRunners
import com.example.ai.OnnxModelManager
import org.junit.After
import org.junit.Assert.assertEquals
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
class LamaInpaintingTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("lama_test").toFile()
        OnnxModelManager.setModelsDirectoryForTest(tempDir)
    }

    @After
    fun tearDown() {
        OnnxModelManager.releaseActiveSession()
        OnnxModelManager.setModelsDirectoryForTest(null)
        tempDir.deleteRecursively()
    }

    @Test
    fun resolveTargetSize_honorsFixedShapeAndRoundsDynamicShapesToMultipleOf8() {
        // Fixed 256x384 declared by model must be honored (never hardcoded 512x512!)
        val (fw, fh) = OnnxInferenceRunners.resolveLamaTargetSize(
            origW = 1000,
            origH = 500,
            declaredShape = longArrayOf(1L, 3L, 256L, 384L)
        )
        assertEquals(384, fw)
        assertEquals(256, fh)

        // Dynamic shape preserves aspect ratio & rounds to multiples of 8
        val (dw, dh) = OnnxInferenceRunners.resolveLamaTargetSize(
            origW = 1200,
            origH = 600,
            declaredShape = longArrayOf(1L, 3L, -1L, -1L),
            maxDynamicSide = 768
        )
        assertEquals(0, dw % 8)
        assertEquals(0, dh % 8)
        assertEquals(768, dw)
        assertEquals(384, dh)
    }

    @Test
    fun letterbox_preservesAspectRatioWithoutStretchingAndKeepsPaddingMaskZero() {
        val src = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(20, 100, 200))
        }
        val mask = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 40..60) for (x in 80..120) setPixel(x, y, Color.WHITE)
        }

        val lb = OnnxInferenceRunners.computeLamaLetterbox(origW = 200, origH = 100, targetW = 128, targetH = 128)
        assertEquals(128, lb.contentWidth)
        assertEquals(64, lb.contentHeight)
        assertEquals(0, lb.padLeft)
        assertEquals(32, lb.padTop)

        val imgTensor = OnnxInferenceRunners.prepareLamaLetterboxedImageTensor(src, lb)
        val plane = 128 * 128
        assertEquals(3 * plane, imgTensor.size)
        // Edge-clamped top padding repeats top edge color (R≈20/255, G≈100/255, B≈200/255)
        assertEquals(20f / 255f, imgTensor[5], 1e-3f)
        assertEquals(100f / 255f, imgTensor[plane + 5], 1e-3f)
        assertEquals(200f / 255f, imgTensor[2 * plane + 5], 1e-3f)

        val maskTensor = OnnxInferenceRunners.prepareLamaLetterboxedMaskTensor(mask, lb, dilatePx = 0)
        // Top padding row MUST stay 0f
        assertEquals(0f, maskTensor[5 * 128 + 64], 1e-5f)
        // Center hole MUST be 1f
        assertEquals(1f, maskTensor[64 * 128 + 64], 1e-5f)
        // Unmasked corner inside active content MUST stay 0f
        assertEquals(0f, maskTensor[34 * 128 + 5], 1e-5f)
    }

    @Test
    fun unletterboxAndComposite_preservesUnmaskedPixelsByteIdentical() {
        val orig = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 60, 90))
            setPixel(10, 10, Color.rgb(12, 34, 56))
        }
        val mask = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 45..55) for (x in 95..105) setPixel(x, y, Color.argb(255, 255, 255, 255))
        }
        val lb = OnnxInferenceRunners.computeLamaLetterbox(200, 100, 128, 128)
        // Simulate [0..255] LaMa output tensor filling active region green
        val outData = FloatArray(3 * 128 * 128)
        val plane = 128 * 128
        for (i in 0 until plane) {
            outData[i] = 15f
            outData[plane + i] = 220f
            outData[2 * plane + i] = 25f
        }
        val decoded = OnnxInferenceRunners.decodeLamaOutputToBitmap(outData, 128, 128)
        val unboxed = OnnxInferenceRunners.unletterboxLamaOutput(decoded, lb)
        assertEquals(200, unboxed.width)
        assertEquals(100, unboxed.height)

        val composited = OnnxInferenceRunners.compositeInpaintedRegion(orig, unboxed, mask, dilatePx = 0)
        // Inside hole must be replaced with inpainted green
        assertEquals(Color.rgb(15, 220, 25), composited.getPixel(100, 50))
        // Unmasked pixels must stay byte-identical
        assertEquals(Color.rgb(12, 34, 56), composited.getPixel(10, 10))
        assertEquals(Color.rgb(30, 60, 90), composited.getPixel(190, 90))
    }

    @Test
    fun runLamaInpaint_failsHonestlyWhenModelMissing() {
        val src = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val mask = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        assertTrue(OnnxInferenceRunners.runLamaInpaint(src, mask).isFailure)
    }
}
