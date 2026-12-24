package com.example.ai

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import com.example.model.LayerCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class LocalAiProviderType(
    val displayName: String,
    val defaultPort: Int,
    val healthPath: String,
    val supportedCapabilities: Set<AgentCapability>
) {
    ON_DEVICE_DEFAULT(
        "On-Device Offline AI",
        0,
        "",
        AgentCapability.entries.toSet()
    ),
    OLLAMA(
        "Ollama (Local Network)",
        11434,
        "/api/tags",
        setOf(AgentCapability.OBJECT_CLASSIFICATION, AgentCapability.LAYOUT_RECONSTRUCTION, AgentCapability.OCR)
    ),
    COMFY_UI(
        "ComfyUI (Local Network)",
        8188,
        "/system_stats",
        setOf(AgentCapability.BACKGROUND_RECONSTRUCTION, AgentCapability.OBJECT_SEGMENTATION)
    ),
    INVOKE_AI(
        "InvokeAI (Local Network)",
        9090,
        "/api/v1/app/version",
        setOf(AgentCapability.BACKGROUND_RECONSTRUCTION)
    ),
    OPEN_WEBUI(
        "Open WebUI (Local Network)",
        3000,
        "/api/models",
        setOf(AgentCapability.OBJECT_CLASSIFICATION, AgentCapability.LAYOUT_RECONSTRUCTION)
    ),
    DOC_PARSER(
        "Document Parser LAN (PaddleOCR-VL / MinerU)",
        8000,
        "/health",
        setOf(AgentCapability.OCR, AgentCapability.TABLE_AND_FORM_RECOGNITION, AgentCapability.LAYOUT_RECONSTRUCTION)
    )
}

data class LocalAiProviderConfig(
    val type: LocalAiProviderType,
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val apiToken: String = "",
    val allowDocumentUpload: Boolean = false,
    val preferredModel: String = "",
    val lastStatus: String = "Disabled (On-device offline default)"
)

data class ProviderProbeResult(
    val reachable: Boolean,
    val statusMessage: String,
    val modelsDetected: List<String> = emptyList(),
    val latencyMs: Long = 0L
)

data class OllamaClassification(
    val category: LayerCategory,
    val label: String,
    val confidence: Float,
    val modelUsed: String
)

internal data class ComfyOutputRef(
    val filename: String,
    val subfolder: String,
    val type: String
)

/**
 * Optional local-network desktop AI provider registry, health-check client, and live execution
 * client for Ollama (vision object classification) and ComfyUI (masked inpainting).
 * - On-device AI is ALWAYS the default.
 * - External/local-network services are strictly OFF by default.
 * - Rejects non-private/non-LAN URLs and never sends page pixels unless `allowDocumentUpload == true`.
 */
class LocalAiProviderManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("local_ai_providers_prefs", Context.MODE_PRIVATE)

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val inferenceClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    fun getAllConfigs(): List<LocalAiProviderConfig> {
        val raw = prefs.getString(KEY_CONFIGS, null) ?: return defaultConfigs()
        return try {
            val arr = JSONArray(raw)
            val savedMap = mutableMapOf<LocalAiProviderType, LocalAiProviderConfig>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val type = LocalAiProviderType.entries.find { it.name == obj.optString("type") } ?: continue
                savedMap[type] = LocalAiProviderConfig(
                    type = type,
                    enabled = obj.optBoolean("enabled", false),
                    baseUrl = obj.optString("baseUrl", ""),
                    apiToken = obj.optString("apiToken", ""),
                    allowDocumentUpload = obj.optBoolean("allowUpload", false),
                    preferredModel = obj.optString("preferredModel", ""),
                    lastStatus = obj.optString(
                        "lastStatus",
                        if (type == LocalAiProviderType.ON_DEVICE_DEFAULT) "Active (Default)" else "Disabled"
                    )
                )
            }
            LocalAiProviderType.entries.map { type ->
                savedMap[type] ?: defaultConfigFor(type)
            }
        } catch (_: Exception) {
            defaultConfigs()
        }
    }

    fun saveConfig(config: LocalAiProviderConfig) {
        val all = getAllConfigs().toMutableList()
        val idx = all.indexOfFirst { it.type == config.type }
        if (idx >= 0) all[idx] = config else all.add(config)
        val arr = JSONArray()
        for (item in all) {
            arr.put(
                JSONObject().apply {
                    put("type", item.type.name)
                    put("enabled", item.enabled)
                    put("baseUrl", item.baseUrl)
                    put("apiToken", item.apiToken)
                    put("allowUpload", item.allowDocumentUpload)
                    put("preferredModel", item.preferredModel)
                    put("lastStatus", item.lastStatus)
                }
            )
        }
        prefs.edit().putString(KEY_CONFIGS, arr.toString()).apply()
    }

    /**
     * Checks reachability & capability discovery of an optional local-network AI endpoint.
     */
    suspend fun probeProvider(config: LocalAiProviderConfig): ProviderProbeResult = withContext(Dispatchers.IO) {
        if (config.type == LocalAiProviderType.ON_DEVICE_DEFAULT) {
            return@withContext ProviderProbeResult(
                reachable = true,
                statusMessage = "On-device ML Kit + OpenCV active (offline default).",
                modelsDetected = OnnxModelManager.getAllModelStatuses().filter { it.installed }.map { it.slot.displayName }
            )
        }
        val cleanUrl = config.baseUrl.trim().trimEnd('/')
        if (cleanUrl.isBlank()) {
            return@withContext ProviderProbeResult(false, "Please enter a local server URL (e.g. http://192.168.1.50:${config.type.defaultPort}).")
        }
        val validationError = validateLocalNetworkUrl(cleanUrl)
        if (validationError != null) {
            return@withContext ProviderProbeResult(false, validationError)
        }

        val start = System.currentTimeMillis()
        try {
            val req = newAuthorizedRequestBuilder("$cleanUrl${config.type.healthPath}", config).get().build()
            probeClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                if (!resp.isSuccessful) {
                    return@withContext ProviderProbeResult(false, "Server responded HTTP ${resp.code}", latencyMs = latency)
                }
                val body = resp.body?.string().orEmpty()
                val models = if (config.type == LocalAiProviderType.COMFY_UI) {
                    queryComfyCheckpoints(cleanUrl, config)
                } else {
                    parseModelsResponse(config.type, body)
                }
                ProviderProbeResult(
                    reachable = true,
                    statusMessage = "Connected (${latency}ms) — ${models.size} model(s) discovered",
                    modelsDetected = models,
                    latencyMs = latency
                )
            }
        } catch (e: Exception) {
            ProviderProbeResult(false, "Unreachable: ${e.message ?: "Connection failed"}")
        }
    }

    /**
     * Routes a capability task to the best enabled and consented local-network provider,
     * falling back to on-device default otherwise.
     */
    fun routeTask(capability: AgentCapability): LocalAiProviderConfig {
        val configs = getAllConfigs()
        val preferredRemote = configs.firstOrNull {
            it.type != LocalAiProviderType.ON_DEVICE_DEFAULT &&
                it.enabled &&
                it.allowDocumentUpload &&
                it.baseUrl.isNotBlank() &&
                capability in it.type.supportedCapabilities
        }
        return preferredRemote ?: defaultConfigFor(LocalAiProviderType.ON_DEVICE_DEFAULT)
    }

    // ---------------------------------------------------------------------------------------------
    // Live Ollama Vision Classification
    // ---------------------------------------------------------------------------------------------

    suspend fun classifyWithOllama(
        config: LocalAiProviderConfig,
        cropBitmap: Bitmap,
        hintLabel: String = ""
    ): Result<OllamaClassification> = withContext(Dispatchers.IO) {
        val cleanUrl = validateAuthorizedExecution(config, LocalAiProviderType.OLLAMA)
            .getOrElse { return@withContext Result.failure(it) }

        val model = config.preferredModel.trim().ifBlank {
            queryFirstOllamaModel(cleanUrl, config) ?: "llava"
        }
        val b64Image = encodeBitmapToBase64Jpeg(cropBitmap, maxEdge = 512)
        val payload = buildOllamaGenerateBody(model, b64Image, hintLabel)

        try {
            val req = newAuthorizedRequestBuilder("$cleanUrl/api/generate", config)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            inferenceClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Ollama returned HTTP ${resp.code}"))
                }
                val raw = resp.body?.string().orEmpty()
                val parsed = parseOllamaClassification(raw, model)
                    ?: return@withContext Result.failure(IllegalStateException("Ollama response could not be parsed as JSON classification."))
                Result.success(parsed)
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    internal fun buildOllamaGenerateBody(model: String, base64Jpeg: String, hintLabel: String): JSONObject {
        val allowed = listOf(
            "TEXT", "PERSON", "LOGO", "STAMP", "SIGNATURE",
            "WATERMARK", "CHART", "TABLE", "VECTOR_GRAPHICS", "IMAGES", "BACKGROUND"
        ).joinToString("|")
        val hintClause = if (hintLabel.isNotBlank()) " Hint: \"$hintLabel\"." else ""
        val prompt = "Classify this cropped document/poster object into one category: $allowed.$hintClause " +
            "Respond strictly with JSON: {\"category\":\"...\",\"label\":\"short label\",\"confidence\":0.0}"
        return JSONObject().apply {
            put("model", model)
            put("prompt", prompt)
            put("stream", false)
            put("format", "json")
            put("images", JSONArray().put(base64Jpeg))
        }
    }

    internal fun parseOllamaClassification(rawEnvelope: String, modelUsed: String): OllamaClassification? {
        return try {
            val envelope = JSONObject(rawEnvelope)
            val innerText = envelope.optString("response").trim()
            if (innerText.isBlank()) return null
            val obj = JSONObject(innerText)
            val catStr = obj.optString("category").trim().uppercase()
            val category = LayerCategory.entries.find { it.name == catStr } ?: LayerCategory.IMAGES
            val label = obj.optString("label").trim().ifBlank { category.displayName }
            val conf = obj.optDouble("confidence", 0.78).toFloat().coerceIn(0.1f, 0.99f)
            OllamaClassification(category = category, label = label.take(40), confidence = conf, modelUsed = modelUsed)
        } catch (_: Exception) {
            null
        }
    }

    private fun queryFirstOllamaModel(cleanUrl: String, config: LocalAiProviderConfig): String? {
        return try {
            val req = newAuthorizedRequestBuilder("$cleanUrl/api/tags", config).get().build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val models = parseModelsResponse(LocalAiProviderType.OLLAMA, resp.body?.string().orEmpty())
                // Prefer a vision-capable model if present
                models.firstOrNull { m ->
                    val l = m.lowercase()
                    "llava" in l || "vision" in l || "moondream" in l || "qwen2-vl" in l || "minicpm" in l
                } ?: models.firstOrNull()
            }
        } catch (_: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Live ComfyUI Masked Inpainting
    // ---------------------------------------------------------------------------------------------

    suspend fun inpaintWithComfyUi(
        config: LocalAiProviderConfig,
        sourceBitmap: Bitmap,
        maskBitmap: Bitmap,
        positivePrompt: String = "clean seamless background texture, natural lighting, matching surroundings",
        negativePrompt: String = "text, person, watermark, logo, object, artifact, blurry",
        timeoutMs: Long = 60_000L,
        pollIntervalMs: Long = 500L
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        val cleanUrl = validateAuthorizedExecution(config, LocalAiProviderType.COMFY_UI)
            .getOrElse { return@withContext Result.failure(it) }

        val checkpoint = config.preferredModel.trim().ifBlank {
            queryComfyCheckpoints(cleanUrl, config).firstOrNull().orEmpty()
        }
        if (checkpoint.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No ComfyUI checkpoint specified or detected."))
        }

        val runId = UUID.randomUUID().toString().take(8)
        val imagePng = encodeBitmapToPng(sourceBitmap)
        val maskPng = encodeBinaryMaskToPng(maskBitmap)

        val uploadedImageName = uploadComfyImage(cleanUrl, config, "libredraw_src_$runId.png", imagePng)
            .getOrElse { return@withContext Result.failure(it) }
        val uploadedMaskName = uploadComfyImage(cleanUrl, config, "libredraw_mask_$runId.png", maskPng)
            .getOrElse { return@withContext Result.failure(it) }

        val graph = buildComfyInpaintPrompt(
            imageFilename = uploadedImageName,
            maskFilename = uploadedMaskName,
            checkpointName = checkpoint,
            positivePrompt = positivePrompt,
            negativePrompt = negativePrompt
        )

        val promptId = try {
            val req = newAuthorizedRequestBuilder("$cleanUrl/prompt", config)
                .post(JSONObject().put("prompt", graph).toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            inferenceClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("ComfyUI /prompt failed: HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                json.optString("prompt_id").takeIf { it.isNotBlank() }
                    ?: return@withContext Result.failure(IllegalStateException("ComfyUI did not return a prompt_id."))
            }
        } catch (e: Throwable) {
            return@withContext Result.failure(e)
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        var outputRef: ComfyOutputRef? = null
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            val histReq = newAuthorizedRequestBuilder("$cleanUrl/history/$promptId", config).get().build()
            try {
                probeClient.newCall(histReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        outputRef = parseComfyOutputImageRef(body, promptId)
                    }
                }
            } catch (_: Exception) {
                // Transient poll failure; retry until deadline
            }
            if (outputRef != null) break
            delay(pollIntervalMs)
        }

        val ref = outputRef
            ?: return@withContext Result.failure(IllegalStateException("ComfyUI inpainting timed out waiting for output."))

        try {
            val viewUrl = "$cleanUrl/view".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("filename", ref.filename)
                ?.addQueryParameter("subfolder", ref.subfolder)
                ?.addQueryParameter("type", ref.type)
                ?.build()
                ?: return@withContext Result.failure(IllegalStateException("Invalid ComfyUI /view URL."))

            val viewReq = newAuthorizedRequestBuilder(viewUrl.toString(), config).get().build()
            inferenceClient.newCall(viewReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("ComfyUI /view failed: HTTP ${resp.code}"))
                }
                val bytes = resp.body?.bytes()
                    ?: return@withContext Result.failure(IllegalStateException("ComfyUI returned empty image data."))
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return@withContext Result.failure(IllegalStateException("Could not decode ComfyUI output PNG."))
                val composited = OnnxInferenceRunners.compositeInpaintedRegion(sourceBitmap, decoded, maskBitmap, dilatePx = 2)
                decoded.recycle()
                Result.success(composited)
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    internal fun buildComfyInpaintPrompt(
        imageFilename: String,
        maskFilename: String,
        checkpointName: String,
        positivePrompt: String,
        negativePrompt: String,
        steps: Int = 20,
        seed: Long = 42L
    ): JSONObject {
        return JSONObject().apply {
            put("1", JSONObject().put("class_type", "CheckpointLoaderSimple").put("inputs", JSONObject().put("ckpt_name", checkpointName)))
            put("2", JSONObject().put("class_type", "LoadImage").put("inputs", JSONObject().put("image", imageFilename)))
            put("3", JSONObject().put("class_type", "LoadImage").put("inputs", JSONObject().put("image", maskFilename)))
            put(
                "4",
                JSONObject().put("class_type", "ImageToMask").put(
                    "inputs",
                    JSONObject().put("image", JSONArray().put("3").put(0)).put("channel", "red")
                )
            )
            put(
                "5",
                JSONObject().put("class_type", "CLIPTextEncode").put(
                    "inputs",
                    JSONObject().put("text", positivePrompt).put("clip", JSONArray().put("1").put(1))
                )
            )
            put(
                "6",
                JSONObject().put("class_type", "CLIPTextEncode").put(
                    "inputs",
                    JSONObject().put("text", negativePrompt).put("clip", JSONArray().put("1").put(1))
                )
            )
            put(
                "7",
                JSONObject().put("class_type", "VAEEncodeForInpaint").put(
                    "inputs",
                    JSONObject()
                        .put("pixels", JSONArray().put("2").put(0))
                        .put("vae", JSONArray().put("1").put(2))
                        .put("mask", JSONArray().put("4").put(0))
                        .put("grow_mask_by", 6)
                )
            )
            put(
                "8",
                JSONObject().put("class_type", "KSampler").put(
                    "inputs",
                    JSONObject()
                        .put("seed", seed)
                        .put("steps", steps)
                        .put("cfg", 7.0)
                        .put("sampler_name", "euler")
                        .put("scheduler", "normal")
                        .put("denoise", 1.0)
                        .put("model", JSONArray().put("1").put(0))
                        .put("positive", JSONArray().put("5").put(0))
                        .put("negative", JSONArray().put("6").put(0))
                        .put("latent_image", JSONArray().put("7").put(0))
                )
            )
            put(
                "9",
                JSONObject().put("class_type", "VAEDecode").put(
                    "inputs",
                    JSONObject().put("samples", JSONArray().put("8").put(0)).put("vae", JSONArray().put("1").put(2))
                )
            )
            put(
                "10",
                JSONObject().put("class_type", "SaveImage").put(
                    "inputs",
                    JSONObject().put("filename_prefix", "libredraw_inpaint").put("images", JSONArray().put("9").put(0))
                )
            )
        }
    }

    internal fun parseComfyOutputImageRef(historyJson: String, promptId: String): ComfyOutputRef? {
        return try {
            val root = JSONObject(historyJson)
            val entry = root.optJSONObject(promptId) ?: return null
            val outputs = entry.optJSONObject("outputs") ?: return null
            val keys = outputs.keys()
            while (keys.hasNext()) {
                val nodeObj = outputs.optJSONObject(keys.next()) ?: continue
                val images = nodeObj.optJSONArray("images") ?: continue
                if (images.length() > 0) {
                    val img = images.optJSONObject(0) ?: continue
                    val fn = img.optString("filename")
                    if (fn.isNotBlank()) {
                        return ComfyOutputRef(
                            filename = fn,
                            subfolder = img.optString("subfolder", ""),
                            type = img.optString("type", "output")
                        )
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun uploadComfyImage(
        cleanUrl: String,
        config: LocalAiProviderConfig,
        filename: String,
        pngBytes: ByteArray
    ): Result<String> {
        return try {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("image", filename, pngBytes.toRequestBody(PNG_MEDIA_TYPE))
                .addFormDataPart("overwrite", "true")
                .build()
            val req = newAuthorizedRequestBuilder("$cleanUrl/upload/image", config).post(body).build()
            inferenceClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("ComfyUI /upload/image failed: HTTP ${resp.code}"))
                }
                val name = JSONObject(resp.body?.string().orEmpty()).optString("name").ifBlank { filename }
                Result.success(name)
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun queryComfyCheckpoints(cleanUrl: String, config: LocalAiProviderConfig): List<String> {
        return try {
            val req = newAuthorizedRequestBuilder("$cleanUrl/object_info/CheckpointLoaderSimple", config).get().build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONObject("CheckpointLoaderSimple")
                    ?.optJSONObject("input")
                    ?.optJSONObject("required")
                    ?.optJSONArray("ckpt_name")
                    ?.optJSONArray(0) ?: return emptyList()
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { n -> n.isNotBlank() } }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Safety, Encoding & Config Helpers
    // ---------------------------------------------------------------------------------------------

    internal fun validateAuthorizedExecution(
        config: LocalAiProviderConfig,
        expectedType: LocalAiProviderType
    ): Result<String> {
        if (config.type != expectedType) {
            return Result.failure(IllegalArgumentException("Provider type mismatch: expected ${expectedType.displayName}."))
        }
        if (!config.enabled) {
            return Result.failure(IllegalStateException("${expectedType.displayName} is disabled."))
        }
        if (!config.allowDocumentUpload) {
            return Result.failure(SecurityException("Sending page data to ${expectedType.displayName} is blocked until consent is enabled."))
        }
        val cleanUrl = config.baseUrl.trim().trimEnd('/')
        if (cleanUrl.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing local server URL for ${expectedType.displayName}."))
        }
        val err = validateLocalNetworkUrl(cleanUrl)
        if (err != null) {
            return Result.failure(SecurityException(err))
        }
        return Result.success(cleanUrl)
    }

    internal fun validateLocalNetworkUrl(rawUrl: String): String? {
        return try {
            val uri = URI(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return "URL must start with http:// or https://"
            if (scheme != "http" && scheme != "https") return "Only http:// or https:// URLs are supported."
            val host = uri.host ?: return "Invalid host in URL."
            val lower = host.lowercase()
            val isLocalHost = lower == "localhost" || lower == "127.0.0.1" || lower.endsWith(".local")
            val isPrivateIp = try {
                val addr = InetAddress.getByName(host)
                addr.isSiteLocalAddress || addr.isLoopbackAddress
            } catch (_: Exception) {
                false
            }
            if (!isLocalHost && !isPrivateIp) {
                "Blocked non-local host '$host'. Optional desktop providers must be on your local network (LAN/localhost)."
            } else null
        } catch (e: Exception) {
            "Invalid URL: ${e.message}"
        }
    }

    private fun newAuthorizedRequestBuilder(url: String, config: LocalAiProviderConfig): Request.Builder {
        val builder = Request.Builder().url(url)
        if (config.apiToken.isNotBlank()) {
            builder.header("Authorization", "Bearer ${config.apiToken.trim()}")
        }
        return builder
    }

    private fun encodeBitmapToBase64Jpeg(bitmap: Bitmap, maxEdge: Int): String {
        val scale = if (maxOf(bitmap.width, bitmap.height) > maxEdge) {
            maxEdge.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
        } else 1f
        val target = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val baos = ByteArrayOutputStream()
        target.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        if (target !== bitmap) target.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private fun encodeBitmapToPng(bitmap: Bitmap): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        return baos.toByteArray()
    }

    private fun encodeBinaryMaskToPng(maskBitmap: Bitmap): ByteArray {
        val w = maskBitmap.width
        val h = maskBitmap.height
        val src = IntArray(w * h)
        maskBitmap.getPixels(src, 0, w, 0, 0, w, h)
        val dst = IntArray(w * h) { i ->
            val px = src[i]
            val hole = if (Color.alpha(px) < 250) Color.alpha(px) > 64 else Color.red(px) > 127
            if (hole) Color.WHITE else Color.BLACK
        }
        val opaque = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(dst, 0, w, 0, 0, w, h)
        }
        val bytes = encodeBitmapToPng(opaque)
        opaque.recycle()
        return bytes
    }

    private fun parseModelsResponse(type: LocalAiProviderType, body: String): List<String> {
        return try {
            when (type) {
                LocalAiProviderType.OLLAMA -> {
                    val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                }
                LocalAiProviderType.OPEN_WEBUI -> {
                    val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf { n -> n.isNotBlank() } }
                }
                else -> emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun defaultConfigs(): List<LocalAiProviderConfig> = LocalAiProviderType.entries.map { defaultConfigFor(it) }

    private fun defaultConfigFor(type: LocalAiProviderType): LocalAiProviderConfig =
        LocalAiProviderConfig(
            type = type,
            enabled = type == LocalAiProviderType.ON_DEVICE_DEFAULT,
            baseUrl = "",
            apiToken = "",
            allowDocumentUpload = false,
            preferredModel = "",
            lastStatus = if (type == LocalAiProviderType.ON_DEVICE_DEFAULT) "Active (Offline Default)" else "Disabled"
        )

    companion object {
        private const val KEY_CONFIGS = "providers_json"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val PNG_MEDIA_TYPE = "image/png".toMediaType()
    }
}
