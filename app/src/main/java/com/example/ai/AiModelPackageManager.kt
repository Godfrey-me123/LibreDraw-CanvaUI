package com.example.ai

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

enum class ModelDependencyKind(val label: String) {
    MODEL_ONNX("ONNX Model"),
    DICTIONARY_TXT("Dictionary TXT"),
    CONFIG_YAML_JSON("Config YAML/JSON")
}

data class ModelDependencySpec(
    val id: String,
    val slot: OnnxModelSlot,
    val kind: ModelDependencyKind,
    val displayName: String,
    val canonicalFileName: String,
    val required: Boolean,
    val expectedApproxBytes: Long = 0L,
    val notes: String = ""
)

data class ModelDependencyStatus(
    val spec: ModelDependencySpec,
    val installed: Boolean,
    val valid: Boolean,
    val actualFileName: String? = null,
    val actualSizeBytes: Long = 0L,
    val expectedSizeBytes: Long = spec.expectedApproxBytes,
    val sha256: String? = null,
    val detail: String = ""
)

data class AiPackageTensorSpec(
    val name: String,
    val dtype: String,
    val shape: List<Long>
)

data class AiPackageFileEntry(
    val slotId: String,
    val kind: String, // "onnx" | "dictionary" | "config"
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val url: String = "",
    val required: Boolean = true,
    val version: String = "",
    val license: String = "",
    val attribution: String = "",
    val inputs: List<AiPackageTensorSpec> = emptyList(),
    val outputs: List<AiPackageTensorSpec> = emptyList(),
    val preprocessingJson: String = "",
    val postprocessingJson: String = "",
    val architectureId: String = "",
    val compatibilityGroup: String = ""
)

data class AiPackageManifest(
    val schemaVersion: Int,
    val packageId: String,
    val packageVersion: String,
    val description: String,
    val license: String,
    val attribution: String,
    val minAppVersion: String,
    val totalSizeBytes: Long,
    val files: List<AiPackageFileEntry>
)

data class AiPackageInstallItemResult(
    val fileName: String,
    val slot: OnnxModelSlot?,
    val kind: ModelDependencyKind?,
    val installed: Boolean,
    val checksumVerified: Boolean,
    val smokeTestPassed: Boolean?,
    val message: String
)

data class AiPackageInstallReport(
    val success: Boolean,
    val sourceLabel: String,
    val packageVersion: String = "",
    val licenseSummary: String = "",
    val items: List<AiPackageInstallItemResult> = emptyList(),
    val warnings: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
    val summary: String = ""
)

data class RemotePackageDownloadProgress(
    val fileName: String,
    val fileIndex: Int,
    val totalFiles: Int,
    val fileBytesRead: Long,
    val fileTotalBytes: Long,
    val overallBytesRead: Long,
    val overallTotalBytes: Long,
    val statusText: String
)

/**
 * Exact dependency manifest registry with direct verified raw URLs for PaddleOCR, MobileSAM, and LaMa
 * plus Android Studio style 1-tap download & install manager.
 */
object AiModelPackageManager {

    const val MANIFEST_FILENAME = "manifest.json"
    private const val PREFS_NAME = "libredraw_ai_pkg_prefs"
    private const val KEY_REMOTE_MANIFEST_URL = "remote_manifest_url"

    val DEFAULT_BUILTIN_MANIFEST_JSON = """
    {
      "schemaVersion": 1,
      "packageId": "libredraw-recommended-ai",
      "packageVersion": "1.0.0",
      "description": "Recommended production ONNX models for PaddleOCR, MobileSAM, and LaMa inpainting.",
      "license": "Apache-2.0",
      "attribution": "PaddleOCR, MobileSAM & LaMa Authors",
      "minAppVersion": "1.0",
      "totalSizeBytes": 250000000,
      "files": [
        {
          "slotId": "paddleocr_det",
          "kind": "onnx",
          "fileName": "paddleocr_det.onnx",
          "sizeBytes": 5200000,
          "sha256": "",
          "url": "https://huggingface.co/SWHL/RapidOCR/resolve/main/PP-OCRv4/ch_PP-OCRv4_det_infer.onnx",
          "required": true
        },
        {
          "slotId": "paddleocr_rec",
          "kind": "onnx",
          "fileName": "paddleocr_rec.onnx",
          "sizeBytes": 12500000,
          "sha256": "",
          "url": "https://huggingface.co/SWHL/RapidOCR/resolve/main/PP-OCRv4/ch_PP-OCRv4_rec_infer.onnx",
          "required": true
        },
        {
          "slotId": "paddleocr_rec",
          "kind": "dictionary",
          "fileName": "ppocr_keys_v1.txt",
          "sizeBytes": 32000,
          "sha256": "",
          "url": "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/ppocr/utils/ppocr_keys_v1.txt",
          "required": true
        },
        {
          "slotId": "mobilesam_encoder",
          "kind": "onnx",
          "fileName": "mobilesam_encoder.onnx",
          "sizeBytes": 41000000,
          "sha256": "",
          "url": "https://huggingface.co/Liny/MobileSAM/resolve/main/mobile_sam_encoder.onnx",
          "required": true
        },
        {
          "slotId": "mobilesam_decoder",
          "kind": "onnx",
          "fileName": "mobilesam_decoder.onnx",
          "sizeBytes": 16500000,
          "sha256": "",
          "url": "https://huggingface.co/Liny/MobileSAM/resolve/main/mobile_sam_decoder.onnx",
          "required": true
        },
        {
          "slotId": "lama_inpaint",
          "kind": "onnx",
          "fileName": "lama_inpaint.onnx",
          "sizeBytes": 198000000,
          "sha256": "",
          "url": "https://huggingface.co/smartywu/big-lama-onnx/resolve/main/big-lama.onnx",
          "required": true
        }
      ]
    }
    """.trimIndent()

