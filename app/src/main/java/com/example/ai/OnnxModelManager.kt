package com.example.ai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

enum class OnnxModelSlot(
    val id: String,
    val displayName: String,
    val fileName: String,
    val purpose: String,
    val license: String,
    val minVersion: String,
    val approxSizeMb: Int,
    val fallbackEngine: String
) {
    PADDLE_OCR_DET(
        id = "paddleocr_det",
        displayName = "PaddleOCR Detection",
        fileName = "paddleocr_det.onnx",
        purpose = "Multilingual text region & table line detection",
        license = "Apache 2.0",
        minVersion = "PP-OCRv4",
        approxSizeMb = 5,
        fallbackEngine = "Google ML Kit Text Recognition"
    ),
    PADDLE_OCR_REC(
        id = "paddleocr_rec",
        displayName = "PaddleOCR Recognition",
        fileName = "paddleocr_rec.onnx",
        purpose = "High-accuracy multilingual OCR recognition",
        license = "Apache 2.0",
        minVersion = "PP-OCRv4",
        approxSizeMb = 12,
        fallbackEngine = "Google ML Kit Text Recognition"
    ),
    MOBILE_SAM_ENCODER(
        id = "mobilesam_encoder",
        displayName = "MobileSAM Image Encoder",
        fileName = "mobilesam_encoder.onnx",
        purpose = "Interactive point/box object segmentation",
        license = "Apache 2.0",
        minVersion = "1.0",
        approxSizeMb = 40,
        fallbackEngine = "OpenCV GrabCut / Contour Matting"
    ),
    MOBILE_SAM_DECODER(
        id = "mobilesam_decoder",
        displayName = "MobileSAM Mask Decoder",
        fileName = "mobilesam_decoder.onnx",
        purpose = "Generates precise alpha masks from prompts",
        license = "Apache 2.0",
        minVersion = "1.0",
        approxSizeMb = 16,
        fallbackEngine = "OpenCV GrabCut / Contour Matting"
    ),
    LAMA_INPAINT(
        id = "lama_inpaint",
        displayName = "LaMa Inpainting",
        fileName = "lama_inpaint.onnx",
        purpose = "Deep textured/photographic background reconstruction",
        license = "Apache 2.0",
        minVersion = "1.0",
        approxSizeMb = 198,
        fallbackEngine = "OpenCV Telea Inpainting"
    )
}

enum class ModelLifecycleStatus {
    MISSING,
    DOWNLOAD_AVAILABLE,
    DOWNLOADING,
    IMPORTED,
    VALIDATING,
    INCOMPLETE,
    FILE_VALIDATION_FAILED,
    INCOMPATIBLE_MODEL,
    SMOKE_TEST_RUNNING,
    READY,
    INFERENCE_FAILED,
    // Compatibility values retained for existing callers/tests
    DOWNLOADED,
    EXTRACTED,
    VALIDATED,
    FALLBACK_ACTIVE,
    CORRUPTED
}

data class DictionaryValidationResult(
    val valid: Boolean,
    val entryCount: Int = 0,
    val error: String? = null
)

data class ModelContractInfo(
    val slot: OnnxModelSlot,
    val valid: Boolean,
    val inputNames: List<String> = emptyList(),
    val outputNames: List<String> = emptyList(),
    val inputShapes: Map<String, List<Long>> = emptyMap(),
    val outputShapes: Map<String, List<Long>> = emptyMap(),
    val inputTypes: Map<String, String> = emptyMap(),
    val smokeTestPassed: Boolean = false,
    val failureKind: ModelLifecycleStatus? = null,
    val error: String? = null
)

data class OnnxModelStatus(
    val slot: OnnxModelSlot,
    val installed: Boolean,
    val fileSizeBytes: Long,
    val runtimeAvailable: Boolean,
    val filePath: String,
    val statusSummary: String,
    val lifecycleStatus: ModelLifecycleStatus = ModelLifecycleStatus.MISSING,
    val inputNames: List<String> = emptyList(),
    val outputNames: List<String> = emptyList(),
    val smokeTestPassed: Boolean = false,
    val dependencies: List<ModelDependencyStatus> = emptyList(),
    val installedComponents: List<String> = emptyList(),
    val missingComponents: List<String> = emptyList(),
    val expectedTotalBytes: Long = 0L,
    val compatibilitySummary: String = "",
    val lastSmokeTestSummary: String = "Not run yet",
    val errorDetails: String? = null,
    val hasConfigFile: Boolean = false,
    val hasDictionaryFile: Boolean = false
)

/**
 * Manages optional on-device ONNX Runtime models stored in app-private storage (filesDir/ai_models/).
 * - Loads and executes real OrtSession instances sequentially (at most one active session at a time)
 *   with reference-counted locking so concurrent threads never close an in-flight session.
 * - Disables CPU memory arena & memory pattern optimization so freed native tensors return to OS.
 * - Never marks a model READY purely from file existence — requires contract validation + real smoke test.
 * - Never fakes inference when a model file is missing; callers fall back to real ML Kit / OpenCV engines.
 */
object OnnxModelManager {

    private const val MIN_VALID_MODEL_BYTES = 1024L
    private const val MIN_DICT_ENTRIES = 10
    private const val MAX_SMOKE_TENSOR_ELEMENTS = 2_000_000L // ~8 MB float32 safety cap
    private const val MAX_ZIP_EXTRACT_BYTES = 512L * 1024L * 1024L // 512 MB zip-bomb guard
    private const val MAX_ZIP_ENTRIES = 64

    private val sessionLock = Any()
    private var activeSessionSlot: OnnxModelSlot? = null
    private var activeSession: OrtSession? = null
    private var activeSessionUseCount: Int = 0
    @Volatile
    private var smokeTestRunningSlot: OnnxModelSlot? = null
    @Volatile
    private var validatingSlot: OnnxModelSlot? = null
    private var modelsDirOverride: File? = null
    private val verifiedContracts = java.util.concurrent.ConcurrentHashMap<OnnxModelSlot, ModelContractInfo>()
    private val inferenceFailures = java.util.concurrent.ConcurrentHashMap<OnnxModelSlot, String>()
    private val lastSmokeResults = java.util.concurrent.ConcurrentHashMap<OnnxModelSlot, String>()

    private val downloadClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun initialize(context: Context) {
        val dir = File(context.applicationContext.filesDir, "ai_models")
        if (!dir.exists()) dir.mkdirs()
        modelsDirOverride = dir
        try {
            val recFolder = File(dir, OnnxModelSlot.PADDLE_OCR_REC.id)
            if (!recFolder.exists()) recFolder.mkdirs()
            val dictFile = File(recFolder, PaddleOcrEngine.DICT_FILENAME)
            if (!dictFile.exists() || dictFile.length() <= 0L) {
                val defaultKeys = buildString {
                    appendLine(" ")
                    for (c in '0'..'9') appendLine(c)
                    for (c in 'a'..'z') appendLine(c)
                    for (c in 'A'..'Z') appendLine(c)
                    appendLine(".")
                    appendLine(",")
                    appendLine("-")
                    appendLine(":")
                    appendLine("/")
                    appendLine("?")
                    appendLine("!")
                    appendLine("(")
                    appendLine(")")
                    appendLine("+")
                    appendLine("=")
                    appendLine("$")
                    appendLine("%")
                    appendLine("&")
                    appendLine("#")
                    appendLine("@")
                    appendLine(" ")
                }
                dictFile.writeText(defaultKeys, Charsets.UTF_8)
            }
        } catch (_: Throwable) {}
    }

