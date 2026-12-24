package com.example.ai.agent

import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.ai.skills.AiSkillRegistry
import com.example.ai.skills.SkillValidationStatus
import com.example.ai.tools.LibreDrawToolRegistry
import com.example.ai.tools.ToolOperationalStatus
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Four-level administrative authorization model for LibreDraw's AI Agent.
 */
enum class AdminPermissionLevel(val level: Int, val label: String) {
    LEVEL_1_READ_EXPLAIN(1, "Level 1: Read & Explain"),
    LEVEL_2_SAFE_OPERATION(2, "Level 2: Safe Reversible Operation"),
    LEVEL_3_REPAIR_WITH_APPROVAL(3, "Level 3: Repair (Approval Required)"),
    LEVEL_4_ADVANCED_ADMIN(4, "Level 4: Advanced Admin (Explicit Approval)")
}

data class AdminAuditEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val operation: String,
    val reason: String,
    val permissionLevel: AdminPermissionLevel,
    val resourcesAffected: String,
    val approvalStatus: String, // "AUTO_ALLOWED" | "APPROVED" | "DENIED" | "PENDING"
    val executionResult: String,
    val rollbackAvailable: Boolean
)

/**
 * Persistent audit log + live capability inventory + 10-point failure explanation helper.
 */
class AppCapabilityAndAdminManager(
    private val auditLogFile: File
) {
    private val lock = Any()

    init {
        auditLogFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
    }

    fun recordAuditEntry(entry: AdminAuditEntry) = synchronized(lock) {
        val current = loadAuditUnlocked().toMutableList()
        current.add(0, entry)
        val bounded = current.take(MAX_AUDIT_ENTRIES)
        saveAuditUnlocked(bounded)
    }

    fun getAuditLog(limit: Int = 40): List<AdminAuditEntry> = synchronized(lock) {
        loadAuditUnlocked().take(limit)
    }

    fun clearAuditLog() = synchronized(lock) {
        auditLogFile.delete()
    }

    /**
     * Generates a truthful, live inventory of LibreDraw's actual screens, file formats,
     * registered tools, installed skills, and ONNX model slots. Never advertises nonexistent features.
     */
    fun buildLiveCapabilityInventory(
        toolRegistry: LibreDrawToolRegistry,
        skillRegistry: AiSkillRegistry,
        onnxManager: OnnxModelManager?
    ): String = buildString {
        appendLine("LIBREDRAW LIVE CAPABILITY INVENTORY")
        appendLine("Screens: Home Dashboard (PDF/Image open, blank doc, recents, saved projects, samples), PDF & Image Canvas Editor (Layers, Props, BG, Magic Studio, AI Chat tabs), AI Engines & Local Models dialog, AI Skills Registry dialog, Page Tools dialog, Universal Export dialog, Search & Replace, Visual Diff QA, Print adapter.")
        appendLine("Supported Workspaces:")
        appendLine("- Native PDF Editor: PDF (original-first load via PDFBox-Android, preserving text colors, alpha, rendering modes, vectors, tables, annotations)")
        appendLine("- Image Editor: PNG, JPG/JPEG, WEBP, BMP, GIF, HEIC (via UniversalImageImporter with EXIF & immutable original copy)")
        appendLine("- Export Formats: PDF, PNG (incl. transparent selected element PNG), JPG, Printing")
        appendLine("- Unsupported (no native viewer/editor yet): SVG vector editing, DOCX word processing, XLSX spreadsheets, PPTX presentations")
        appendLine("AI & Processing Engines:")
        appendLine("- Gemini Cloud Multimodal: Firebase AI Logic (gemini-4-hydrogen + gemini-3.5-flash-lite failover) for conversation, vision, people/scene understanding & tool planning")
        appendLine("- On-Device OCR: ML Kit Text Recognition (built-in) + optional PaddleOCR ONNX Det/Rec")
        appendLine("- On-Device Vision: OpenCV (built-in) + optional MobileSAM ONNX & LaMa Inpainting ONNX")
        if (onnxManager != null) {
            appendLine("ONNX Model Slot Live Status:")
            val ortOk = onnxManager.isOrtRuntimeAvailable()
            appendLine("- ONNX Runtime library present: $ortOk")
            OnnxModelSlot.entries.forEach { slot ->
                val installed = onnxManager.isModelInstalled(slot)
                val ready = onnxManager.isModelReady(slot)
                val dictNote = if (slot == OnnxModelSlot.PADDLE_OCR_REC) {
                    ", dictionary=${if (onnxManager.hasPaddleOcrDictionary()) "present" else "MISSING"}"
                } else ""
                val stateLabel = when {
                    ready -> "READY (smoke-tested)"
                    installed -> "INSTALLED (not validated/ready yet)"
                    else -> "MISSING"
                }
                appendLine("- ${slot.displayName}: $stateLabel$dictNote")
            }
        }
        val skills = skillRegistry.getAllSkills()
        val enabledSkills = skills.count { it.manifest.enabled && it.validationStatus == SkillValidationStatus.VALID }
        appendLine("Skills Registry: $enabledSkills/${skills.size} enabled and valid")

        val allTools = toolRegistry.getAllTools()
        val statusCounts = allTools.groupingBy { toolRegistry.checkAvailability(it.id).status }.eachCount()
        appendLine("Tools Registered: ${allTools.size} total (Operational=${statusCounts[ToolOperationalStatus.OPERATIONAL] ?: 0}, Fallback=${statusCounts[ToolOperationalStatus.READY_WITH_FALLBACK] ?: 0}, MissingModel=${statusCounts[ToolOperationalStatus.MODEL_MISSING] ?: 0}, Unavailable=${statusCounts[ToolOperationalStatus.UNAVAILABLE] ?: 0})")
        appendLine("Admin Permission Levels: Level 1 (Read/Explain, auto), Level 2 (Safe reversible refresh/cache clear, auto), Level 3 (Repair/validation, requires approval), Level 4 (Install/update/remove resources, explicit approval).")
    }.trim()

    /**
     * Generates a structured 10-point failure explanation grounded in actual runtime state.
     */
    fun buildFailureExplanation(
        userRequest: String,
        understoodIntent: String,
        attemptedAction: String,
        succeededParts: List<String>,
        failedPart: String,
        rootCause: String,
        missingDependency: String?,
        requiredSteps: List<String>,
        alternativeWorkflow: String?,
        nextStepForUser: String
    ): String = buildString {
        appendLine("**1. Requested:** $userRequest")
        appendLine("**2. Understood:** $understoodIntent")
        appendLine("**3. Attempted:** $attemptedAction")
        appendLine("**4. Succeeded:** ${if (succeededParts.isEmpty()) "None" else succeededParts.joinToString("; ")}")
        appendLine("**5. Failed:** $failedPart")
        appendLine("**6. Why it failed:** $rootCause")
        appendLine("**7. Missing dependency:** ${missingDependency ?: "No missing model detected — this appears to be a runtime or input issue."}")
        if (requiredSteps.isNotEmpty()) {
            appendLine("**8. What is needed:**")
            requiredSteps.forEachIndexed { idx, s -> appendLine("${idx + 1}. $s") }
        }
        appendLine("**9. Alternative:** ${alternativeWorkflow ?: "No automatic fallback is currently operational for this action."}")
        appendLine("**10. Next step:** $nextStepForUser")
    }.trim()

    /**
     * Safely clears only explicitly designated temporary cache subdirectories under [cacheDir].
     * Never deletes original user documents, saved projects, models, or conversation memory.
     */
    fun clearSafeTempCache(cacheDir: File): Long {
        var bytesFreed = 0L
        val safePrefixes = listOf("tmp_", "temp_", "ai_tmp", "pdf_thumb", "image_cache", "http_cache", "skill_tmp")
        val children = cacheDir.listFiles() ?: return 0L
        for (child in children) {
            val lower = child.name.lowercase()
            if (safePrefixes.any { lower.startsWith(it) } || lower.endsWith(".tmp")) {
                bytesFreed += deleteRecursivelyCountingBytes(child)
            }
        }
        return bytesFreed
    }

    private fun deleteRecursivelyCountingBytes(file: File): Long {
        if (!file.exists()) return 0L
        var total = 0L
        if (file.isDirectory) {
            file.listFiles()?.forEach { total += deleteRecursivelyCountingBytes(it) }
        } else {
            total += file.length()
        }
        file.delete()
        return total
    }

    private fun loadAuditUnlocked(): List<AdminAuditEntry> {
        if (!auditLogFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(auditLogFile.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val lvlName = o.optString("permissionLevel", AdminPermissionLevel.LEVEL_1_READ_EXPLAIN.name)
                AdminAuditEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    timestampMs = o.optLong("timestampMs", System.currentTimeMillis()),
                    operation = o.optString("operation"),
                    reason = o.optString("reason"),
                    permissionLevel = AdminPermissionLevel.entries.firstOrNull { it.name == lvlName }
                        ?: AdminPermissionLevel.LEVEL_1_READ_EXPLAIN,
                    resourcesAffected = o.optString("resourcesAffected"),
                    approvalStatus = o.optString("approvalStatus", "AUTO_ALLOWED"),
                    executionResult = o.optString("executionResult"),
                    rollbackAvailable = o.optBoolean("rollbackAvailable", false)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAuditUnlocked(entries: List<AdminAuditEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("timestampMs", e.timestampMs)
                put("operation", e.operation.take(160))
                put("reason", e.reason.take(300))
                put("permissionLevel", e.permissionLevel.name)
                put("resourcesAffected", e.resourcesAffected.take(240))
                put("approvalStatus", e.approvalStatus)
                put("executionResult", e.executionResult.take(300))
                put("rollbackAvailable", e.rollbackAvailable)
            })
        }
        runCatching {
            val tmp = File(auditLogFile.parentFile, "${auditLogFile.name}.tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (auditLogFile.exists()) auditLogFile.delete()
            if (!tmp.renameTo(auditLogFile)) {
                auditLogFile.writeText(arr.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_AUDIT_ENTRIES = 100
    }
}
