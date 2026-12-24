package com.example.ai.skills

import org.json.JSONArray
import org.json.JSONObject

/**
 * Source origin of a registered skill.
 */
enum class SkillSource(val label: String) {
    BUILTIN_ASSET("Built-in"),
    LOCAL_INSTALLED("Local")
}

/**
 * Validation status reported by the Skill Loader / Registry.
 */
enum class SkillValidationStatus(val label: String) {
    VALID("Valid"),
    INVALID_MANIFEST("Invalid manifest"),
    MISSING_ENTRY_FILE("Missing SKILL.md"),
    INVALID_INSTRUCTIONS("Invalid instructions"),
    INCOMPATIBLE_VERSION("Incompatible version"),
    DUPLICATE_ID("Duplicate ID"),
    PATH_TRAVERSAL_BLOCKED("Unsafe path blocked")
}

/**
 * Machine-readable metadata parsed from a skill's `manifest.json`.
 */
data class SkillManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val category: String,
    val entryFile: String = "SKILL.md",
    val supportedMimeTypes: List<String> = emptyList(),
    val requiredTools: List<String> = emptyList(),
    val optionalTools: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val enabled: Boolean = true,
    val minimumAppVersion: String = "1.0",
    val activationKeywords: List<String> = emptyList(),
    val source: SkillSource = SkillSource.BUILTIN_ASSET
)

/**
 * Detailed live dependency check for a single skill against the real Tool Registry.
 */
enum class SkillReadinessState(val label: String) {
    READY("Ready"),
    READY_WITH_FALLBACK("Ready (fallback)"),
    DEGRADED("Missing optional tool"),
    BLOCKED("Missing required tool"),
    DISABLED("Disabled"),
    INVALID("Invalid")
}

data class SkillToolDependencyStatus(
    val toolId: String,
    val required: Boolean,
    val available: Boolean,
    val statusLabel: String,
    val detail: String = ""
)

data class SkillDependencyReport(
    val skillId: String,
    val readiness: SkillReadinessState,
    val toolStatuses: List<SkillToolDependencyStatus>,
    val missingRequiredTools: List<String>,
    val missingOptionalTools: List<String>,
    val missingSkillDependencies: List<String>,
    val summary: String
)

/**
 * Complete registered skill entry (instructions may be loaded lazily on demand).
 */
data class RegisteredSkill(
    val manifest: SkillManifest,
    val validationStatus: SkillValidationStatus = SkillValidationStatus.VALID,
    val validationError: String? = null,
    val lastLoadedAtMs: Long? = null,
    val instructionsLoaded: Boolean = false,
    val assetOrDirPath: String = ""
)

/**
 * Full loaded skill including validated `SKILL.md` instructions injected into Gemini context.
 */
data class LoadedSkill(
    val manifest: SkillManifest,
    val instructions: String,
    val source: SkillSource,
    val loadedAtMs: Long
)

/**
 * Result of parsing/validating a skill manifest.
 */
sealed class ManifestParseResult {
    data class Success(val manifest: SkillManifest) : ManifestParseResult()
    data class Failure(
        val status: SkillValidationStatus,
        val error: String,
        val candidateId: String? = null
    ) : ManifestParseResult()
}

/**
 * Strict schema parser & security validator for skill manifests and `SKILL.md` files.
 * Treats all imported skill content as untrusted data.
 */
object SkillManifestParser {

    const val MAX_MANIFEST_BYTES = 32 * 1024
    const val MAX_INSTRUCTIONS_BYTES = 128 * 1024
    const val CURRENT_APP_VERSION = "1.0"

    private val SKILL_ID_REGEX = Regex("^[a-z0-9][a-z0-9-]{1,62}[a-z0-9]$")
    private val SEMVER_REGEX = Regex("^\\d+\\.\\d+(?:\\.\\d+)?$")

    private val FORBIDDEN_EXECUTION_MARKERS = listOf(
        "<script",
        "runtime.getruntime().exec",
        "processbuilder(",
        "shell_exec(",
        "javascript:",
        "vbscript:",
        "file:///",
        "intent://"
    )