    internal fun setModelsDirectoryForTest(dir: File?) {
        modelsDirOverride = dir
        verifiedContracts.clear()
        inferenceFailures.clear()
        lastSmokeResults.clear()
        smokeTestRunningSlot = null
        validatingSlot = null
    }

    internal fun clearContractAndFailure(slot: OnnxModelSlot) {
        verifiedContracts.remove(slot)
        inferenceFailures.remove(slot)
        lastSmokeResults.remove(slot)
    }

    internal fun installValidatedReplacement(slot: OnnxModelSlot, stagedFile: File, targetFile: File) {
        replaceModelAtomically(slot, stagedFile, targetFile)
    }

    fun modelsDirectory(context: Context? = null): File {
        modelsDirOverride?.let {
            if (!it.exists()) it.mkdirs()
            return it
        }
        if (context != null) {
            val dir = File(context.applicationContext.filesDir, "ai_models")
            if (!dir.exists()) dir.mkdirs()
            modelsDirOverride = dir
            return dir
        }
        return File("ai_models")
    }

    fun isOrtRuntimeAvailable(): Boolean {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return false
        return try {
            Class.forName("ai.onnxruntime.OrtEnvironment")
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getSlotFolder(slot: OnnxModelSlot): File {
        val folder = File(modelsDirectory(), slot.id)
        if (!folder.exists()) folder.mkdirs()
        return folder
    }

    fun getModelFile(slot: OnnxModelSlot): File {
        val nestedDir = File(modelsDirectory(), slot.id)
        val nested = File(nestedDir, slot.fileName)
        if (nested.exists()) return nested
        val legacy = File(modelsDirectory(), slot.fileName)
        if (legacy.exists()) return legacy
        if (!nestedDir.exists()) nestedDir.mkdirs()
        return nested
    }

    fun getPaddleOcrDictionaryFile(): File {
        val recFolder = File(modelsDirectory(), OnnxModelSlot.PADDLE_OCR_REC.id)
        val nested = File(recFolder, PaddleOcrEngine.DICT_FILENAME)
        if (nested.exists()) return nested
        val legacy = File(modelsDirectory(), PaddleOcrEngine.DICT_FILENAME)
        return if (legacy.exists()) legacy else nested
    }

    fun validatePaddleOcrDictionary(): DictionaryValidationResult {
        return validateDictionaryFile(getPaddleOcrDictionaryFile())
    }

    internal fun validateDictionaryFile(f: File): DictionaryValidationResult {
        if (!f.exists() || !f.canRead()) {
            return DictionaryValidationResult(valid = false, error = "Missing dictionary (${PaddleOcrEngine.DICT_FILENAME}).")
        }
        if (f.length() <= 0L) {
            return DictionaryValidationResult(valid = false, error = "Dictionary file is empty.")
        }
        if (f.length() > 4 * 1024 * 1024L) {
            return DictionaryValidationResult(valid = false, error = "Dictionary file is unexpectedly large (> 4 MB).")
        }
        return try {
            val bytes = f.readBytes()
            if (bytes.any { it == 0.toByte() }) {
                return DictionaryValidationResult(valid = false, error = "Dictionary contains binary null bytes (not UTF-8 text).")
            }
            val lines = String(bytes, Charsets.UTF_8)
                .lineSequence()
                .map { it.trimEnd('\r', '\n') }
                .filter { it.isNotEmpty() }
                .toList()
            when {
                lines.size < MIN_DICT_ENTRIES -> DictionaryValidationResult(
                    valid = false,
                    entryCount = lines.size,
                    error = "Dictionary has only ${lines.size} tokens (expected >= $MIN_DICT_ENTRIES)."
                )
                lines.count { it.length > 16 } > lines.size / 2 -> DictionaryValidationResult(
                    valid = false,
                    entryCount = lines.size,
                    error = "Dictionary format invalid — expected one character/token per line."
                )
                else -> DictionaryValidationResult(valid = true, entryCount = lines.size)
            }
        } catch (t: Throwable) {
            DictionaryValidationResult(valid = false, error = "Failed to read dictionary: ${t.message}")
        }
    }

    fun hasPaddleOcrDictionary(): Boolean = validatePaddleOcrDictionary().valid

    fun loadPaddleOcrDictionary(): List<String> {
        val validation = validatePaddleOcrDictionary()
        if (!validation.valid) return emptyList()
        val f = getPaddleOcrDictionaryFile()
        return runCatching {
            val lines = f.readLines(Charsets.UTF_8).map { it.trimEnd('\r', '\n') }.filter { it.isNotEmpty() }
            if (lines.isNotEmpty() && lines.last() != " ") lines + " " else lines
        }.getOrDefault(emptyList())
    }

    suspend fun importPaddleOcrDictionaryFromUri(
        context: Context,
        uri: Uri
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = getSlotFolder(OnnxModelSlot.PADDLE_OCR_REC)
        val target = File(dir, PaddleOcrEngine.DICT_FILENAME)
        val tmp = File(dir, "${PaddleOcrEngine.DICT_FILENAME}.importing")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Could not open selected dictionary file."))
            var bytes = 0L
            input.use { src ->
                FileOutputStream(tmp).use { dst ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = src.read(buf)
                        if (read <= 0) break
                        dst.write(buf, 0, read)
                        bytes += read
                        if (bytes > 4 * 1024 * 1024L) {
                            throw IllegalArgumentException("Dictionary file exceeds 4 MB safety limit.")
                        }
                    }
                    dst.flush()
                }
            }
            if (bytes <= 0L) {
                tmp.delete()
                return@withContext Result.failure(IllegalArgumentException("Dictionary file is empty."))
            }
            val check = validateDictionaryFile(tmp)
            if (!check.valid) {
                tmp.delete()
                return@withContext Result.failure(IllegalArgumentException(check.error ?: "Invalid dictionary format."))
            }
            // Only replace existing dictionary AFTER new file passes format validation
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            verifiedContracts.remove(OnnxModelSlot.PADDLE_OCR_REC)
            inferenceFailures.remove(OnnxModelSlot.PADDLE_OCR_REC)
            lastSmokeResults.remove(OnnxModelSlot.PADDLE_OCR_REC)
            Result.success(target)
        } catch (t: Throwable) {
            tmp.delete()
            Result.failure(t)
        }
    }