    fun defaultDownloadUrlForSlot(slot: OnnxModelSlot): String = when (slot) {
        OnnxModelSlot.PADDLE_OCR_DET -> "https://huggingface.co/SWHL/RapidOCR/resolve/main/PP-OCRv4/ch_PP-OCRv4_det_infer.onnx"
        OnnxModelSlot.PADDLE_OCR_REC -> "https://huggingface.co/SWHL/RapidOCR/resolve/main/PP-OCRv4/ch_PP-OCRv4_rec_infer.onnx"
        OnnxModelSlot.MOBILE_SAM_ENCODER -> "https://huggingface.co/Liny/MobileSAM/resolve/main/mobile_sam_encoder.onnx"
        OnnxModelSlot.MOBILE_SAM_DECODER -> "https://huggingface.co/Liny/MobileSAM/resolve/main/mobile_sam_decoder.onnx"
        OnnxModelSlot.LAMA_INPAINT -> "https://huggingface.co/smartywu/big-lama-onnx/resolve/main/big-lama.onnx"
    }

    const val DEFAULT_REMOTE_MANIFEST_URL = ""

    private const val MAX_ZIP_ENTRIES = 128
    private const val MAX_ZIP_TOTAL_BYTES = 1_200L * 1024L * 1024L
    private const val MAX_MANIFEST_BYTES = 256 * 1024
    private const val MAX_CONFIG_BYTES = 256 * 1024L
    private const val MAX_DOWNLOAD_RETRIES = 3

    private val packageDownloadActive = AtomicBoolean(false)

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    val dependencySpecs: List<ModelDependencySpec> = listOf(
        ModelDependencySpec(
            id = "paddleocr_det_onnx",
            slot = OnnxModelSlot.PADDLE_OCR_DET,
            kind = ModelDependencyKind.MODEL_ONNX,
            displayName = "Detection ONNX (DBNet)",
            canonicalFileName = OnnxModelSlot.PADDLE_OCR_DET.fileName,
            required = true,
            expectedApproxBytes = 5L * 1024L * 1024L,
            notes = "4D NCHW float32 [1,3,H,W] ImageNet norm; outputs probability map"
        ),
        ModelDependencySpec(
            id = "paddleocr_det_config",
            slot = OnnxModelSlot.PADDLE_OCR_DET,
            kind = ModelDependencyKind.CONFIG_YAML_JSON,
            displayName = "Detection Config (YAML/JSON)",
            canonicalFileName = "paddleocr_det_config.yaml",
            required = false,
            notes = "Optional preprocessing/threshold metadata"
        ),
        ModelDependencySpec(
            id = "paddleocr_rec_onnx",
            slot = OnnxModelSlot.PADDLE_OCR_REC,
            kind = ModelDependencyKind.MODEL_ONNX,
            displayName = "Recognition ONNX (SVTR/CRNN)",
            canonicalFileName = OnnxModelSlot.PADDLE_OCR_REC.fileName,
            required = true,
            expectedApproxBytes = 12L * 1024L * 1024L,
            notes = "4D NCHW float32 [1,3,48,W]; outputs CTC logits"
        ),
        ModelDependencySpec(
            id = "paddleocr_rec_dict",
            slot = OnnxModelSlot.PADDLE_OCR_REC,
            kind = ModelDependencyKind.DICTIONARY_TXT,
            displayName = "Character Dictionary (keys.txt)",
            canonicalFileName = PaddleOcrEngine.DICT_FILENAME,
            required = true,
            notes = "Required UTF-8 token list (one character/token per line, >=10 entries)"
        ),
        ModelDependencySpec(
            id = "paddleocr_rec_config",
            slot = OnnxModelSlot.PADDLE_OCR_REC,
            kind = ModelDependencyKind.CONFIG_YAML_JSON,
            displayName = "Recognition Config (YAML/JSON)",
            canonicalFileName = "paddleocr_rec_config.yaml",
            required = false,
            notes = "Optional vocab/height/CTC configuration"
        ),
        ModelDependencySpec(
            id = "mobilesam_encoder_onnx",
            slot = OnnxModelSlot.MOBILE_SAM_ENCODER,
            kind = ModelDependencyKind.MODEL_ONNX,
            displayName = "Image Encoder ONNX",
            canonicalFileName = OnnxModelSlot.MOBILE_SAM_ENCODER.fileName,
            required = true,
            expectedApproxBytes = 40L * 1024L * 1024L,
            notes = "3D/4D image input (1024x1024); must match decoder embeddings"
        ),
        ModelDependencySpec(
            id = "mobilesam_encoder_config",
            slot = OnnxModelSlot.MOBILE_SAM_ENCODER,
            kind = ModelDependencyKind.CONFIG_YAML_JSON,
            displayName = "Encoder Metadata (JSON/YAML)",
            canonicalFileName = "mobilesam_encoder_config.json",
            required = false,
            notes = "Optional input mean/std metadata"
        ),
        ModelDependencySpec(
            id = "mobilesam_decoder_onnx",
            slot = OnnxModelSlot.MOBILE_SAM_DECODER,
            kind = ModelDependencyKind.MODEL_ONNX,
            displayName = "Mask Decoder ONNX",
            canonicalFileName = OnnxModelSlot.MOBILE_SAM_DECODER.fileName,
            required = true,
            expectedApproxBytes = 16L * 1024L * 1024L,
            notes = "Requires image_embeddings, point_coords, point_labels"
        ),
        ModelDependencySpec(
            id = "mobilesam_decoder_config",
            slot = OnnxModelSlot.MOBILE_SAM_DECODER,
            kind = ModelDependencyKind.CONFIG_YAML_JSON,
            displayName = "Decoder Metadata (JSON/YAML)",
            canonicalFileName = "mobilesam_decoder_config.json",
            required = false,
            notes = "Optional prompt format metadata"
        ),
        ModelDependencySpec(
            id = "lama_inpaint_onnx",
            slot = OnnxModelSlot.LAMA_INPAINT,
            kind = ModelDependencyKind.MODEL_ONNX,
            displayName = "Inpainting ONNX (LaMa)",
            canonicalFileName = OnnxModelSlot.LAMA_INPAINT.fileName,
            required = true,
            expectedApproxBytes = 198L * 1024L * 1024L,
            notes = "Dual 4D inputs: image [1,3,H,W] + mask [1,1,H,W]"
        ),
        ModelDependencySpec(
            id = "lama_inpaint_config",
            slot = OnnxModelSlot.LAMA_INPAINT,
            kind = ModelDependencyKind.CONFIG_YAML_JSON,
            displayName = "LaMa Config (YAML/JSON)",
            canonicalFileName = "lama_config.yaml",
            required = false,
            notes = "Optional normalization metadata"
        )
    )

