package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.ai.LocalAiProviderConfig
import com.example.ai.LocalAiProviderManager
import com.example.ai.LocalAiProviderType
import com.example.ai.OnnxInferenceRunners
import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.model.LayerCategory
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class OnnxAndLocalAiTest {

    private lateinit var context: Context
    private lateinit var tempModelDir: File
    private var server: HttpServer? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempModelDir = Files.createTempDirectory("onnx_test_models").toFile()
        OnnxModelManager.setModelsDirectoryForTest(tempModelDir)
    }

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
        OnnxModelManager.releaseActiveSession()
        OnnxModelManager.setModelsDirectoryForTest(null)
        tempModelDir.deleteRecursively()
    }

    @Test
    fun testMobileSamLetterboxTensorAndMaskMapping() {
        val src = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(124, 116, 104))

        val (tensor, lb) = OnnxInferenceRunners.prepareSamImageTensor(src, targetSize = 16)
        assertEquals(3 * 16 * 16, tensor.size)
        assertEquals(16, lb.scaledWidth)
        assertEquals(8, lb.scaledHeight)
        // Padded bottom row should be zero
        assertEquals(0f, tensor[12 * 16 + 4], 1e-5f)

        // Build a 16x16 logit map with foreground in the top-left quadrant of the unpadded area
        val logits = FloatArray(16 * 16) { -5f }
        for (y in 0 until 4) {
            for (x in 0 until 8) {
                logits[y * 16 + x] = 4f
            }
        }
        val mask = OnnxInferenceRunners.samLogitsToAlphaMask(logits, 16, 16, lb, threshold = 0f)
        assertEquals(200, mask.width)
        assertEquals(100, mask.height)
        assertEquals(255, Color.alpha(mask.getPixel(20, 15)))
        assertEquals(0, Color.alpha(mask.getPixel(180, 85)))
    }

    @Test
    fun testLamaTensorPrepOutputDecodeAndMaskedComposite() {
        val src = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(40, 80, 120))
        // Place a red object in center
        for (y in 6..9) {
            for (x in 6..9) {
                src.setPixel(x, y, Color.rgb(220, 20, 20))
            }
        }
        val mask = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        mask.eraseColor(Color.TRANSPARENT)
        for (y in 6..9) {
            for (x in 6..9) {
                mask.setPixel(x, y, Color.argb(255, 255, 255, 255))
            }
        }

        val imgTensor = OnnxInferenceRunners.prepareLamaImageTensor(src, targetSize = 16)
        val maskTensor = OnnxInferenceRunners.prepareLamaMaskTensor(mask, targetSize = 16, dilatePx = 0)
        assertEquals(3 * 16 * 16, imgTensor.size)
        assertEquals(16 * 16, maskTensor.size)
        assertEquals(1f, maskTensor[7 * 16 + 7], 1e-5f)
        assertEquals(0f, maskTensor[1 * 16 + 1], 1e-5f)

        // Fake LaMa [0..1] green output tensor
        val outTensor = FloatArray(3 * 16 * 16)
        for (i in 0 until 256) {
            outTensor[i] = 0.0f
            outTensor[256 + i] = 0.5f
            outTensor[512 + i] = 0.0f
        }
        val decoded = OnnxInferenceRunners.decodeLamaOutputToBitmap(outTensor, 16, 16)
        assertTrue(Color.green(decoded.getPixel(8, 8)) in 120..135)

        val composited = OnnxInferenceRunners.compositeInpaintedRegion(src, decoded, mask, dilatePx = 0)
        // Inside mask must match decoded green
        assertEquals(decoded.getPixel(7, 7), composited.getPixel(7, 7))
        // Outside mask must stay byte-identical to original
        assertEquals(src.getPixel(1, 1), composited.getPixel(1, 1))
        assertEquals(src.getPixel(14, 14), composited.getPixel(14, 14))
    }

    @Test
    fun testOnnxModelManagerValidationAndDelete() {
        assertNotNull(OnnxModelManager.validateModelDownloadUrl("http://example.com/model.onnx"))
        assertNotNull(OnnxModelManager.validateModelDownloadUrl(""))
        assertNull(OnnxModelManager.validateModelDownloadUrl("https://huggingface.co/test/mobilesam_encoder.onnx"))

        val f = OnnxModelManager.getModelFile(OnnxModelSlot.LAMA_INPAINT)
        f.writeBytes(ByteArray(2048) { 1 })
        assertTrue(OnnxModelManager.isModelInstalled(OnnxModelSlot.LAMA_INPAINT))
        assertTrue(OnnxModelManager.deleteModel(OnnxModelSlot.LAMA_INPAINT))
        assertFalse(OnnxModelManager.isModelInstalled(OnnxModelSlot.LAMA_INPAINT))
    }

    @Test
    fun testLocalAiConsentAndLanSecurityGates() = runBlocking {
        val manager = LocalAiProviderManager(context)
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)

        val noConsent = LocalAiProviderConfig(
            type = LocalAiProviderType.OLLAMA,
            enabled = true,
            baseUrl = "http://127.0.0.1:11434",
            allowDocumentUpload = false
        )
        assertTrue(manager.classifyWithOllama(noConsent, bmp).isFailure)

        val publicHost = LocalAiProviderConfig(
            type = LocalAiProviderType.OLLAMA,
            enabled = true,
            baseUrl = "https://example.com",
            allowDocumentUpload = true
        )
        assertTrue(manager.classifyWithOllama(publicHost, bmp).isFailure)

        // Verify preferredModel persists across reads
        val saved = noConsent.copy(preferredModel = "qwen2-vl:7b", allowDocumentUpload = true)
        manager.saveConfig(saved)
        val reloaded = manager.getAllConfigs().first { it.type == LocalAiProviderType.OLLAMA }
        assertEquals("qwen2-vl:7b", reloaded.preferredModel)
        assertTrue(reloaded.allowDocumentUpload)
    }

    @Test
    fun testLiveOllamaClassificationAgainstLocalServer() = runBlocking {
        var authHeaderReceived: String? = null
        var modelSent: String? = null
        var imageCount = 0

        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/api/generate") { ex ->
            authHeaderReceived = ex.requestHeaders.getFirst("Authorization")
            val body = ex.requestBody.bufferedReader().readText()
            val reqJson = JSONObject(body)
            modelSent = reqJson.optString("model")
            imageCount = reqJson.optJSONArray("images")?.length() ?: 0
            val respJson = JSONObject().put(
                "response",
                JSONObject()
                    .put("category", "LOGO")
                    .put("label", "Brand Emblem")
                    .put("confidence", 0.91)
                    .toString()
            ).toString().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, respJson.size.toLong())
            ex.responseBody.use { it.write(respJson) }
        }
        http.start()
        server = http

        val manager = LocalAiProviderManager(context)
        val cfg = LocalAiProviderConfig(
            type = LocalAiProviderType.OLLAMA,
            enabled = true,
            baseUrl = "http://127.0.0.1:${http.address.port}",
            apiToken = "local-secret-123",
            preferredModel = "llava:7b",
            allowDocumentUpload = true
        )
        val crop = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val res = manager.classifyWithOllama(cfg, crop, hintLabel = "circle badge")
        assertTrue("Expected success but got ${res.exceptionOrNull()}", res.isSuccess)
        val cls = res.getOrThrow()
        assertEquals(LayerCategory.LOGO, cls.category)
        assertEquals("Brand Emblem", cls.label)
        assertEquals(0.91f, cls.confidence, 0.01f)
        assertEquals("llava:7b", modelSent)
        assertEquals(1, imageCount)
        assertEquals("Bearer local-secret-123", authHeaderReceived)
    }

    @Test
    fun testLiveComfyUiInpaintAgainstLocalServer() = runBlocking {
        val outputPng = ByteArrayOutputStream().use { out ->
            Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(10, 200, 30))
                compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            out.toByteArray()
        }
        var uploadedCount = 0
        val promptId = "job-42"

        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/upload/image") { ex ->
            uploadedCount++
            ex.requestBody.readBytes()
            val resp = JSONObject().put("name", "up_$uploadedCount.png").toString().toByteArray()
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        http.createContext("/prompt") { ex ->
            val reqBody = JSONObject(ex.requestBody.bufferedReader().readText())
            assertTrue(reqBody.has("prompt"))
            val resp = JSONObject().put("prompt_id", promptId).toString().toByteArray()
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        http.createContext("/history/$promptId") { ex ->
            val resp = JSONObject().put(
                promptId,
                JSONObject().put(
                    "outputs",
                    JSONObject().put(
                        "10",
                        JSONObject().put(
                            "images",
                            org.json.JSONArray().put(
                                JSONObject().put("filename", "out.png").put("subfolder", "").put("type", "output")
                            )
                        )
                    )
                )
            ).toString().toByteArray()
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        http.createContext("/view") { ex ->
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, outputPng.size.toLong())
            ex.responseBody.use { it.write(outputPng) }
        }
        http.start()
        server = http

        val manager = LocalAiProviderManager(context)
        val cfg = LocalAiProviderConfig(
            type = LocalAiProviderType.COMFY_UI,
            enabled = true,
            baseUrl = "http://127.0.0.1:${http.address.port}",
            preferredModel = "sd_inpaint.safetensors",
            allowDocumentUpload = true
        )
        val src = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(50, 50, 50)) }
        val mask = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 6..9) for (x in 6..9) setPixel(x, y, Color.WHITE)
        }

        val res = manager.inpaintWithComfyUi(cfg, src, mask, timeoutMs = 5000L, pollIntervalMs = 20L)
        assertTrue("Expected success but got ${res.exceptionOrNull()}", res.isSuccess)
        assertEquals(2, uploadedCount)
        val cleaned = res.getOrThrow()
        // Masked pixel replaced by ComfyUI output green
        assertEquals(Color.rgb(10, 200, 30), cleaned.getPixel(7, 7))
        // Unmasked corner remains byte-identical to original
        assertEquals(Color.rgb(50, 50, 50), cleaned.getPixel(0, 0))
    }
}