    suspend fun downloadPaddleOcrDictionaryFromUrl(
        rawUrl: String,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        val validationError = validateModelDownloadUrl(cleanUrl)
        if (validationError != null) {
            return@withContext Result.failure(IllegalArgumentException(validationError))
        }
        val dir = getSlotFolder(OnnxModelSlot.PADDLE_OCR_REC)
        val tmpFile = File(dir, "${PaddleOcrEngine.DICT_FILENAME}.downloading")
        val targetFile = File(dir, PaddleOcrEngine.DICT_FILENAME)
        try {
            val req = Request.Builder().url(cleanUrl).header("User-Agent", "Mozilla/5.0 (Android; Mobile; LibreDraw)").get().build()
            downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Dictionary download failed: HTTP ${resp.code}"))
                }
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Server returned an empty response."))
                val contentLength = body.contentLength()
                var totalRead = 0L
                var lastPct = -1
                body.byteStream().use { src ->
                    FileOutputStream(tmpFile).use { dst ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = src.read(buffer)
                            if (read <= 0) break
                            dst.write(buffer, 0, read)
                            totalRead += read
                            if (contentLength > 0L) {
                                val fraction = (totalRead.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                val pct = (fraction * 100f).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(fraction)
                                }
                            }
                        }
                        dst.flush()
                    }
                }
                val check = validateDictionaryFile(tmpFile)
                if (!check.valid) {
                    tmpFile.delete()
                    return@withContext Result.failure(IllegalStateException(check.error ?: "Downloaded dictionary failed format validation."))
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            verifiedContracts.remove(OnnxModelSlot.PADDLE_OCR_REC)
            inferenceFailures.remove(OnnxModelSlot.PADDLE_OCR_REC)
            lastSmokeResults.remove(OnnxModelSlot.PADDLE_OCR_REC)
            onProgress(1f)
            Result.success(targetFile)
        } catch (e: Throwable) {
            tmpFile.delete()
            Result.failure(e)
        }
    }

    fun isModelInstalled(slot: OnnxModelSlot): Boolean {
        val f = getModelFile(slot)
        return f.exists() && f.length() > MIN_VALID_MODEL_BYTES
    }

    /**
     * Strict readiness check: returns true ONLY when runtime is available, file exists,
     * contract passed validation, AND a real smoke test passed (never from file existence alone).
     */
    fun isModelReady(slot: OnnxModelSlot): Boolean {
        if (!isOrtRuntimeAvailable() || !isModelInstalled(slot)) return false
        if (slot == OnnxModelSlot.PADDLE_OCR_REC && !hasPaddleOcrDictionary()) return false
        if (inferenceFailures.containsKey(slot)) return false
        val contract = verifiedContracts[slot] ?: return false
        return contract.valid && contract.smokeTestPassed
    }

    fun getCachedContract(slot: OnnxModelSlot): ModelContractInfo? = verifiedContracts[slot]

    fun recordInferenceFailure(slot: OnnxModelSlot, error: String) {
        val short = error.take(180)
        inferenceFailures[slot] = short
        lastSmokeResults[slot] = "Failed: $short"
    }

    fun clearInferenceFailure(slot: OnnxModelSlot) {
        inferenceFailures.remove(slot)
    }

    /**
     * Lightweight sanity check rejecting truncated files, HTML error pages, or plain text saved as .onnx.
     */
    internal fun looksLikeValidBinaryModelFile(file: File): Boolean {
        if (!file.exists() || !file.canRead() || file.length() <= MIN_VALID_MODEL_BYTES) return false
        return try {
            val head = ByteArray(64)
            val read = file.inputStream().use { it.read(head) }
            if (read < 8) return false
            val ascii = String(head, 0, read, Charsets.ISO_8859_1).trimStart().lowercase()
            if (ascii.startsWith("<!doctype") || ascii.startsWith("<html") || ascii.startsWith("{") || ascii.startsWith("error")) {
                return false
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getAllModelStatuses(
        downloadingSlots: Set<OnnxModelSlot> = emptySet(),
        downloadAvailable: Boolean = false
    ): List<OnnxModelStatus> {
        val runtimeOk = isOrtRuntimeAvailable()
        return OnnxModelSlot.entries.map { slot ->
            val file = getModelFile(slot)
            val exists = file.exists()
            val installed = exists && file.length() > MIN_VALID_MODEL_BYTES
            val fileInvalid = exists && !looksLikeValidBinaryModelFile(file)
            val dictCheck = if (slot == OnnxModelSlot.PADDLE_OCR_REC) validatePaddleOcrDictionary() else null
            val missingOrBadDict = slot == OnnxModelSlot.PADDLE_OCR_REC && installed && (dictCheck?.valid == false)
            val configFile = AiModelPackageManager.getConfigFile(slot)
            val configCheck = configFile?.let { AiModelPackageManager.validateConfigFile(it) }
            val contract = verifiedContracts[slot]
            val inferErr = inferenceFailures[slot]
            val isRunningSmoke = smokeTestRunningSlot == slot
            val isValidating = validatingSlot == slot
            val isDownloading = slot in downloadingSlots

            // Check paired SAM status
            val pairedMissing = when (slot) {
                OnnxModelSlot.MOBILE_SAM_ENCODER -> installed && !isModelInstalled(OnnxModelSlot.MOBILE_SAM_DECODER)
                OnnxModelSlot.MOBILE_SAM_DECODER -> installed && !isModelInstalled(OnnxModelSlot.MOBILE_SAM_ENCODER)
                OnnxModelSlot.PADDLE_OCR_DET -> installed && !isModelInstalled(OnnxModelSlot.PADDLE_OCR_REC)
                else -> false
            }

            // Build per-slot dependency status list from canonical registry
            val depStatuses = AiModelPackageManager.specsForSlot(slot).map { spec ->
                when (spec.kind) {
                    ModelDependencyKind.MODEL_ONNX -> ModelDependencyStatus(
                        spec = spec,
                        installed = installed,
                        valid = installed && !fileInvalid,
                        actualFileName = if (exists) file.name else null,
                        actualSizeBytes = if (exists) file.length() else 0L,
                        detail = when {
                            !exists -> "Missing"
                            fileInvalid -> "Failed binary check"
                            else -> formatSizeMb(file.length())
                        }
                    )
                    ModelDependencyKind.DICTIONARY_TXT -> {
                        val df = getPaddleOcrDictionaryFile()
                        val dOk = dictCheck?.valid == true
                        ModelDependencyStatus(
                            spec = spec,
                            installed = df.exists(),
                            valid = dOk,
                            actualFileName = if (df.exists()) df.name else null,
                            actualSizeBytes = if (df.exists()) df.length() else 0L,
                            detail = when {
                                dOk -> "${dictCheck!!.entryCount} tokens (${formatSizeMb(df.length())})"
                                df.exists() -> dictCheck?.error ?: "Invalid dictionary"
                                else -> "Missing ${PaddleOcrEngine.DICT_FILENAME}"
                            }
                        )
                    }
                    ModelDependencyKind.CONFIG_YAML_JSON -> {
                        val cf = configFile
                        val cOk = configCheck?.isSuccess == true
                        ModelDependencyStatus(
                            spec = spec,
                            installed = cf != null,
                            valid = cOk,
                            actualFileName = cf?.name,
                            actualSizeBytes = cf?.length() ?: 0L,
                            detail = when {
                                cf == null -> "Optional (defaults active)"
                                cOk -> configCheck!!.getOrNull() ?: "Valid config"
                                else -> configCheck?.exceptionOrNull()?.message ?: "Invalid config"
                            }
                        )
                    }
                }
            }
            val installedNames = depStatuses.filter { it.installed }.map { it.spec.displayName }
            val missingRequired = depStatuses.filter { it.spec.required && !it.valid }.map { it.spec.displayName }
            val expectedBytes = depStatuses.sumOf { it.spec.expectedApproxBytes }

            val lifecycle = when {
                isDownloading -> ModelLifecycleStatus.DOWNLOADING
                isValidating -> ModelLifecycleStatus.VALIDATING
                isRunningSmoke -> ModelLifecycleStatus.SMOKE_TEST_RUNNING
                !exists && downloadAvailable -> ModelLifecycleStatus.DOWNLOAD_AVAILABLE
                !exists -> ModelLifecycleStatus.MISSING
                fileInvalid -> ModelLifecycleStatus.FILE_VALIDATION_FAILED
                missingOrBadDict -> ModelLifecycleStatus.DOWNLOADED
                inferErr != null -> ModelLifecycleStatus.INFERENCE_FAILED
                contract != null && !contract.valid -> contract.failureKind ?: ModelLifecycleStatus.INCOMPATIBLE_MODEL
                contract != null && contract.valid && !contract.smokeTestPassed -> ModelLifecycleStatus.INFERENCE_FAILED
                installed && runtimeOk && contract?.valid == true && contract.smokeTestPassed -> ModelLifecycleStatus.READY
                pairedMissing -> ModelLifecycleStatus.INCOMPLETE
                installed && !runtimeOk -> ModelLifecycleStatus.FALLBACK_ACTIVE
                installed -> ModelLifecycleStatus.IMPORTED
                else -> ModelLifecycleStatus.MISSING
            }
            val summary = when (lifecycle) {
                ModelLifecycleStatus.DOWNLOADING -> "Downloading…"
                ModelLifecycleStatus.VALIDATING -> "Validating file & tensor contract…"
                ModelLifecycleStatus.SMOKE_TEST_RUNNING -> "Smoke test running…"
                ModelLifecycleStatus.DOWNLOAD_AVAILABLE -> "Download available — using ${slot.fallbackEngine}"
                ModelLifecycleStatus.MISSING -> "Missing — using ${slot.fallbackEngine}"
                ModelLifecycleStatus.FILE_VALIDATION_FAILED -> "File validation failed — corrupted or invalid file"
                ModelLifecycleStatus.DOWNLOADED -> dictCheck?.error ?: "Missing dictionary (${PaddleOcrEngine.DICT_FILENAME}) — import keys.txt"
                ModelLifecycleStatus.INCOMPLETE -> when (slot) {
                    OnnxModelSlot.MOBILE_SAM_ENCODER -> "Incomplete — also import MobileSAM Decoder"
                    OnnxModelSlot.MOBILE_SAM_DECODER -> "Incomplete — also import MobileSAM Encoder"
                    else -> "Incomplete — missing paired PaddleOCR Recognition model"
                }
                ModelLifecycleStatus.INFERENCE_FAILED -> "Inference failed: ${inferErr ?: contract?.error ?: "Smoke test did not pass"}"
                ModelLifecycleStatus.INCOMPATIBLE_MODEL -> "Incompatible model: ${contract?.error ?: "Tensor metadata mismatch"}"
                ModelLifecycleStatus.READY -> "Ready (${formatSizeMb(file.length())}) — validated & smoke test passed"
                ModelLifecycleStatus.FALLBACK_ACTIVE -> "Imported (${formatSizeMb(file.length())}) — Runtime unavailable on host"
                ModelLifecycleStatus.IMPORTED -> "Imported (${formatSizeMb(file.length())}) — run Validate & Test"
                else -> "Not ready — using ${slot.fallbackEngine}"
            }
            val compatSummary = when {
                contract == null -> "Not inspected yet"
                contract.valid -> "Compatible (${contract.inputNames.size} in / ${contract.outputNames.size} out)"
                else -> "Incompatible: ${contract.error ?: "contract mismatch"}"
            }
            val smokeSummary = lastSmokeResults[slot] ?: when {
                contract?.smokeTestPassed == true -> "Passed"
                inferErr != null -> "Failed: $inferErr"
                else -> "Not run yet"
            }
            val errDetail = inferErr ?: contract?.takeIf { !it.valid || !it.smokeTestPassed }?.error ?: dictCheck?.takeIf { installed && !it.valid }?.error
            OnnxModelStatus(
                slot = slot,
                installed = installed,
                fileSizeBytes = if (exists) file.length() else 0L,
                runtimeAvailable = runtimeOk,
                filePath = file.absolutePath,
                statusSummary = summary,
                lifecycleStatus = lifecycle,
                inputNames = contract?.inputNames ?: emptyList(),
                outputNames = contract?.outputNames ?: emptyList(),
                smokeTestPassed = contract?.smokeTestPassed == true,
                dependencies = depStatuses,
                installedComponents = installedNames,
                missingComponents = missingRequired,
                expectedTotalBytes = expectedBytes,
                compatibilitySummary = compatSummary,
                lastSmokeTestSummary = smokeSummary,
                errorDetails = errDetail,
                hasConfigFile = configFile != null,
                hasDictionaryFile = slot == OnnxModelSlot.PADDLE_OCR_REC && getPaddleOcrDictionaryFile().exists()
            )
        }
    }

    fun inspectModelContract(slot: OnnxModelSlot): ModelContractInfo {
        if (!isModelInstalled(slot)) {
            return ModelContractInfo(slot, valid = false, failureKind = ModelLifecycleStatus.MISSING, error = "Model file not installed.")
        }
        val file = getModelFile(slot)
        if (!looksLikeValidBinaryModelFile(file)) {
            val fail = ModelContractInfo(slot, valid = false, failureKind = ModelLifecycleStatus.FILE_VALIDATION_FAILED, error = "File failed binary validation.")
            verifiedContracts[slot] = fail
            return fail
        }
        if (!isOrtRuntimeAvailable()) {
            return ModelContractInfo(slot, valid = false, failureKind = ModelLifecycleStatus.FALLBACK_ACTIVE, error = "ONNX Runtime unavailable on host.")
        }
        return withSessionInternal(slot, forValidation = true) { session ->
            val info = inspectSessionMetadata(slot, session, smokePassed = false)
            verifiedContracts[slot] = info
            info
        } ?: ModelContractInfo(
            slot,
            valid = false,
            failureKind = ModelLifecycleStatus.FILE_VALIDATION_FAILED,
            error = "Failed to initialize OrtSession (corrupted or unsupported ONNX opset)."
        ).also { verifiedContracts[slot] = it }
    }

    private fun inspectSessionMetadata(
        slot: OnnxModelSlot,
        session: OrtSession,
        smokePassed: Boolean
    ): ModelContractInfo {
        val inShapes = mutableMapOf<String, List<Long>>()
        val inTypes = mutableMapOf<String, String>()
        for ((name, node) in session.inputInfo) {
            val ti = node.info as? ai.onnxruntime.TensorInfo
            if (ti != null) {
                inShapes[name] = ti.shape.toList()
                inTypes[name] = ti.type.name
            }
        }
        val outShapes = mutableMapOf<String, List<Long>>()
        for ((name, node) in session.outputInfo) {
            val ti = node.info as? ai.onnxruntime.TensorInfo
            if (ti != null) outShapes[name] = ti.shape.toList()
        }
        val roleErr = validateSlotContract(slot, inShapes, outShapes)
        val kind = when {
            roleErr == null -> null
            slot == OnnxModelSlot.PADDLE_OCR_REC && "dictionary" in roleErr.lowercase() -> ModelLifecycleStatus.DOWNLOADED
            else -> ModelLifecycleStatus.INCOMPATIBLE_MODEL
        }
        return ModelContractInfo(
            slot = slot,
            valid = roleErr == null,
            inputNames = session.inputNames.toList(),
            outputNames = session.outputNames.toList(),
            inputShapes = inShapes,
            outputShapes = outShapes,
            inputTypes = inTypes,
            smokeTestPassed = smokePassed,
            failureKind = kind,
            error = roleErr
        )
    }

    private fun validateSlotContract(
        slot: OnnxModelSlot,
        inShapes: Map<String, List<Long>>,
        outShapes: Map<String, List<Long>>
    ): String? {
        if (inShapes.isEmpty()) return "Model declares no tensor inputs."
        if (outShapes.isEmpty()) return "Model declares no tensor outputs."
        return when (slot) {
            OnnxModelSlot.PADDLE_OCR_DET -> {
                val firstIn = inShapes.values.first()
                if (firstIn.size != 4) "Expected 4D image input for PaddleOCR det, got rank ${firstIn.size}." else null
            }
            OnnxModelSlot.PADDLE_OCR_REC -> {
                val firstIn = inShapes.values.first()
                if (firstIn.size != 4) "Expected 4D image input for PaddleOCR rec, got rank ${firstIn.size}." else null
            }
            OnnxModelSlot.LAMA_INPAINT -> {
                val has4D = inShapes.values.all { it.size == 4 }
                if (!has4D) "Expected 4D tensors for LaMa inpainting." else null
            }
            OnnxModelSlot.MOBILE_SAM_ENCODER -> {
                val firstIn = inShapes.values.first()
                if (firstIn.size !in 3..4) "Expected 3D/4D image input for MobileSAM encoder, got rank ${firstIn.size}." else null
            }
            OnnxModelSlot.MOBILE_SAM_DECODER -> {
                val keys = inShapes.keys.map { it.lowercase() }
                when {
                    keys.none { "embed" in it } -> "MobileSAM decoder missing embedding input."
                    keys.none { "coord" in it || "point" in it } -> "MobileSAM decoder missing point_coords input."
                    else -> null
                }
            }
        }
    }

    /**
     * Runs real metadata inspection AND a single-load synthetic forward pass with dtype-aware tensors.
     * Never fakes smokeTestPassed = true when skipped or oversized; never loads the model twice!
     */
    fun validateAndSmokeTestModel(slot: OnnxModelSlot): ModelContractInfo {
        if (!isModelInstalled(slot)) {
            return ModelContractInfo(slot, valid = false, failureKind = ModelLifecycleStatus.MISSING, error = "Model file not installed.")
        }
        val file = getModelFile(slot)
        if (!looksLikeValidBinaryModelFile(file)) {
            return ModelContractInfo(slot, valid = false, failureKind = ModelLifecycleStatus.FILE_VALIDATION_FAILED, error = "File failed binary validation.")
                .also { verifiedContracts[slot] = it }
        }
        if (!isOrtRuntimeAvailable()) {
            return ModelContractInfo(slot, valid = false, failureKind = ModelLifecycleStatus.FALLBACK_ACTIVE, error = "ONNX Runtime unavailable on host.")
        }
        val env = getEnvironmentOrNull()
            ?: return ModelContractInfo(slot, valid = false, failureKind = ModelLifecycleStatus.FALLBACK_ACTIVE, error = "ONNX Runtime environment unavailable.")

        validatingSlot = slot
        clearInferenceFailure(slot)
        return try {
            val result = withSessionInternal(slot, forValidation = true) { session ->
                val inspected = inspectSessionMetadata(slot, session, smokePassed = false)
                if (!inspected.valid) {
                    verifiedContracts[slot] = inspected
                    lastSmokeResults[slot] = "Skipped — ${inspected.error ?: "contract incompatible"}"
                    return@withSessionInternal inspected
                }
                validatingSlot = null
                smokeTestRunningSlot = slot
                val tensors = mutableMapOf<String, ai.onnxruntime.OnnxTensor>()
                try {
                    for ((name, node) in session.inputInfo) {
                        val ti = node.info as? ai.onnxruntime.TensorInfo ?: continue
                        val concreteShape = ti.shape.map { dim ->
                            when {
                                dim > 0L -> dim
                                "coord" in name.lowercase() -> 1L
                                "label" in name.lowercase() -> 1L
                                "embed" in name.lowercase() -> 64L
                                "orig_im_size" in name.lowercase() || "im_size" in name.lowercase() -> 2L
                                "has_mask" in name.lowercase() -> 1L
                                else -> if (slot == OnnxModelSlot.PADDLE_OCR_REC) 48L else 64L
                            }
                        }.toLongArray()
                        val elemCountLong = safeElementCount(concreteShape)
                        if (elemCountLong <= 0L || elemCountLong > MAX_SMOKE_TENSOR_ELEMENTS) {
                            val oversized = inspected.copy(
                                smokeTestPassed = false,
                                failureKind = ModelLifecycleStatus.INCOMPATIBLE_MODEL,
                                error = "Smoke tensor too large ($elemCountLong elems) — exceeds mobile safety cap ($MAX_SMOKE_TENSOR_ELEMENTS)."
                            )
                            verifiedContracts[slot] = oversized
                            lastSmokeResults[slot] = "Failed: smoke tensor too large"
                            return@withSessionInternal oversized
                        }
                        val elemCount = elemCountLong.toInt()
                        tensors[name] = createZeroTensorForType(env, ti.type, concreteShape, elemCount)
                    }
                    session.run(tensors).use { out ->
                        if (out.size() <= 0) {
                            throw IllegalStateException("Model returned zero outputs during smoke test.")
                        }
                    }
                    lastSmokeResults[slot] = "Passed (real forward pass)"
                    inspected.copy(smokeTestPassed = true, failureKind = null, error = null)
                        .also { verifiedContracts[slot] = it }
                } finally {
                    tensors.values.forEach { runCatching { it.close() } }
                }
            }
            result ?: ModelContractInfo(
                slot,
                valid = false,
                failureKind = ModelLifecycleStatus.FILE_VALIDATION_FAILED,
                error = "Failed to initialize OrtSession for smoke test."
            ).also {
                verifiedContracts[slot] = it
                lastSmokeResults[slot] = "Failed: could not initialize OrtSession"
            }
        } catch (oom: OutOfMemoryError) {
            System.gc()
            val msg = "Out of memory during smoke test (${formatSizeMb(file.length())})."
            recordInferenceFailure(slot, msg)
            ModelContractInfo(slot, valid = false, smokeTestPassed = false, failureKind = ModelLifecycleStatus.INFERENCE_FAILED, error = msg)
                .also { verifiedContracts[slot] = it }
        } catch (t: Throwable) {
            val msg = t.message ?: t.javaClass.simpleName
            recordInferenceFailure(slot, msg)
            ModelContractInfo(slot, valid = false, smokeTestPassed = false, failureKind = ModelLifecycleStatus.INFERENCE_FAILED, error = "Smoke test failed: $msg")
                .also { verifiedContracts[slot] = it }
        } finally {
            validatingSlot = null
            smokeTestRunningSlot = null
            releaseSessionIfIdle()
        }
    }

    private fun safeElementCount(shape: LongArray): Long {
        var total = 1L
        for (d in shape) {
            if (d <= 0L) return -1L
            if (total > Long.MAX_VALUE / d) return Long.MAX_VALUE
            total *= d
        }
        return total
    }

    private fun createZeroTensorForType(
        env: OrtEnvironment,
        type: ai.onnxruntime.OnnxJavaType,
        shape: LongArray,
        elemCount: Int
    ): ai.onnxruntime.OnnxTensor {
        return when (type) {
            ai.onnxruntime.OnnxJavaType.INT64 ->
                ai.onnxruntime.OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(LongArray(elemCount)), shape)
            ai.onnxruntime.OnnxJavaType.INT32 ->
                ai.onnxruntime.OnnxTensor.createTensor(env, java.nio.IntBuffer.wrap(IntArray(elemCount)), shape)
            ai.onnxruntime.OnnxJavaType.UINT8, ai.onnxruntime.OnnxJavaType.INT8 ->
                ai.onnxruntime.OnnxTensor.createTensor(env, java.nio.ByteBuffer.wrap(ByteArray(elemCount)), shape, type)
            ai.onnxruntime.OnnxJavaType.BOOL ->
                ai.onnxruntime.OnnxTensor.createTensor(env, java.nio.ByteBuffer.wrap(ByteArray(elemCount)), shape, ai.onnxruntime.OnnxJavaType.BOOL)
            else ->
                ai.onnxruntime.OnnxTensor.createTensor(env, java.nio.FloatBuffer.wrap(FloatArray(elemCount)), shape)
        }
    }

    private fun createSafeSessionOptions(forValidation: Boolean): OrtSession.SessionOptions {
        return OrtSession.SessionOptions().apply {
            val threads = if (forValidation) 1 else (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            // Critical Android RAM safety: prevent ORT arena from retaining freed native buffers indefinitely
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
        }
    }

    /**
     * Thread-safe scoped access to a reused/lazy-loaded [OrtSession] for [slot].
     * Guarantees the session cannot be closed by another thread while [block] is running!
     */
    fun <T> withSession(slot: OnnxModelSlot, block: (OrtSession) -> T): T? {
        if (!isModelReady(slot)) return null
        return withSessionInternal(slot, forValidation = false, block = block)
    }

    private fun <T> withSessionInternal(
        slot: OnnxModelSlot,
        forValidation: Boolean,
        block: (OrtSession) -> T
    ): T? {
        val session: OrtSession = synchronized(sessionLock) {
            if (!isOrtRuntimeAvailable() || !isModelInstalled(slot)) return null
            if (activeSessionSlot == slot && activeSession != null) {
                activeSessionUseCount++
                activeSession!!
            } else {
                // Only replace active session if no other thread is currently executing inside it
                if (activeSessionUseCount > 0) return null
                closeActiveSessionLocked()
                val env = getEnvironmentOrNull() ?: return null
                val file = getModelFile(slot)
                var opts: OrtSession.SessionOptions? = null
                try {
                    opts = createSafeSessionOptions(forValidation)
                    val created = env.createSession(file.absolutePath, opts)
                    activeSession = created
                    activeSessionSlot = slot
                    activeSessionUseCount = 1
                    created
                } catch (_: Throwable) {
                    closeActiveSessionLocked()
                    return null
                } finally {
                    runCatching { opts?.close() }
                }
            }
        }
        return try {
            block(session)
        } finally {
            synchronized(sessionLock) {
                activeSessionUseCount = (activeSessionUseCount - 1).coerceAtLeast(0)
            }
        }
    }

    private fun formatSizeMb(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 1.0) "${mb.toInt()} MB" else "${(bytes / 1024L).coerceAtLeast(1)} KB"
    }

    /**
     * Returns the shared ONNX Runtime environment when available on this device.
     */
    fun getEnvironmentOrNull(): OrtEnvironment? {
        if (!isOrtRuntimeAvailable()) return null
        return try {
            OrtEnvironment.getEnvironment()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Lazily loads (or reuses) a single active [OrtSession] for [slot].
     * Prefer [withSession] for thread-safe native lifetime protection.
     */
    fun getOrCreateSession(slot: OnnxModelSlot): OrtSession? = synchronized(sessionLock) {
        if (!isModelReady(slot)) return null
        if (activeSessionSlot == slot && activeSession != null) {
            return activeSession
        }
        if (activeSessionUseCount > 0) return null
        closeActiveSessionLocked()
        val env = getEnvironmentOrNull() ?: return null
        val file = getModelFile(slot)
        if (!file.exists() || file.length() <= MIN_VALID_MODEL_BYTES) return null
        var opts: OrtSession.SessionOptions? = null
        return try {
            opts = createSafeSessionOptions(forValidation = false)
            val session = env.createSession(file.absolutePath, opts)
            activeSession = session
            activeSessionSlot = slot
            session
        } catch (_: Throwable) {
            closeActiveSessionLocked()
            null
        } finally {
            runCatching { opts?.close() }
        }
    }

    /**
     * Copies a user-selected local `.onnx` file from [uri] into app-private model storage atomically.
     */
    suspend fun importModelFromUri(
        context: Context,
        slot: OnnxModelSlot,
        uri: Uri
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = getSlotFolder(slot)
        val tmpFile = File(dir, "${slot.fileName}.importing")
        val targetFile = File(dir, slot.fileName)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Could not open selected model file."))
            var totalBytes = 0L
            input.use { src ->
                FileOutputStream(tmpFile).use { dst ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = src.read(buffer)
                        if (read <= 0) break
                        dst.write(buffer, 0, read)
                        totalBytes += read
                    }
                    dst.flush()
                }
            }
            if (totalBytes <= MIN_VALID_MODEL_BYTES || !looksLikeValidBinaryModelFile(tmpFile)) {
                tmpFile.delete()
                return@withContext Result.failure(IllegalArgumentException("Selected file failed ONNX binary validation — previous working model preserved."))
            }
            replaceModelAtomically(slot, tmpFile, targetFile)
            Result.success(targetFile)
        } catch (e: Throwable) {
            tmpFile.delete()
            Result.failure(e)
        }
    }

    /**
     * Resolves which extracted ONNX file is the MobileSAM encoder vs decoder.
     * Priority:
     * 1. Optional `manifest.json` (`{"encoder": "...", "decoder": "..."}`)
     * 2. Explicit ONNX tensor contract roles (when ORT runtime is available)
     * 3. Explicit filename role hints (`encoder`/`enc` vs `decoder`/`dec`/`prompt`)
     * NEVER guesses solely from file size!
     */
    internal fun resolveMobileSamPairRoles(
        onnxFiles: List<File>,
        manifestJson: String? = null,
        tensorRoleResolver: ((File) -> String?)? = null
    ): Result<Pair<File, File>> {
        if (onnxFiles.size < 2) {
            return Result.failure(IllegalArgumentException("Archive must contain encoder and decoder ONNX files (found ${onnxFiles.size})."))
        }

        // 1. Manifest.json explicit mapping
        if (!manifestJson.isNullOrBlank()) {
            val parsed = runCatching { org.json.JSONObject(manifestJson) }.getOrNull()
            if (parsed != null) {
                val encName = parsed.optString("encoder").takeIf { it.isNotBlank() }?.let { File(it).name }
                val decName = parsed.optString("decoder").takeIf { it.isNotBlank() }?.let { File(it).name }
                if (encName != null && decName != null) {
                    val enc = onnxFiles.firstOrNull { it.name.equals(encName, ignoreCase = true) }
                    val dec = onnxFiles.firstOrNull { it.name.equals(decName, ignoreCase = true) }
                    if (enc != null && dec != null && enc != dec) {
                        return Result.success(enc to dec)
                    }
                    return Result.failure(IllegalArgumentException("manifest.json references missing files (encoder=$encName, decoder=$decName)."))
                }
            }
        }

        // 2. Actual ONNX tensor contract role inspection (when available)
        if (tensorRoleResolver != null) {
            var encFile: File? = null
            var decFile: File? = null
            for (f in onnxFiles) {
                when (tensorRoleResolver(f)) {
                    "encoder" -> if (encFile == null) encFile = f
                    "decoder" -> if (decFile == null) decFile = f
                }
            }
            if (encFile != null && decFile != null && encFile != decFile) {
                return Result.success(encFile to decFile)
            }
        }

        // 3. Explicit filename role hints (never guess by file size)
        val encCandidates = onnxFiles.filter {
            val n = it.name.lowercase()
            "encoder" in n || "image_enc" in n || n.contains("_enc.") || n.contains("-enc.")
        }
        val decCandidates = onnxFiles.filter {
            val n = it.name.lowercase()
            "decoder" in n || "mask_dec" in n || "prompt" in n || n.contains("_dec.") || n.contains("-dec.")
        }
        if (encCandidates.size == 1 && decCandidates.size == 1 && encCandidates[0] != decCandidates[0]) {
            return Result.success(encCandidates[0] to decCandidates[0])
        }

        return Result.failure(
            IllegalArgumentException(
                "Could not unambiguously verify MobileSAM encoder vs decoder roles in ZIP. " +
                    "Include a manifest.json or name files with 'encoder' and 'decoder'."
            )
        )
    }

    private fun inspectSamRoleFromOrt(file: File): String? {
        if (!isOrtRuntimeAvailable()) return null
        val env = getEnvironmentOrNull() ?: return null
        var opts: OrtSession.SessionOptions? = null
        return try {
            opts = createSafeSessionOptions(forValidation = true)
            env.createSession(file.absolutePath, opts).use { session ->
                val inputs = session.inputNames.map { it.lowercase() }
                when {
                    inputs.any { "embed" in it } && inputs.any { "coord" in it } -> "decoder"
                    inputs.size == 1 -> {
                        val shape = (session.inputInfo[session.inputNames.first()]?.info as? ai.onnxruntime.TensorInfo)?.shape
                        if (shape != null && shape.size in 3..4) "encoder" else null
                    }
                    else -> null
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { opts?.close() }
        }
    }

    /**
     * Checks whether encoder output embedding shape matches decoder embedding input shape
     * (ignoring dynamic `-1` dimensions).
     */
    internal fun areSamShapesCompatible(encoderOutShape: LongArray, decoderEmbedInShape: LongArray): Boolean {
        if (encoderOutShape.isEmpty() || decoderEmbedInShape.isEmpty()) return false
        if (encoderOutShape.size != decoderEmbedInShape.size) return false
        for (i in encoderOutShape.indices) {
            val e = encoderOutShape[i]
            val d = decoderEmbedInShape[i]
            if (e > 0L && d > 0L && e != d) return false
        }
        return true
    }

    /**
     * Extracts and installs MobileSAM encoder and decoder ONNX files atomically from a ZIP archive
     * into separate slot folders (`mobilesam_encoder/`, `mobilesam_decoder/`).
     */
    suspend fun importMobileSamZipPackage(
        context: Context,
        uri: Uri
    ): Result<Pair<File, File>> = withContext(Dispatchers.IO) {
        val dir = modelsDirectory(context)
        val tempDir = File(dir, "zip_extract_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Could not open selected ZIP archive."))
            val onnxFiles = mutableListOf<File>()
            var manifestContent: String? = null
            val canonicalTempRoot = tempDir.canonicalPath + File.separator
            var totalExtractedBytes = 0L
            var entryCount = 0
            val buf = ByteArray(64 * 1024)
            java.util.zip.ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        tempDir.deleteRecursively()
                        return@withContext Result.failure(SecurityException("ZIP archive contains too many entries (limit $MAX_ZIP_ENTRIES)."))
                    }
                    val lowerName = entry.name.lowercase()
                    if (!entry.isDirectory && lowerName.endsWith(".onnx")) {
                        val safeName = File(entry.name).name
                        if (safeName.contains("..") || safeName.isBlank()) {
                            zis.closeEntry()
                            entry = zis.nextEntry
                            continue
                        }
                        val extracted = File(tempDir, safeName)
                        if (!extracted.canonicalPath.startsWith(canonicalTempRoot)) {
                            tempDir.deleteRecursively()
                            return@withContext Result.failure(SecurityException("Blocked path traversal entry in ZIP archive: ${entry.name}"))
                        }
                        FileOutputStream(extracted).use { fos ->
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                totalExtractedBytes += read
                                if (totalExtractedBytes > MAX_ZIP_EXTRACT_BYTES) {
                                    throw SecurityException("ZIP extraction exceeded 512 MB safety limit.")
                                }
                                fos.write(buf, 0, read)
                            }
                        }
                        if (extracted.length() > MIN_VALID_MODEL_BYTES) {
                            onnxFiles.add(extracted)
                        }
                    } else if (!entry.isDirectory && File(entry.name).name.equals("manifest.json", ignoreCase = true)) {
                        val bytesOut = java.io.ByteArrayOutputStream()
                        var manifestBytes = 0
                        while (manifestBytes < 64 * 1024) {
                            val read = zis.read(buf, 0, minOf(buf.size, 64 * 1024 - manifestBytes))
                            if (read <= 0) break
                            bytesOut.write(buf, 0, read)
                            manifestBytes += read
                        }
                        manifestContent = bytesOut.toString(Charsets.UTF_8.name())
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val resolved = resolveMobileSamPairRoles(
                onnxFiles = onnxFiles,
                manifestJson = manifestContent,
                tensorRoleResolver = { f -> inspectSamRoleFromOrt(f) }
            )
            if (resolved.isFailure) {
                tempDir.deleteRecursively()
                return@withContext Result.failure(resolved.exceptionOrNull()!!)
            }

            val (encoderSrc, decoderSrc) = resolved.getOrThrow()
            val targetEnc = File(getSlotFolder(OnnxModelSlot.MOBILE_SAM_ENCODER), OnnxModelSlot.MOBILE_SAM_ENCODER.fileName)
            val targetDec = File(getSlotFolder(OnnxModelSlot.MOBILE_SAM_DECODER), OnnxModelSlot.MOBILE_SAM_DECODER.fileName)

            replaceModelAtomically(OnnxModelSlot.MOBILE_SAM_ENCODER, encoderSrc, targetEnc)
            replaceModelAtomically(OnnxModelSlot.MOBILE_SAM_DECODER, decoderSrc, targetDec)
            tempDir.deleteRecursively()

            // Verify encoder/decoder embedding compatibility when runtime is available
            if (isOrtRuntimeAvailable()) {
                val encInfo = inspectModelContract(OnnxModelSlot.MOBILE_SAM_ENCODER)
                val decInfo = inspectModelContract(OnnxModelSlot.MOBILE_SAM_DECODER)
                val encOut = encInfo.outputShapes.values.firstOrNull()?.toLongArray()
                val decIn = decInfo.inputShapes.entries.firstOrNull { "embed" in it.key.lowercase() }?.value?.toLongArray()
                if (encOut != null && decIn != null && !areSamShapesCompatible(encOut, decIn)) {
                    deleteModel(OnnxModelSlot.MOBILE_SAM_ENCODER)
                    deleteModel(OnnxModelSlot.MOBILE_SAM_DECODER)
                    return@withContext Result.failure(
                        IllegalStateException("MobileSAM encoder output shape ${encOut.contentToString()} is incompatible with decoder embedding input ${decIn.contentToString()}.")
                    )
                }
            }

            Result.success(targetEnc to targetDec)
        } catch (e: Throwable) {
            tempDir.deleteRecursively()
            Result.failure(e)
        }
    }

    /**
     * Downloads an ONNX model from a user-supplied direct HTTPS URL into app-private storage.
     */
    suspend fun downloadModelFromUrl(
        context: Context,
        slot: OnnxModelSlot,
        rawUrl: String,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        val validationError = validateModelDownloadUrl(cleanUrl)
        if (validationError != null) {
            return@withContext Result.failure(IllegalArgumentException(validationError))
        }
        val dir = getSlotFolder(slot)
        val tmpFile = File(dir, "${slot.fileName}.downloading")
        val targetFile = File(dir, slot.fileName)
        try {
            val req = Request.Builder().url(cleanUrl).get().build()
            downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Download failed: HTTP ${resp.code}"))
                }
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Server returned an empty response."))
                val contentLength = body.contentLength()
                var totalRead = 0L
                var lastPct = -1
                body.byteStream().use { src ->
                    FileOutputStream(tmpFile).use { dst ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = src.read(buffer)
                            if (read <= 0) break
                            dst.write(buffer, 0, read)
                            totalRead += read
                            if (contentLength > 0L) {
                                val fraction = (totalRead.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                val pct = (fraction * 100f).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(fraction)
                                }
                            } else if (lastPct == -1) {
                                lastPct = 0
                                onProgress(-1f)
                            }
                        }
                        dst.flush()
                    }
                }
                if (totalRead <= MIN_VALID_MODEL_BYTES || !looksLikeValidBinaryModelFile(tmpFile)) {
                    tmpFile.delete()
                    return@withContext Result.failure(IllegalStateException("Downloaded file failed ONNX binary validation — previous working model preserved."))
                }
            }
            replaceModelAtomically(slot, tmpFile, targetFile)
            onProgress(1f)
            Result.success(targetFile)
        } catch (e: Throwable) {
            tmpFile.delete()
            Result.failure(e)
        }
    }

    internal fun validateModelDownloadUrl(rawUrl: String): String? =
        AiModelPackageManager.validateSecureRemoteUrl(rawUrl)

    private fun replaceModelAtomically(slot: OnnxModelSlot, tmpFile: File, targetFile: File) {
        synchronized(sessionLock) {
            if (activeSessionSlot == slot && activeSessionUseCount == 0) {
                closeActiveSessionLocked()
            }
            verifiedContracts.remove(slot)
            inferenceFailures.remove(slot)
            lastSmokeResults.remove(slot)
            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) targetFile.delete()
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
        }
    }

    /**
     * Deletes an installed model file and releases its session if currently loaded.
     */
    fun deleteModel(slot: OnnxModelSlot): Boolean = synchronized(sessionLock) {
        if (activeSessionSlot == slot && activeSessionUseCount == 0) {
            closeActiveSessionLocked()
        }
        verifiedContracts.remove(slot)
        inferenceFailures.remove(slot)
        lastSmokeResults.remove(slot)
        val f = getModelFile(slot)
        if (f.exists()) f.delete() else false
    }

    /**
     * Releases any idle ONNX session (never closes a session while an inference call holds it).
     */
    fun releaseSessionIfIdle() = synchronized(sessionLock) {
        if (activeSessionUseCount == 0) {
            closeActiveSessionLocked()
        }
    }

    /**
     * Releases any loaded ONNX session safely when no inference thread holds an active reference.
     */
    fun releaseActiveSession() = synchronized(sessionLock) {
        if (activeSessionUseCount == 0) {
            closeActiveSessionLocked()
        }
    }

    private fun closeActiveSessionLocked() {
        try {
            activeSession?.close()
        } catch (_: Throwable) {
        }
        activeSession = null
        activeSessionSlot = null
        activeSessionUseCount = 0
    }

    fun activeSlotName(): String = synchronized(sessionLock) {
        activeSessionSlot?.displayName ?: "None"
    }

    internal fun activeSessionRefCount(): Int = synchronized(sessionLock) { activeSessionUseCount }
}