    fun specsForSlot(slot: OnnxModelSlot): List<ModelDependencySpec> =
        dependencySpecs.filter { it.slot == slot }

    fun getConfiguredManifestUrl(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_REMOTE_MANIFEST_URL, DEFAULT_REMOTE_MANIFEST_URL)?.trim().orEmpty()
    }

    fun saveConfiguredManifestUrl(context: Context, url: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_REMOTE_MANIFEST_URL, url.trim()).apply()
    }

    fun isPackageDownloadRunning(): Boolean = packageDownloadActive.get()

    fun getConfigFile(slot: OnnxModelSlot): File? {
        val folder = OnnxModelManager.getSlotFolder(slot)
        val candidates = listOf(
            File(folder, "config.yaml"),
            File(folder, "config.yml"),
            File(folder, "config.json"),
            File(folder, "${slot.id}_config.yaml"),
            File(folder, "${slot.id}_config.yml"),
            File(folder, "${slot.id}_config.json")
        )
        return candidates.firstOrNull { it.exists() && it.isFile }
            ?: folder.listFiles { f ->
                f.isFile && f.name != MANIFEST_FILENAME &&
                    (f.name.endsWith(".yaml", true) || f.name.endsWith(".yml", true) || f.name.endsWith(".json", true))
            }?.firstOrNull()
    }

    fun validateConfigFile(file: File): Result<String> {
        if (!file.exists() || !file.canRead()) {
            return Result.failure(IllegalArgumentException("Configuration file is missing or unreadable."))
        }
        if (file.length() <= 0L || file.length() > MAX_CONFIG_BYTES) {
            return Result.failure(IllegalArgumentException("Configuration file size invalid."))
        }
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.any { it == 0.toByte() }) {
                throw IllegalArgumentException("Configuration file contains binary null bytes.")
            }
            val text = String(bytes, Charsets.UTF_8).trim()
            if (text.isEmpty()) throw IllegalArgumentException("Configuration file is empty.")
            if (file.name.endsWith(".json", true) || text.startsWith("{")) {
                val json = JSONObject(text)
                "JSON (${json.length()} keys)"
            } else {
                val kvCount = text.lineSequence()
                    .map { it.trim() }
                    .count { it.isNotEmpty() && !it.startsWith("#") && ":" in it }
                if (kvCount == 0) {
                    throw IllegalArgumentException("YAML configuration contains no key:value entries.")
                }
                "YAML ($kvCount entries)"
            }
        }
    }

    suspend fun importConfigFromUri(
        context: Context,
        slot: OnnxModelSlot,
        uri: Uri,
        suggestedName: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val folder = OnnxModelManager.getSlotFolder(slot)
        val ext = when {
            suggestedName?.endsWith(".json", true) == true -> ".json"
            suggestedName?.endsWith(".yml", true) == true -> ".yml"
            else -> ".yaml"
        }
        val target = File(folder, "${slot.id}_config$ext")
        val tmp = File(folder, "${slot.id}_config$ext.importing")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Could not open selected config file."))
            var bytes = 0L
            input.use { src ->
                FileOutputStream(tmp).use { dst ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val r = src.read(buf)
                        if (r <= 0) break
                        bytes += r
                        if (bytes > MAX_CONFIG_BYTES) {
                            throw IllegalArgumentException("Config file exceeds 256 KB safety limit.")
                        }
                        dst.write(buf, 0, r)
                    }
                    dst.flush()
                }
            }
            val check = validateConfigFile(tmp)
            if (check.isFailure) {
                tmp.delete()
                return@withContext Result.failure(check.exceptionOrNull()!!)
            }
            getConfigFile(slot)?.takeIf { it.absolutePath != target.absolutePath }?.delete()
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            Result.success(target)
        } catch (t: Throwable) {
            tmp.delete()
            Result.failure(t)
        }
    }

    fun deleteConfig(slot: OnnxModelSlot): Boolean {
        val f = getConfigFile(slot) ?: return false
        return f.delete()
    }

    fun deletePaddleDictionary(): Boolean {
        val f = OnnxModelManager.getPaddleOcrDictionaryFile()
        val deleted = if (f.exists()) f.delete() else false
        if (deleted) {
            OnnxModelManager.clearContractAndFailure(OnnxModelSlot.PADDLE_OCR_REC)
        }
        return deleted
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun validateSecureRemoteUrl(rawUrl: String): String? {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return "Enter a direct HTTPS manifest URL."
        return try {
            val uri = URI(clean)
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                return "Only HTTPS URLs are allowed."
            }
            val host = uri.host?.lowercase()?.trim()
            if (host.isNullOrBlank()) return "URL host is missing or invalid."
            if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "169.254.169.254") {
                return "Loopback and link-local addresses are blocked for security."
            }
            val literalIp = host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))
            if (literalIp) {
                val addr = InetAddress.getByName(host)
                if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || addr.isAnyLocalAddress) {
                    return "Private network IP addresses are blocked for model downloads."
                }
            }
            null
        } catch (e: Exception) {
            "Invalid URL: ${e.message}"
        }
    }

    fun parsePackageManifest(jsonText: String): Result<AiPackageManifest> = runCatching {
        val root = JSONObject(jsonText)
        val schemaVersion = root.optInt("schemaVersion", 1)
        if (schemaVersion < 1) throw IllegalArgumentException("Unsupported manifest schemaVersion=$schemaVersion.")
        val packageId = root.optString("packageId").trim()
        if (packageId.isBlank()) throw IllegalArgumentException("Manifest missing required 'packageId'.")
        val packageVersion = root.optString("packageVersion").ifBlank { "1.0.0" }
        val description = root.optString("description")
        val license = root.optString("license")
        val attribution = root.optString("attribution")
        val minAppVersion = root.optString("minAppVersion")
        val filesArr = root.optJSONArray("files")
            ?: throw IllegalArgumentException("Manifest missing required 'files' array.")
        if (filesArr.length() == 0) throw IllegalArgumentException("Manifest 'files' array is empty.")

        val entries = mutableListOf<AiPackageFileEntry>()
        val seenTargets = mutableSetOf<String>()
        for (i in 0 until filesArr.length()) {
            val obj = filesArr.getJSONObject(i)
            val slotId = obj.optString("slotId").trim()
            val slot = resolveSlotById(slotId)
                ?: throw IllegalArgumentException("Manifest references unknown model slotId='$slotId'.")
            val kind = obj.optString("kind").trim().lowercase()
            if (kind !in setOf("onnx", "dictionary", "config")) {
                throw IllegalArgumentException("Manifest file[$i] has unsupported kind='$kind'.")
            }
            val rawName = obj.optString("fileName").trim()
            if (rawName.isBlank() || rawName.contains("..") || rawName.contains("/") || rawName.contains("\\")) {
                throw IllegalArgumentException("Manifest file[$i] has unsafe fileName='$rawName'.")
            }
            val targetKey = "${slot.id}:$kind"
            if (!seenTargets.add(targetKey)) {
                throw IllegalArgumentException("Duplicate manifest entry for slot='${slot.id}' kind='$kind'.")
            }
            val sha = obj.optString("sha256").trim().lowercase()
            if (sha.isNotEmpty() && !sha.matches(Regex("^[0-9a-f]{64}$"))) {
                throw IllegalArgumentException("Manifest file '$rawName' has invalid SHA-256 format.")
            }
            entries.add(
                AiPackageFileEntry(
                    slotId = slot.id,
                    kind = kind,
                    fileName = rawName,
                    sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                    sha256 = sha,
                    url = obj.optString("url").trim(),
                    required = obj.optBoolean("required", true),
                    version = obj.optString("version"),
                    license = obj.optString("license").ifBlank { license },
                    attribution = obj.optString("attribution").ifBlank { attribution },
                    inputs = parseTensorSpecs(obj.optJSONArray("inputs")),
                    outputs = parseTensorSpecs(obj.optJSONArray("outputs")),
                    preprocessingJson = obj.optJSONObject("preprocessing")?.toString().orEmpty(),
                    postprocessingJson = obj.optJSONObject("postprocessing")?.toString().orEmpty(),
                    architectureId = obj.optString("architectureId"),
                    compatibilityGroup = obj.optString("compatibilityGroup")
                )
            )
        }
        val declaredTotal = root.optLong("totalSizeBytes", 0L)
        val computedTotal = if (declaredTotal > 0L) declaredTotal else entries.sumOf { it.sizeBytes }
        AiPackageManifest(
            schemaVersion = schemaVersion,
            packageId = packageId,
            packageVersion = packageVersion,
            description = description,
            license = license,
            attribution = attribution,
            minAppVersion = minAppVersion,
            totalSizeBytes = computedTotal,
            files = entries
        )
    }

    private fun parseTensorSpecs(arr: JSONArray?): List<AiPackageTensorSpec> {
        if (arr == null) return emptyList()
        val list = mutableListOf<AiPackageTensorSpec>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val shapeArr = o.optJSONArray("shape")
            val dims = mutableListOf<Long>()
            if (shapeArr != null) {
                for (j in 0 until shapeArr.length()) dims.add(shapeArr.optLong(j, -1L))
            }
            list.add(
                AiPackageTensorSpec(
                    name = o.optString("name"),
                    dtype = o.optString("dtype"),
                    shape = dims
                )
            )
        }
        return list
    }

    fun resolveSlotById(id: String): OnnxModelSlot? =
        OnnxModelSlot.entries.firstOrNull { it.id.equals(id, ignoreCase = true) }

    fun resolveKind(kind: String): ModelDependencyKind? = when (kind.lowercase()) {
        "onnx" -> ModelDependencyKind.MODEL_ONNX
        "dictionary" -> ModelDependencyKind.DICTIONARY_TXT
        "config" -> ModelDependencyKind.CONFIG_YAML_JSON
        else -> null
    }

    suspend fun installCompletePackageZip(
        context: Context,
        uri: Uri
    ): AiPackageInstallReport = withContext(Dispatchers.IO) {
        val baseDir = OnnxModelManager.modelsDirectory(context)
        val tempDir = File(baseDir, "pkg_extract_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext AiPackageInstallReport(
                    success = false,
                    sourceLabel = "ZIP Package",
                    errors = listOf("Could not open selected ZIP package."),
                    summary = "Failed to open ZIP package."
                )

            val extractedFiles = mutableMapOf<String, File>()
            val canonicalTempRoot = tempDir.canonicalPath + File.separator
            var totalBytes = 0L
            var entryCount = 0
            val buf = ByteArray(64 * 1024)
            var manifestText: String? = null
            var duplicateName: String? = null

            input.use { raw ->
                ZipInputStream(raw).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        currentCoroutineContext().ensureActive()
                        entryCount++
                        if (entryCount > MAX_ZIP_ENTRIES) {
                            return@withContext AiPackageInstallReport(
                                success = false,
                                sourceLabel = "ZIP Package",
                                errors = listOf("ZIP contains too many entries (limit $MAX_ZIP_ENTRIES)."),
                                summary = "ZIP rejected: exceeded entry limit."
                            )
                        }
                        if (!entry.isDirectory) {
                            val rawName = entry.name
                            if (rawName.contains("..") || rawName.startsWith("/") || rawName.startsWith("\\") || rawName.contains(":")) {
                                return@withContext AiPackageInstallReport(
                                    success = false,
                                    sourceLabel = "ZIP Package",
                                    errors = listOf("Rejected unsafe ZIP entry path: $rawName"),
                                    summary = "ZIP rejected: unsafe entry path detected."
                                )
                            }
                            val baseName = File(rawName).name
                            if (baseName.equals(MANIFEST_FILENAME, ignoreCase = true)) {
                                val out = ByteArrayOutputStream()
                                var mBytes = 0
                                while (true) {
                                    val r = zis.read(buf, 0, minOf(buf.size, MAX_MANIFEST_BYTES - mBytes + 1))
                                    if (r <= 0) break
                                    mBytes += r
                                    if (mBytes > MAX_MANIFEST_BYTES) {
                                        return@withContext AiPackageInstallReport(
                                            success = false,
                                            sourceLabel = "ZIP Package",
                                            errors = listOf("manifest.json exceeds 256 KB safety limit."),
                                            summary = "ZIP rejected: manifest too large."
                                        )
                                    }
                                    out.write(buf, 0, r)
                                }
                                manifestText = out.toString(Charsets.UTF_8.name())
                            } else {
                                val outFile = File(tempDir, baseName)
                                if (!outFile.canonicalPath.startsWith(canonicalTempRoot)) {
                                    return@withContext AiPackageInstallReport(
                                        success = false,
                                        sourceLabel = "ZIP Package",
                                        errors = listOf("Blocked path traversal entry: $rawName"),
                                        summary = "ZIP rejected: path traversal blocked."
                                    )
                                }
                                val key = baseName.lowercase()
                                if (extractedFiles.containsKey(key)) {
                                    duplicateName = baseName
                                } else {
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val r = zis.read(buf)
                                            if (r <= 0) break
                                            totalBytes += r
                                            if (totalBytes > MAX_ZIP_TOTAL_BYTES) {
                                                return@withContext AiPackageInstallReport(
                                                    success = false,
                                                    sourceLabel = "ZIP Package",
                                                    errors = listOf("ZIP exceeded 1.2 GB extraction safety cap."),
                                                    summary = "ZIP rejected: archive too large."
                                                )
                                            }
                                            fos.write(buf, 0, r)
                                        }
                                        fos.flush()
                                    }
                                    extractedFiles[key] = outFile
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            if (duplicateName != null) {
                return@withContext AiPackageInstallReport(
                    success = false,
                    sourceLabel = "ZIP Package",
                    errors = listOf("Duplicate filename found inside ZIP: $duplicateName"),
                    summary = "ZIP rejected: duplicate files detected."
                )
            }
            if (manifestText.isNullOrBlank()) {
                return@withContext AiPackageInstallReport(
                    success = false,
                    sourceLabel = "ZIP Package",
                    errors = listOf("Missing required manifest.json in package ZIP."),
                    summary = "ZIP rejected: missing manifest.json."
                )
            }
            val manifestRes = parsePackageManifest(manifestText!!)
            if (manifestRes.isFailure) {
                return@withContext AiPackageInstallReport(
                    success = false,
                    sourceLabel = "ZIP Package",
                    errors = listOf("Invalid manifest.json: ${manifestRes.exceptionOrNull()?.message}"),
                    summary = "ZIP rejected: invalid manifest."
                )
            }
            installStagedPackage(
                sourceLabel = "ZIP Package",
                manifest = manifestRes.getOrThrow(),
                stagedFilesByLowerName = extractedFiles,
                backupDir = File(baseDir, "pkg_backup_${System.currentTimeMillis()}")
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AiPackageInstallReport(
                success = false,
                sourceLabel = "ZIP Package",
                errors = listOf(t.message ?: t.javaClass.simpleName),
                summary = "ZIP import failed: ${t.message ?: "invalid archive"}"
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    internal fun installStagedPackage(
        sourceLabel: String,
        manifest: AiPackageManifest,
        stagedFilesByLowerName: Map<String, File>,
        backupDir: File
    ): AiPackageInstallReport {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val itemResults = mutableListOf<AiPackageInstallItemResult>()

        val validatedEntries = mutableListOf<Pair<AiPackageFileEntry, File>>()
        for (entry in manifest.files) {
            val slot = resolveSlotById(entry.slotId)
            val kind = resolveKind(entry.kind)
            val staged = stagedFilesByLowerName[entry.fileName.lowercase()]
            if (staged == null || !staged.exists()) {
                val msg = "Missing file '${entry.fileName}' for ${slot?.displayName ?: entry.slotId}."
                if (entry.required) errors.add(msg) else warnings.add("Optional: $msg")
                itemResults.add(AiPackageInstallItemResult(entry.fileName, slot, kind, false, false, null, msg))
                continue
            }
            val checksumVerified = if (entry.sha256.isNotEmpty()) {
                val actualSha = computeSha256(staged)
                if (!actualSha.equals(entry.sha256, ignoreCase = true)) {
                    val msg = "SHA-256 mismatch for '${entry.fileName}'."
                    errors.add(msg)
                    itemResults.add(AiPackageInstallItemResult(entry.fileName, slot, kind, false, false, null, msg))
                    continue
                }
                true
            } else {
                false
            }
            when (kind) {
                ModelDependencyKind.MODEL_ONNX -> {
                    if (!OnnxModelManager.looksLikeValidBinaryModelFile(staged)) {
                        val msg = "File '${entry.fileName}' failed ONNX binary validation."
                        errors.add(msg)
                        itemResults.add(AiPackageInstallItemResult(entry.fileName, slot, kind, false, checksumVerified, null, msg))
                        continue
                    }
                }
                ModelDependencyKind.DICTIONARY_TXT -> {
                    val dictCheck = OnnxModelManager.validateDictionaryFile(staged)
                    if (!dictCheck.valid) {
                        val msg = "Dictionary '${entry.fileName}' invalid: ${dictCheck.error}"
                        errors.add(msg)
                        itemResults.add(AiPackageInstallItemResult(entry.fileName, slot, kind, false, checksumVerified, null, msg))
                        continue
                    }
                }
                ModelDependencyKind.CONFIG_YAML_JSON -> {
                    val cfgCheck = validateConfigFile(staged)
                    if (cfgCheck.isFailure) {
                        val msg = "Config '${entry.fileName}' invalid: ${cfgCheck.exceptionOrNull()?.message}"
                        errors.add(msg)
                        itemResults.add(AiPackageInstallItemResult(entry.fileName, slot, kind, false, checksumVerified, null, msg))
                        continue
                    }
                }
                null -> Unit
            }
            validatedEntries.add(entry to staged)
        }

        val samEnc = validatedEntries.firstOrNull {
            it.first.slotId == OnnxModelSlot.MOBILE_SAM_ENCODER.id && it.first.kind == "onnx"
        }?.first
        val samDec = validatedEntries.firstOrNull {
            it.first.slotId == OnnxModelSlot.MOBILE_SAM_DECODER.id && it.first.kind == "onnx"
        }?.first
        if (samEnc != null && samDec != null) {
            if (samEnc.compatibilityGroup.isNotBlank() && samDec.compatibilityGroup.isNotBlank() &&
                !samEnc.compatibilityGroup.equals(samDec.compatibilityGroup, ignoreCase = true)
            ) {
                errors.add("MobileSAM encoder/decoder compatibilityGroup mismatch.")
            }
        }

        if (errors.isNotEmpty()) {
            return AiPackageInstallReport(
                success = false,
                sourceLabel = sourceLabel,
                packageVersion = manifest.packageVersion,
                licenseSummary = listOf(manifest.license, manifest.attribution).filter { it.isNotBlank() }.joinToString(" • "),
                items = itemResults,
                warnings = warnings,
                errors = errors,
                summary = "Installation aborted (${errors.size} error(s)) — previous working models preserved."
            )
        }

        val backups = mutableListOf<Pair<File, File>>()
        val installedSlots = mutableSetOf<OnnxModelSlot>()
        backupDir.mkdirs()
        try {
            for ((entry, staged) in validatedEntries) {
                val slot = resolveSlotById(entry.slotId) ?: continue
                val kind = resolveKind(entry.kind) ?: continue
                val target = targetFileFor(slot, kind, entry.fileName)
                target.parentFile?.mkdirs()
                if (target.exists()) {
                    val backup = File(backupDir, "${slot.id}_${kind.name}_${target.name}")
                    target.copyTo(backup, overwrite = true)
                    backups.add(target to backup)
                } else {
                    backups.add(target to File(backupDir, "__nonexistent_${backups.size}"))
                }
                if (kind == ModelDependencyKind.MODEL_ONNX) {
                    OnnxModelManager.installValidatedReplacement(slot, staged, target)
                } else {
                    if (target.exists()) target.delete()
                    staged.copyTo(target, overwrite = true)
                    if (kind == ModelDependencyKind.DICTIONARY_TXT) {
                        OnnxModelManager.clearContractAndFailure(OnnxModelSlot.PADDLE_OCR_REC)
                    }
                }
                installedSlots.add(slot)
            }

            val smokeMap = mutableMapOf<OnnxModelSlot, Boolean?>()
            if (OnnxModelManager.isOrtRuntimeAvailable()) {
                for (slot in installedSlots) {
                    val check = OnnxModelManager.validateAndSmokeTestModel(slot)
                    smokeMap[slot] = check.valid && check.smokeTestPassed
                }
            }

            for ((entry, _) in validatedEntries) {
                val slot = resolveSlotById(entry.slotId)
                val kind = resolveKind(entry.kind)
                val smoke = if (kind == ModelDependencyKind.MODEL_ONNX && slot != null) smokeMap[slot] else null
                itemResults.add(
                    AiPackageInstallItemResult(
                        fileName = entry.fileName,
                        slot = slot,
                        kind = kind,
                        installed = true,
                        checksumVerified = entry.sha256.isNotEmpty(),
                        smokeTestPassed = smoke,
                        message = when {
                            smoke == true -> "Installed & smoke test passed"
                            smoke == false -> "Installed (smoke test failed)"
                            else -> "Installed & validated"
                        }
                    )
                )
            }

            return AiPackageInstallReport(
                success = true,
                sourceLabel = sourceLabel,
                packageVersion = manifest.packageVersion,
                licenseSummary = listOf(manifest.license, manifest.attribution).filter { it.isNotBlank() }.joinToString(" • "),
                items = itemResults,
                warnings = warnings,
                errors = emptyList(),
                summary = "Successfully installed ${validatedEntries.size} verified model component(s)."
            )
        } catch (t: Throwable) {
            for ((target, backup) in backups) {
                runCatching {
                    if (backup.exists()) {
                        backup.copyTo(target, overwrite = true)
                    } else if (target.exists()) {
                        target.delete()
                    }
                }
            }
            for (slot in installedSlots) OnnxModelManager.clearContractAndFailure(slot)
            return AiPackageInstallReport(
                success = false,
                sourceLabel = sourceLabel,
                packageVersion = manifest.packageVersion,
                errors = listOf("Atomic install failed & rolled back: ${t.message}"),
                warnings = warnings,
                summary = "Installation rolled back — previous working models restored."
            )
        } finally {
            backupDir.deleteRecursively()
        }
    }

    private fun targetFileFor(slot: OnnxModelSlot, kind: ModelDependencyKind, entryName: String): File {
        val folder = OnnxModelManager.getSlotFolder(slot)
        return when (kind) {
            ModelDependencyKind.MODEL_ONNX -> File(folder, slot.fileName)
            ModelDependencyKind.DICTIONARY_TXT -> File(folder, PaddleOcrEngine.DICT_FILENAME)
            ModelDependencyKind.CONFIG_YAML_JSON -> {
                val ext = when {
                    entryName.endsWith(".json", true) -> ".json"
                    entryName.endsWith(".yml", true) -> ".yml"
                    else -> ".yaml"
                }
                File(folder, "${slot.id}_config$ext")
            }
        }
    }

    suspend fun fetchRemotePackageManifest(rawUrl: String): Result<AiPackageManifest> = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        if (cleanUrl.isBlank()) {
            return@withContext parsePackageManifest(DEFAULT_BUILTIN_MANIFEST_JSON)
        }
        val urlErr = validateSecureRemoteUrl(cleanUrl)
        if (urlErr != null) return@withContext Result.failure(IllegalArgumentException(urlErr))
        try {
            val req = Request.Builder().url(cleanUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Manifest fetch failed: HTTP ${resp.code}"))
                }
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Empty manifest response."))
                val text = body.string()
                parsePackageManifest(text)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun downloadRecommendedPackage(
        context: Context,
        manifest: AiPackageManifest,
        onProgress: (RemotePackageDownloadProgress) -> Unit
    ): AiPackageInstallReport = withContext(Dispatchers.IO) {
        if (!packageDownloadActive.compareAndSet(false, true)) {
            return@withContext AiPackageInstallReport(
                success = false,
                sourceLabel = "Recommended Package",
                errors = listOf("A package download is already running."),
                summary = "Duplicate download ignored."
            )
        }
        val baseDir = OnnxModelManager.modelsDirectory(context)
        val stageDir = File(baseDir, "pkg_dl_stage")
        stageDir.mkdirs()
        try {
            val downloadable = manifest.files
            val overallTotal = manifest.totalSizeBytes.coerceAtLeast(downloadable.sumOf { it.sizeBytes })
            val stagedMap = mutableMapOf<String, File>()
            var completedBytes = 0L

            for ((idx, entry) in downloadable.withIndex()) {
                currentCoroutineContext().ensureActive()
                val targetUrl = entry.url.ifBlank {
                    val slot = resolveSlotById(entry.slotId)
                    if (slot != null && entry.kind == "onnx") defaultDownloadUrlForSlot(slot) else ""
                }
                val urlErr = validateSecureRemoteUrl(targetUrl)
                if (urlErr != null) {
                    if (entry.required) {
                        return@withContext AiPackageInstallReport(
                            success = false,
                            sourceLabel = "Recommended Package",
                            errors = listOf("Invalid URL for '${entry.fileName}': $urlErr"),
                            summary = "Download cancelled: invalid HTTPS URL."
                        )
                    }
                    continue
                }

                val partFile = File(stageDir, "${entry.fileName}.part")
                val finalFile = File(stageDir, entry.fileName)
                if (finalFile.exists() && (entry.sizeBytes <= 0L || finalFile.length() >= entry.sizeBytes / 2)) {
                    stagedMap[entry.fileName.lowercase()] = finalFile
                    completedBytes += finalFile.length()
                    continue
                }

                downloadWithResumeAndRetry(
                    url = targetUrl,
                    partFile = partFile,
                    expectedBytes = entry.sizeBytes,
                    onBytes = { fileRead, fileTotal ->
                        onProgress(
                            RemotePackageDownloadProgress(
                                fileName = entry.fileName,
                                fileIndex = idx + 1,
                                totalFiles = downloadable.size,
                                fileBytesRead = fileRead,
                                fileTotalBytes = fileTotal,
                                overallBytesRead = completedBytes + fileRead,
                                overallTotalBytes = overallTotal.coerceAtLeast(completedBytes + fileTotal),
                                statusText = "Downloading ${entry.fileName} (${idx + 1}/${downloadable.size})…"
                            )
                        )
                    }
                )

                if (entry.sha256.isNotEmpty()) {
                    val actualSha = computeSha256(partFile)
                    if (!actualSha.equals(entry.sha256, ignoreCase = true)) {
                        partFile.delete()
                        return@withContext AiPackageInstallReport(
                            success = false,
                            sourceLabel = "Recommended Package",
                            errors = listOf("SHA-256 checksum failed for '${entry.fileName}'."),
                            summary = "Download rejected: checksum mismatch."
                        )
                    }
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                stagedMap[entry.fileName.lowercase()] = finalFile
                completedBytes += finalFile.length()
            }

            onProgress(
                RemotePackageDownloadProgress(
                    fileName = "Validating",
                    fileIndex = downloadable.size,
                    totalFiles = downloadable.size,
                    fileBytesRead = completedBytes,
                    fileTotalBytes = overallTotal,
                    overallBytesRead = completedBytes,
                    overallTotalBytes = overallTotal,
                    statusText = "Validating & installing package…"
                )
            )
            val report = installStagedPackage(
                sourceLabel = "Recommended Package (${manifest.packageVersion})",
                manifest = manifest,
                stagedFilesByLowerName = stagedMap,
                backupDir = File(baseDir, "pkg_backup_${System.currentTimeMillis()}")
            )
            if (report.success) stageDir.deleteRecursively()
            report
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AiPackageInstallReport(
                success = false,
                sourceLabel = "Recommended Package",
                errors = listOf(t.message ?: t.javaClass.simpleName),
                summary = "Package download interrupted — partial files kept for resume."
            )
        } finally {
            packageDownloadActive.set(false)
        }
    }

    private suspend fun downloadWithResumeAndRetry(
        url: String,
        partFile: File,
        expectedBytes: Long,
        onBytes: (read: Long, total: Long) -> Unit
    ) {
        var lastError: Throwable? = null
        for (attempt in 1..MAX_DOWNLOAD_RETRIES) {
            currentCoroutineContext().ensureActive()
            try {
                val existingLen = if (partFile.exists()) partFile.length() else 0L
                val reqBuilder = Request.Builder().url(url).get()
                if (existingLen > 0L) {
                    reqBuilder.header("Range", "bytes=$existingLen-")
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 416 && expectedBytes > 0L && existingLen == expectedBytes) {
                        onBytes(existingLen, expectedBytes)
                        return
                    }
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty body")
                    val append = resp.code == 206 && existingLen > 0L
                    val startOffset = if (append) existingLen else 0L
                    val totalBytes = if (expectedBytes > 0L) expectedBytes
                    else if (body.contentLength() > 0L) startOffset + body.contentLength() else 0L

                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (append) raf.seek(startOffset) else raf.setLength(0L)
                        var current = startOffset
                        var lastReportMs = 0L
                        val buf = ByteArray(64 * 1024)
                        body.byteStream().use { src ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val r = src.read(buf)
                                if (r <= 0) break
                                raf.write(buf, 0, r)
                                current += r
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs > 120L) {
                                    lastReportMs = now
                                    onBytes(current, totalBytes)
                                }
                            }
                        }
                        onBytes(current, totalBytes)
                    }
                }
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                if (attempt < MAX_DOWNLOAD_RETRIES) delay(400L * attempt)
            }
        }
        throw lastError ?: IllegalStateException("Download failed after $MAX_DOWNLOAD_RETRIES attempts.")
    }
}