    fun isSafeRelativePath(path: String): Boolean {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.contains('\u0000')) return false
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")) return false
        if (trimmed.contains("\\")) return false
        if (trimmed.contains(":")) return false
        val segments = trimmed.split("/")
        return segments.none { it.isEmpty() || it == "." || it == ".." }
    }

    fun isAppVersionCompatible(minAppVersion: String, currentVersion: String = CURRENT_APP_VERSION): Boolean {
        val minParts = parseVersionParts(minAppVersion) ?: return false
        val curParts = parseVersionParts(currentVersion) ?: return true
        for (i in 0 until maxOf(minParts.size, curParts.size)) {
            val m = minParts.getOrElse(i) { 0 }
            val c = curParts.getOrElse(i) { 0 }
            if (c > m) return true
            if (c < m) return false
        }
        return true
    }

    private fun parseVersionParts(version: String): List<Int>? {
        val clean = version.trim()
        if (!SEMVER_REGEX.matches(clean)) return null
        return clean.split(".").mapNotNull { it.toIntOrNull() }
    }

    fun parseManifest(
        jsonText: String,
        source: SkillSource = SkillSource.BUILTIN_ASSET,
        currentAppVersion: String = CURRENT_APP_VERSION
    ): ManifestParseResult {
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) {
            return ManifestParseResult.Failure(SkillValidationStatus.INVALID_MANIFEST, "Manifest JSON is empty.")
        }
        if (bytes.size > MAX_MANIFEST_BYTES) {
            return ManifestParseResult.Failure(
                SkillValidationStatus.INVALID_MANIFEST,
                "Manifest exceeds ${MAX_MANIFEST_BYTES / 1024} KB safety limit."
            )
        }
        val obj = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            return ManifestParseResult.Failure(
                SkillValidationStatus.INVALID_MANIFEST,
                "Malformed manifest JSON: ${e.message ?: "parse error"}"
            )
        }

        val id = obj.optString("id").trim()
        if (!SKILL_ID_REGEX.matches(id)) {
            return ManifestParseResult.Failure(
                SkillValidationStatus.INVALID_MANIFEST,
                "Invalid skill id '$id'. Must be lowercase letters, digits, and hyphens (3-64 chars).",
                candidateId = id.ifBlank { null }
            )
        }

        val name = obj.optString("name").trim()
        val version = obj.optString("version").trim()
        val description = obj.optString("description").trim()
        val category = obj.optString("category").trim()
        val entryFile = obj.optString("entryFile", "SKILL.md").trim()
        val minAppVersion = obj.optString("minimumAppVersion", "1.0").trim()

        if (name.isBlank()) {
            return ManifestParseResult.Failure(SkillValidationStatus.INVALID_MANIFEST, "Skill '$id' missing required 'name'.", id)
        }
        if (!SEMVER_REGEX.matches(version)) {
            return ManifestParseResult.Failure(
                SkillValidationStatus.INVALID_MANIFEST,
                "Skill '$id' has invalid version '$version' (expected e.g. 1.0.0).",
                id
            )
        }
        if (description.isBlank()) {
            return ManifestParseResult.Failure(SkillValidationStatus.INVALID_MANIFEST, "Skill '$id' missing required 'description'.", id)
        }
        if (category.isBlank()) {
            return ManifestParseResult.Failure(SkillValidationStatus.INVALID_MANIFEST, "Skill '$id' missing required 'category'.", id)
        }
        if (!isSafeRelativePath(entryFile) || !entryFile.endsWith(".md", ignoreCase = true)) {
            return ManifestParseResult.Failure(
                SkillValidationStatus.PATH_TRAVERSAL_BLOCKED,
                "Skill '$id' entryFile '$entryFile' is unsafe or not a .md file.",
                id
            )
        }
        if (!isAppVersionCompatible(minAppVersion, currentAppVersion)) {
            return ManifestParseResult.Failure(
                SkillValidationStatus.INCOMPATIBLE_VERSION,
                "Skill '$id' requires app version $minAppVersion (current: $currentAppVersion).",
                id
            )
        }

        return ManifestParseResult.Success(
            SkillManifest(
                id = id,
                name = name,
                version = version,
                description = description,
                category = category,
                entryFile = entryFile,
                supportedMimeTypes = readStringArray(obj, "supportedMimeTypes"),
                requiredTools = readStringArray(obj, "requiredTools"),
                optionalTools = readStringArray(obj, "optionalTools"),
                dependencies = readStringArray(obj, "dependencies"),
                enabled = obj.optBoolean("enabled", true),
                minimumAppVersion = minAppVersion,
                activationKeywords = readStringArray(obj, "activationKeywords"),
                source = source
            )
        )
    }

    /**
     * Validates `SKILL.md` contents against size limits, binary null bytes, and executable script tags.
     */
    fun validateInstructions(skillId: String, rawText: String): Result<String> {
        val bytes = rawText.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || rawText.trim().length < 20) {
            return Result.failure(IllegalArgumentException("Skill '$skillId' SKILL.md is empty or too short."))
        }
        if (bytes.size > MAX_INSTRUCTIONS_BYTES) {
            return Result.failure(
                IllegalArgumentException("Skill '$skillId' SKILL.md exceeds ${MAX_INSTRUCTIONS_BYTES / 1024} KB limit.")
            )
        }
        if (rawText.contains('\u0000')) {
            return Result.failure(IllegalArgumentException("Skill '$skillId' SKILL.md contains binary null bytes."))
        }
        val lower = rawText.lowercase()
        val forbidden = FORBIDDEN_EXECUTION_MARKERS.firstOrNull { lower.contains(it) }
        if (forbidden != null) {
            return Result.failure(
                IllegalArgumentException("Skill '$skillId' contains disallowed executable marker '$forbidden'.")
            )
        }
        return Result.success(rawText.trim())
    }

    fun compareVersions(a: String, b: String): Int {
        val pa = parseVersionParts(a) ?: listOf(0)
        val pb = parseVersionParts(b) ?: listOf(0)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun readStringArray(obj: JSONObject, key: String): List<String> {
        val arr: JSONArray = obj.optJSONArray(key) ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val value = arr.optString(i).trim()
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }
}
