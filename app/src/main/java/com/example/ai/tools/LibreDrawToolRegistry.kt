package com.example.ai.tools

import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.model.LayerCategory
import com.example.model.PdfDocumentModel
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.example.viewmodel.AlignMode
import com.example.model.MagicToolMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Live operational state of a registered LibreDraw tool.
 * Never marks a tool OPERATIONAL simply because a class or model file exists.
 */
enum class ToolOperationalStatus(val label: String) {
    OPERATIONAL("Operational"),
    READY_WITH_FALLBACK("Ready (fallback)"),
    INSTALLED_NOT_INITIALIZED("Not initialized"),
    MODEL_MISSING("Model missing"),
    MODEL_INCOMPATIBLE("Model incompatible"),
    UNAVAILABLE("Unavailable"),
    FAILED("Failed")
}

data class ToolAvailability(
    val status: ToolOperationalStatus,
    val detail: String = "",
    val activeBackend: String = ""
) {
    val isUsable: Boolean
        get() = status == ToolOperationalStatus.OPERATIONAL ||
            status == ToolOperationalStatus.READY_WITH_FALLBACK
}

data class ToolArgumentSpec(
    val name: String,
    val type: String, // "string" | "number" | "integer" | "boolean"
    val required: Boolean,
    val description: String,
    val allowedValues: List<String> = emptyList()
)

data class LibreDrawToolDefinition(
    val id: String,
    val category: String,
    val description: String,
    val arguments: List<ToolArgumentSpec> = emptyList(),
    val requiresDocument: Boolean = true,
    val requiresConfirmation: Boolean = false,
    val isMutating: Boolean = false
)

data class ToolExecutionRequest(
    val toolId: String,
    val args: Map<String, Any?> = emptyMap(),
    val rationale: String = ""
)

data class ToolExecutionResult(
    val toolId: String,
    val success: Boolean,
    val summary: String,
    val dataJson: String = "",
    val affectedElementIds: List<String> = emptyList(),
    val backendUsed: String = "",
    val requiresUserPreview: Boolean = false,
    val errorCode: String? = null
)

/**
 * Structured record of a real executed editing operation for conversational memory & follow-ups.
 */
data class OperationRecord(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val toolId: String,
    val pageIndex: Int,
    val affectedElementIds: List<String> = emptyList(),
    val targetCoordsPt: String? = null,
    val summary: String,
    val success: Boolean,
    val backendUsed: String = ""
)

/**
 * Clean bridge interface implemented by PdfEditorViewModel (or test fakes) so the central tool
 * registry calls ONLY real LibreDraw editing functions without duplicating any editing engine.
 */
interface LibreDrawToolHost {
    fun currentDocument(): PdfDocumentModel?
    fun currentPageIndex(): Int
    fun currentPage(): PdfPageModel?
    fun selectedElementIds(): Set<String>
    fun isScannedPage(): Boolean
    fun hasPendingPreview(): Boolean
    fun lastStatusMessage(): String?
    fun lastVisualDiffSummary(): String?
    fun canUndo(): Boolean
    fun canRedo(): Boolean

    fun navigatePage(pageIndex: Int): Boolean
    fun searchDocument(query: String, caseSensitive: Boolean): List<String>
    fun extractText(allPages: Boolean): String
    fun compareWithOriginal(): String
    fun selectElement(elementId: String?): Boolean
    fun selectAllElements()
    fun invertSelection()
    fun selectByCategory(category: LayerCategory)

    fun insertText(
        text: String,
        xPt: Float?,
        yPt: Float?,
        fontSizePt: Float?,
        colorHex: String?,
        fontFamily: String? = null,
        bold: Boolean? = null,
        italic: Boolean? = null,
        alignment: TextAlignment? = null
    ): String?
    fun replaceText(elementId: String, newText: String): Boolean
    fun formatText(
        elementId: String,
        fontSizePt: Float?,
        colorHex: String?,
        bold: Boolean?,
        italic: Boolean?,
        alignment: TextAlignment?,
        fontFamily: String? = null,
        underline: Boolean? = null,
        lineSpacingMultiplier: Float? = null
    ): Boolean
    fun cleanTextBackground(elementId: String?): Boolean

    fun moveResizeElement(
        elementId: String,
        xPt: Float?,
        yPt: Float?,
        widthPt: Float?,
        heightPt: Float?,
        rotationDeg: Float?
    ): Boolean
    fun flipElement(elementId: String, horizontal: Boolean): Boolean
    fun updateShape(
        elementId: String,
        shapeType: ShapeType?,
        fillColorHex: String?,
        strokeColorHex: String?,
        strokeWidthPt: Float?,
        clearFill: Boolean
    ): Boolean
    fun duplicateElement(elementId: String): String?
    fun deleteElement(elementId: String): Boolean
    fun restoreDeletedElement(elementId: String?): String?
    fun changeOpacity(elementId: String, opacity: Float): Boolean
    fun reorderLayer(elementId: String, direction: String): Boolean
    fun adjustImage(
        elementId: String,
        brightness: Float?,
        contrast: Float?,
        saturation: Float?
    ): Boolean
    fun sharpenImage(elementId: String, strength: Float): Boolean
    fun enhanceImage(elementId: String): Boolean
    fun exportTransparentPng(elementId: String?): String?

    fun editTableCell(elementId: String, row: Int, col: Int, text: String): Boolean
    fun modifyTableStructure(elementId: String, operation: String, row: Int?, col: Int?): Boolean

    fun alignSelected(mode: AlignMode)
    fun groupSelected()
    fun ungroupSelected()
    fun toggleLockSelected()

    fun setPageBackgroundColor(colorHex: String?, applyToAllPages: Boolean)
    fun setBackgroundBlur(radiusPx: Float)
    fun setTransparentBackground(transparent: Boolean)
    fun restoreOriginalBackground(applyToAllPages: Boolean)
    fun removeBackground(targetColorHex: String?): Boolean
    fun changeRemovedBgColor(colorHex: String?)

    fun rotatePage(deltaDegrees: Int)
    fun cropPage(insetFraction: Float)
    fun duplicatePage()
    fun deletePage(): Boolean
    fun saveDocument()
    fun exportPdf()

    suspend fun runOcr(): ToolExecutionResult
    suspend fun runMagicDetect(): ToolExecutionResult
    suspend fun runMagicText(): ToolExecutionResult
    suspend fun runMagicSeparation(): ToolExecutionResult
    suspend fun runMagicBackground(): ToolExecutionResult
    suspend fun runSmartReconstruct(): ToolExecutionResult
    suspend fun runGeminiPosterRebuild(): ToolExecutionResult
    suspend fun runOfflineVisualRebuild(): ToolExecutionResult
    fun runVisualDiffQa(): String
    fun setMagicToolMode(mode: MagicToolMode)

    fun undo(): Boolean
    fun redo(): Boolean
    fun acceptPreview(): Boolean
    fun rejectPreview(): Boolean

    // --- Self-awareness, Admin (Levels 1-4), Navigation, Preferences & Online Research ---
    fun inspectAppCapabilities(): String = "Live capability inspection unavailable on this host."
    fun diagnoseAiModels(): String = "AI model diagnostics unavailable on this host."
    fun inspectPdfRendering(): String = "PDF rendering diagnostics unavailable on this host."
    fun getAdminAuditLog(): String = "No audit log available on this host."
    fun refreshServices(): String = "Service refresh unavailable on this host."
    fun clearTempCache(): String = "Temp cache cleanup unavailable on this host."
    fun validateModelSlot(slotName: String): ToolExecutionResult = ToolExecutionResult(
        toolId = "validate_model_slot",
        success = false,
        summary = "Model validation unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun openRecentDocument(query: String?): ToolExecutionResult = ToolExecutionResult(
        toolId = "open_recent_document",
        success = false,
        summary = "Recent document lookup unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun openAiModelsManager() {}
    fun openSkillsManager() {}
    fun openPageTools() {}
    fun openExportDialog() {}
    fun updateUserPreferences(
        language: String?,
        detailLevel: String?,
        exportFormat: String?,
        designNotes: String?
    ): String = "Preference updates unavailable on this host."
    suspend fun searchGitHub(query: String): String = "GitHub research unavailable on this host."
    suspend fun inspectGitHubRepo(owner: String, repo: String): String = "GitHub README lookup unavailable on this host."
    suspend fun searchHuggingFace(query: String): String = "Hugging Face search unavailable on this host."
    suspend fun searchWeb(query: String): String = "Web search unavailable on this host."
    fun searchPinterest(query: String): String = "Pinterest link builder unavailable on this host."

    // --- Multi-Provider Routing, Chat Modes, BGNinja, Safe ZIP, Coding Agent & Document Builder ---
    fun switchChatMode(modeName: String): ToolExecutionResult = ToolExecutionResult(
        toolId = "switch_chat_mode",
        success = false,
        summary = "Chat mode switching unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun checkProviderHealth(): String = "Provider health reporting unavailable on this host."
    suspend fun removeBackgroundBgNinja(elementId: String?): ToolExecutionResult = ToolExecutionResult(
        toolId = "remove_background_bgninja",
        success = false,
        summary = "BGNinja background removal unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun inspectUploadedFile(filePath: String): ToolExecutionResult = ToolExecutionResult(
        toolId = "inspect_uploaded_file",
        success = false,
        summary = "File inspection unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun inspectZipArchive(filePath: String): ToolExecutionResult = ToolExecutionResult(
        toolId = "inspect_zip_archive",
        success = false,
        summary = "ZIP inspection unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun extractZipArchive(filePath: String): ToolExecutionResult = ToolExecutionResult(
        toolId = "extract_zip_archive",
        success = false,
        summary = "ZIP extraction unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun createZipArchive(sourceDirPath: String, outputName: String): ToolExecutionResult = ToolExecutionResult(
        toolId = "create_zip_archive",
        success = false,
        summary = "ZIP creation unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun analyzeCodingProject(zipOrDirPath: String): ToolExecutionResult = ToolExecutionResult(
        toolId = "analyze_coding_project",
        success = false,
        summary = "Coding project analysis unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
    fun createDocumentFile(
        title: String,
        format: String,
        subtitle: String,
        content: String,
        tableCsv: String?
    ): ToolExecutionResult = ToolExecutionResult(
        toolId = "create_document_file",
        success = false,
        summary = "Document builder unavailable on this host.",
        errorCode = "UNAVAILABLE"
    )
}

/**
 * Central Controlled Tool Registry for LibreDraw.
 * Exposes ONLY real, working application capabilities with strict schema validation,
 * bounds checking, confirmation gates, and honest live operational status checks.
 */
class LibreDrawToolRegistry(
    private val host: LibreDrawToolHost
) {
    private val definitions: LinkedHashMap<String, LibreDrawToolDefinition> = linkedMapOf()

    init {
        registerAllTools()
    }

    private fun register(def: LibreDrawToolDefinition) {
        definitions[def.id] = def
    }

    fun getAllTools(): List<LibreDrawToolDefinition> = definitions.values.toList()

    fun getTool(toolId: String): LibreDrawToolDefinition? = definitions[toolId]

    fun hasTool(toolId: String): Boolean = definitions.containsKey(toolId)

    /**
     * Checks live operational readiness of [toolId] based on actual document state and ONNX model status.
     */
    fun checkAvailability(toolId: String): ToolAvailability {
        val def = definitions[toolId] ?: return ToolAvailability(
            status = ToolOperationalStatus.UNAVAILABLE,
            detail = "Tool '$toolId' is not registered."
        )
        val hasDoc = host.currentDocument() != null

        return when (toolId) {
            "run_ocr", "run_magic_text" -> {
                val detReady = OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_DET)
                val recReady = OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_REC)
                if (detReady && recReady) {
                    ToolAvailability(ToolOperationalStatus.OPERATIONAL, "PaddleOCR ONNX verified & ready", "PaddleOCR ONNX")
                } else {
                    val detail = listOf(
                        describeSlot(OnnxModelSlot.PADDLE_OCR_DET),
                        describeSlot(OnnxModelSlot.PADDLE_OCR_REC)
                    ).joinToString("; ")
                    ToolAvailability(
                        ToolOperationalStatus.READY_WITH_FALLBACK,
                        "$detail — using ML Kit Text Recognition fallback.",
                        "ML Kit Text Recognition"
                    )
                }
            }
            "run_magic_detect", "run_magic_separation" -> {
                val enc = OnnxModelManager.isModelReady(OnnxModelSlot.MOBILE_SAM_ENCODER)
                val dec = OnnxModelManager.isModelReady(OnnxModelSlot.MOBILE_SAM_DECODER)
                if (enc && dec) {
                    ToolAvailability(ToolOperationalStatus.OPERATIONAL, "MobileSAM ONNX verified & ready", "MobileSAM ONNX")
                } else {
                    val detail = listOf(
                        describeSlot(OnnxModelSlot.MOBILE_SAM_ENCODER),
                        describeSlot(OnnxModelSlot.MOBILE_SAM_DECODER)
                    ).joinToString("; ")
                    ToolAvailability(
                        ToolOperationalStatus.READY_WITH_FALLBACK,
                        "$detail — using OpenCV GrabCut fallback.",
                        "OpenCV GrabCut"
                    )
                }
            }
            "run_magic_background", "clean_text_background" -> {
                if (OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT)) {
                    ToolAvailability(ToolOperationalStatus.OPERATIONAL, "LaMa ONNX inpainting verified & ready", "LaMa ONNX")
                } else {
                    val detail = describeSlot(OnnxModelSlot.LAMA_INPAINT)
                    ToolAvailability(
                        ToolOperationalStatus.READY_WITH_FALLBACK,
                        "$detail — using OpenCV Telea inpainting fallback.",
                        "OpenCV Telea"
                    )
                }
            }
            "check_tool_status",
            "inspect_app_capabilities",
            "diagnose_ai_models",
            "inspect_pdf_rendering",
            "get_admin_audit_log",
            "refresh_services",
            "clear_temp_cache",
            "validate_model_slot",
            "open_recent_document",
            "open_ai_models_manager",
            "open_skills_manager",
            "open_page_tools",
            "open_export_dialog",
            "update_user_preferences",
            "search_github",
            "inspect_github_repo",
            "search_huggingface",
            "search_web",
            "search_pinterest",
            "switch_chat_mode",
            "check_provider_health",
            "inspect_uploaded_file",
            "inspect_zip_archive",
            "extract_zip_archive",
            "create_zip_archive",
            "analyze_coding_project",
            "create_document_file" -> ToolAvailability(ToolOperationalStatus.OPERATIONAL, "Available", "LibreDraw Control")
            "remove_background_bgninja" -> ToolAvailability(
                ToolOperationalStatus.OPERATIONAL,
                "External no-key API (requires consent & attribution: https://bgninja.com)",
                "BGNinja API"
            )
            else -> {
                if (def.requiresDocument && !hasDoc) {
                    ToolAvailability(ToolOperationalStatus.UNAVAILABLE, "No document is currently open.")
                } else {
                    ToolAvailability(ToolOperationalStatus.OPERATIONAL, "Ready", "LibreDraw Engine")
                }
            }
        }
    }

    private fun describeSlot(slot: OnnxModelSlot): String {
        if (!OnnxModelManager.isOrtRuntimeAvailable()) return "${slot.displayName}: ONNX runtime unavailable"
        if (!OnnxModelManager.isModelInstalled(slot)) return "${slot.displayName}: missing weights"
        if (slot == OnnxModelSlot.PADDLE_OCR_REC && !OnnxModelManager.hasPaddleOcrDictionary()) {
            return "${slot.displayName}: missing dictionary"
        }
        val contract = OnnxModelManager.getCachedContract(slot)
            ?: return "${slot.displayName}: installed, pending validation/smoke check"
        if (!contract.valid) return "${slot.displayName}: incompatible (${contract.error ?: "contract mismatch"})"
        if (!contract.smokeTestPassed) return "${slot.displayName}: pending smoke test"
        return "${slot.displayName}: ready"
    }

    /**
     * Produces a compact schema catalog injected into Gemini prompts so it only plans registered tools.
     */
    fun buildCompactToolCatalog(onlyToolIds: Set<String>? = null): String {
        val list = if (onlyToolIds.isNullOrEmpty()) {
            definitions.values.toList()
        } else {
            definitions.values.filter { it.id in onlyToolIds }
        }
        return buildString {
            for (tool in list) {
                val avail = checkAvailability(tool.id)
                val argSig = tool.arguments.joinToString(", ") { arg ->
                    val reqMark = if (arg.required) "*" else ""
                    val enumPart = if (arg.allowedValues.isNotEmpty()) "[${arg.allowedValues.joinToString("|")}]" else ""
                    "${arg.name}$reqMark:${arg.type}$enumPart"
                }
                val confirmMark = if (tool.requiresConfirmation) " [CONFIRM]" else ""
                appendLine("- ${tool.id}($argSig)$confirmMark [${avail.status.label}]: ${tool.description}")
            }
        }.trim()
    }

    /**
     * Validates a tool request strictly BEFORE executing it (rejects unregistered tools, missing required
     * arguments, invalid enums, and out-of-bounds page coordinates).
     */
    fun validateRequest(request: ToolExecutionRequest): String? {
        val def = definitions[request.toolId]
            ?: return "Rejected unregistered tool '${request.toolId}'."
        if (def.requiresDocument && host.currentDocument() == null) {
            return "Cannot execute '${request.toolId}': no document is open."
        }
        for (spec in def.arguments) {
            val raw = request.args[spec.name]
            if (spec.required && (raw == null || (raw is String && raw.isBlank()))) {
                return "Missing required argument '${spec.name}' for tool '${request.toolId}'."
            }
            if (raw != null && spec.allowedValues.isNotEmpty()) {
                val value = raw.toString().trim()
                if (spec.allowedValues.none { it.equals(value, ignoreCase = true) }) {
                    return "Invalid value '$value' for '${spec.name}'. Allowed: ${spec.allowedValues.joinToString(", ")}."
                }
            }
        }
        // Coordinate bounds validation when moving/resizing/inserting
        val page = host.currentPage()
        if (page != null && request.toolId in setOf("move_resize_element", "insert_text")) {
            val x = asFloat(request.args["xPt"])
            val y = asFloat(request.args["yPt"])
            val w = asFloat(request.args["widthPt"])
            val h = asFloat(request.args["heightPt"])
            if (x != null && (x < -page.widthPt || x > page.widthPt * 1.5f)) {
                return "xPt=$x is out of safe page bounds (0..${page.widthPt})."
            }
            if (y != null && (y < -page.heightPt || y > page.heightPt * 1.5f)) {
                return "yPt=$y is out of safe page bounds (0..${page.heightPt})."
            }
            if (w != null && (w <= 0f || w > page.widthPt * 2f)) {
                return "widthPt=$w must be positive and within page scale."
            }
            if (h != null && (h <= 0f || h > page.heightPt * 2f)) {
                return "heightPt=$h must be positive and within page scale."
            }
        }
        // Numeric range validation across editing tools
        asFloat(request.args["opacity"])?.let { op ->
            if (op !in 0f..1f) return "opacity=$op must be between 0.0 and 1.0."
        }
        asFloat(request.args["fontSizePt"])?.let { fs ->
            if (fs < 4f || fs > 240f) return "fontSizePt=$fs must be between 4 and 240."
        }
        asFloat(request.args["rotationDeg"])?.let { rot ->
            if (rot < -360f || rot > 360f) return "rotationDeg=$rot must be between -360 and 360."
        }
        asFloat(request.args["radiusPx"])?.let { r ->
            if (r < 0f || r > 40f) return "radiusPx=$r must be between 0 and 40."
        }
        asFloat(request.args["insetFraction"])?.let { ins ->
            if (ins < 0.01f || ins > 0.4f) return "insetFraction=$ins must be between 0.01 and 0.40."
        }
        asFloat(request.args["brightness"])?.let { b ->
            if (b < -1f || b > 1f) return "brightness=$b must be between -1.0 and 1.0."
        }
        asFloat(request.args["contrast"])?.let { c ->
            if (c < 0.2f || c > 2.5f) return "contrast=$c must be between 0.2 and 2.5."
        }
        asFloat(request.args["saturation"])?.let { s ->
            if (s < 0f || s > 2f) return "saturation=$s must be between 0.0 and 2.0."
        }
        return null
    }

    /**
     * Executes a single validated tool call through [host]. Never throws for expected failures.
     */
    suspend fun execute(request: ToolExecutionRequest): ToolExecutionResult {
        val validationError = validateRequest(request)
        if (validationError != null) {
            return ToolExecutionResult(
                toolId = request.toolId,
                success = false,
                summary = validationError,
                errorCode = "VALIDATION_FAILED"
            )
        }

        val avail = checkAvailability(request.toolId)
        return try {
            when (request.toolId) {
                "inspect_document" -> executeInspectDocument()
                "get_page_content" -> executeGetPageContent()
                "navigate_page" -> {
                    val pageNum = (asInt(request.args["pageNumber"]) ?: 1)
                    val idx = (pageNum - 1).coerceAtLeast(0)
                    val ok = host.navigatePage(idx)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Navigated to page $pageNum." else "Invalid page number $pageNum.",
                        backendUsed = avail.activeBackend
                    )
                }
                "search_document" -> {
                    val query = request.args["query"].toString()
                    val cs = asBoolean(request.args["caseSensitive"]) ?: false
                    val hits = host.searchDocument(query, cs)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = true,
                        summary = if (hits.isEmpty()) "No matches found for '$query'." else "Found ${hits.size} match(es) for '$query'.",
                        dataJson = JSONArray(hits).toString(),
                        backendUsed = avail.activeBackend
                    )
                }
                "extract_text" -> {
                    val allPages = asBoolean(request.args["allPages"]) ?: false
                    val extracted = host.extractText(allPages)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = true,
                        summary = if (extracted.isBlank()) "No editable text found (try run_ocr for scanned pages)." else "Extracted ${extracted.length} characters.",
                        dataJson = JSONObject().put("text", extracted).toString(),
                        backendUsed = avail.activeBackend
                    )
                }
                "compare_with_original" -> {
                    val msg = host.compareWithOriginal()
                    ToolExecutionResult(request.toolId, true, msg, backendUsed = avail.activeBackend)
                }
                "select_element" -> {
                    val id = request.args["elementId"]?.toString()?.takeIf { it.isNotBlank() }
                    val ok = host.selectElement(id)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) {
                            if (id == null) "Cleared selection." else "Selected element '$id'."
                        } else {
                            "Element '$id' not found on current page."
                        },
                        affectedElementIds = if (ok && id != null) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "select_all_elements" -> {
                    host.selectAllElements()
                    val ids = host.selectedElementIds().toList()
                    ToolExecutionResult(request.toolId, true, "Selected ${ids.size} element(s).", affectedElementIds = ids, backendUsed = avail.activeBackend)
                }
                "invert_selection" -> {
                    host.invertSelection()
                    val ids = host.selectedElementIds().toList()
                    ToolExecutionResult(request.toolId, true, "Inverted selection (${ids.size} selected).", affectedElementIds = ids, backendUsed = avail.activeBackend)
                }
                "select_by_category" -> {
                    val catName = request.args["category"].toString().uppercase()
                    val cat = LayerCategory.entries.firstOrNull { it.name.equals(catName, true) }
                        ?: return ToolExecutionResult(request.toolId, false, "Unknown category '$catName'.", errorCode = "BAD_CATEGORY")
                    host.selectByCategory(cat)
                    val ids = host.selectedElementIds().toList()
                    ToolExecutionResult(request.toolId, true, "Selected ${ids.size} $catName element(s).", affectedElementIds = ids, backendUsed = avail.activeBackend)
                }
                "insert_text" -> {
                    val text = request.args["text"].toString()
                    val align = request.args["alignment"]?.toString()?.let { a ->
                        TextAlignment.entries.firstOrNull { it.name.equals(a, ignoreCase = true) }
                    }
                    val newId = host.insertText(
                        text = text,
                        xPt = asFloat(request.args["xPt"]),
                        yPt = asFloat(request.args["yPt"]),
                        fontSizePt = asFloat(request.args["fontSizePt"]),
                        colorHex = request.args["colorHex"]?.toString(),
                        fontFamily = request.args["fontFamily"]?.toString()?.takeIf { it.isNotBlank() },
                        bold = asBoolean(request.args["bold"]),
                        italic = asBoolean(request.args["italic"]),
                        alignment = align
                    )
                    if (newId != null) {
                        ToolExecutionResult(request.toolId, true, "Inserted text '$text'.", affectedElementIds = listOf(newId), backendUsed = avail.activeBackend)
                    } else {
                        ToolExecutionResult(request.toolId, false, "Failed to insert text element.", errorCode = "INSERT_FAILED")
                    }
                }
                "replace_text" -> {
                    val id = request.args["elementId"].toString()
                    val newText = request.args["newText"].toString()
                    val ok = host.replaceText(id, newText)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Replaced text on '$id' with '$newText'." else "Text element '$id' not found or locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "format_text" -> {
                    val id = request.args["elementId"].toString()
                    val align = request.args["alignment"]?.toString()?.let { a ->
                        TextAlignment.entries.firstOrNull { it.name.equals(a, ignoreCase = true) }
                    }
                    val ok = host.formatText(
                        elementId = id,
                        fontSizePt = asFloat(request.args["fontSizePt"]),
                        colorHex = request.args["colorHex"]?.toString(),
                        bold = asBoolean(request.args["bold"]),
                        italic = asBoolean(request.args["italic"]),
                        alignment = align,
                        fontFamily = request.args["fontFamily"]?.toString()?.takeIf { it.isNotBlank() },
                        underline = asBoolean(request.args["underline"]),
                        lineSpacingMultiplier = asFloat(request.args["lineSpacingMultiplier"])
                    )
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Updated text formatting on '$id'." else "Text element '$id' not found or locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "clean_text_background" -> {
                    val id = request.args["elementId"]?.toString()?.takeIf { it.isNotBlank() }
                    val ok = host.cleanTextBackground(id)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Started background cleanup behind text (${avail.activeBackend})." else "Select a text element on a raster page first.",
                        affectedElementIds = listOfNotNull(id),
                        backendUsed = avail.activeBackend,
                        requiresUserPreview = ok
                    )
                }
                "move_resize_element" -> {
                    val id = request.args["elementId"].toString()
                    val ok = host.moveResizeElement(
                        elementId = id,
                        xPt = asFloat(request.args["xPt"]),
                        yPt = asFloat(request.args["yPt"]),
                        widthPt = asFloat(request.args["widthPt"]),
                        heightPt = asFloat(request.args["heightPt"]),
                        rotationDeg = asFloat(request.args["rotationDeg"])
                    )
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Updated position/size/rotation on '$id'." else "Element '$id' not found.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "duplicate_element" -> {
                    val id = request.args["elementId"].toString()
                    val newId = host.duplicateElement(id)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = newId != null,
                        summary = if (newId != null) "Duplicated '$id' as '$newId'." else "Element '$id' not found.",
                        affectedElementIds = listOfNotNull(newId),
                        backendUsed = avail.activeBackend
                    )
                }
                "flip_element" -> {
                    val id = request.args["elementId"].toString()
                    val horiz = request.args["axis"].toString().equals("HORIZONTAL", ignoreCase = true)
                    val ok = host.flipElement(id, horizontal = horiz)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Flipped '$id' ${if (horiz) "horizontally" else "vertically"}." else "Element '$id' not found or locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "update_shape" -> {
                    val id = request.args["elementId"].toString()
                    val st = request.args["shapeType"]?.toString()?.let { s ->
                        ShapeType.entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
                    }
                    val ok = host.updateShape(
                        elementId = id,
                        shapeType = st,
                        fillColorHex = request.args["fillColorHex"]?.toString()?.takeIf { it.isNotBlank() },
                        strokeColorHex = request.args["strokeColorHex"]?.toString()?.takeIf { it.isNotBlank() },
                        strokeWidthPt = asFloat(request.args["strokeWidthPt"]),
                        clearFill = asBoolean(request.args["clearFill"]) ?: false
                    )
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Updated shape '$id'." else "Shape element '$id' not found or locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "delete_element" -> {
                    val id = request.args["elementId"].toString()
                    val ok = host.deleteElement(id)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Deleted element '$id'." else "Element '$id' not found or locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "restore_deleted_element" -> {
                    val id = request.args["elementId"]?.toString()?.takeIf { it.isNotBlank() }
                    val restoredId = host.restoreDeletedElement(id)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = restoredId != null,
                        summary = if (restoredId != null) "Restored deleted element '$restoredId'." else "No deleted element available to restore.",
                        affectedElementIds = listOfNotNull(restoredId),
                        backendUsed = avail.activeBackend
                    )
                }
                "change_opacity" -> {
                    val id = request.args["elementId"].toString()
                    val op = (asFloat(request.args["opacity"]) ?: 1f).coerceIn(0f, 1f)
                    val ok = host.changeOpacity(id, op)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Set opacity of '$id' to ${(op * 100).toInt()}%." else "Element '$id' not found or locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "reorder_layer" -> {
                    val id = request.args["elementId"].toString()
                    val dir = request.args["direction"].toString().uppercase()
                    val ok = host.reorderLayer(id, dir)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Moved layer '$id' $dir." else "Could not reorder layer '$id'.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "adjust_image" -> {
                    val id = request.args["elementId"].toString()
                    val ok = host.adjustImage(
                        elementId = id,
                        brightness = asFloat(request.args["brightness"]),
                        contrast = asFloat(request.args["contrast"]),
                        saturation = asFloat(request.args["saturation"])
                    )
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Adjusted image properties on '$id'." else "Image element '$id' not found, has no bitmap, or is locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "sharpen_image" -> {
                    val id = request.args["elementId"].toString()
                    val strength = (asFloat(request.args["strength"]) ?: 1.0f).coerceIn(0.2f, 3.0f)
                    val ok = host.sharpenImage(id, strength)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Sharpened image '$id' (strength=$strength)." else "Image element '$id' not found, has no bitmap, or is locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = "3x3 Sharpen Kernel"
                    )
                }
                "enhance_image" -> {
                    val id = request.args["elementId"].toString()
                    val ok = host.enhanceImage(id)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Enhanced image '$id' (auto-contrast, saturation, mild sharpen)." else "Image element '$id' not found, has no bitmap, or is locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = "Auto Enhance Engine"
                    )
                }
                "export_transparent_png" -> {
                    val id = request.args["elementId"]?.toString()?.takeIf { it.isNotBlank() }
                    val fileName = host.exportTransparentPng(id)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = fileName != null,
                        summary = if (fileName != null) "Exported transparent PNG: $fileName" else "Select an image element with bitmap data first.",
                        affectedElementIds = listOfNotNull(id),
                        backendUsed = "ObjectSegmentationEngine"
                    )
                }
                "edit_table_cell" -> {
                    val id = request.args["elementId"].toString()
                    val row = asInt(request.args["row"]) ?: 0
                    val col = asInt(request.args["col"]) ?: 0
                    val text = request.args["text"].toString()
                    val ok = host.editTableCell(id, row, col, text)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Updated cell ($row,$col) in table '$id'." else "Table '$id' or cell ($row,$col) not found or locked.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "modify_table_structure" -> {
                    val id = request.args["elementId"].toString()
                    val op = request.args["operation"].toString().uppercase()
                    val ok = host.modifyTableStructure(
                        elementId = id,
                        operation = op,
                        row = asInt(request.args["row"]),
                        col = asInt(request.args["col"])
                    )
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Applied '$op' to table '$id'." else "Could not apply '$op' to table '$id'.",
                        affectedElementIds = if (ok) listOf(id) else emptyList(),
                        backendUsed = avail.activeBackend
                    )
                }
                "align_selected" -> {
                    val mode = AlignMode.entries.firstOrNull {
                        it.name.equals(request.args["mode"].toString(), ignoreCase = true)
                    } ?: return ToolExecutionResult(request.toolId, false, "Invalid align mode.", errorCode = "BAD_ARG")
                    host.alignSelected(mode)
                    ToolExecutionResult(request.toolId, true, "Aligned selected element(s) to $mode.", affectedElementIds = host.selectedElementIds().toList(), backendUsed = avail.activeBackend)
                }
                "group_selected" -> {
                    host.groupSelected()
                    ToolExecutionResult(request.toolId, true, "Grouped selected elements.", affectedElementIds = host.selectedElementIds().toList(), backendUsed = avail.activeBackend)
                }
                "ungroup_selected" -> {
                    host.ungroupSelected()
                    ToolExecutionResult(request.toolId, true, "Ungrouped selected elements.", affectedElementIds = host.selectedElementIds().toList(), backendUsed = avail.activeBackend)
                }
                "toggle_lock_selected" -> {
                    host.toggleLockSelected()
                    ToolExecutionResult(request.toolId, true, "Toggled lock on selected element(s).", affectedElementIds = host.selectedElementIds().toList(), backendUsed = avail.activeBackend)
                }
                "remove_background" -> {
                    val colorHex = request.args["targetColorHex"]?.toString()?.takeIf { it.isNotBlank() }
                    val ok = host.removeBackground(colorHex)
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = ok,
                        summary = if (ok) "Started background removal." else "No raster image or background available.",
                        backendUsed = avail.activeBackend,
                        requiresUserPreview = ok
                    )
                }
                "change_removed_bg_color" -> {
                    host.changeRemovedBgColor(request.args["colorHex"]?.toString()?.takeIf { it.isNotBlank() })
                    ToolExecutionResult(request.toolId, true, "Updated removed background color.", backendUsed = avail.activeBackend)
                }
                "set_page_bg_color" -> {
                    val colorHex = request.args["colorHex"]?.toString()?.takeIf { it.isNotBlank() }
                    val applyAll = asBoolean(request.args["applyToAllPages"]) ?: false
                    host.setPageBackgroundColor(colorHex, applyAll)
                    ToolExecutionResult(request.toolId, true, "Updated page background color to ${colorHex ?: "none"}.", backendUsed = avail.activeBackend)
                }
                "set_background_blur" -> {
                    val r = (asFloat(request.args["radiusPx"]) ?: 0f).coerceIn(0f, 30f)
                    host.setBackgroundBlur(r)
                    ToolExecutionResult(request.toolId, true, "Set background blur radius to ${r.toInt()} px.", backendUsed = avail.activeBackend)
                }
                "set_transparent_background" -> {
                    val t = asBoolean(request.args["transparent"]) ?: true
                    host.setTransparentBackground(t)
                    ToolExecutionResult(request.toolId, true, if (t) "Enabled transparent background." else "Disabled transparent background.", backendUsed = avail.activeBackend)
                }
                "restore_original_background" -> {
                    val applyAll = asBoolean(request.args["applyToAllPages"]) ?: false
                    host.restoreOriginalBackground(applyAll)
                    ToolExecutionResult(request.toolId, true, "Restored original page background.", backendUsed = avail.activeBackend)
                }
                "rotate_page" -> {
                    val delta = asInt(request.args["deltaDegrees"]) ?: 90
                    host.rotatePage(delta)
                    ToolExecutionResult(request.toolId, true, "Rotated current page by ${delta}°.", backendUsed = avail.activeBackend)
                }
                "crop_page" -> {
                    val inset = (asFloat(request.args["insetFraction"]) ?: 0.05f).coerceIn(0.01f, 0.35f)
                    host.cropPage(inset)
                    ToolExecutionResult(request.toolId, true, "Cropped page margins by ${(inset * 100).toInt()}%.", backendUsed = avail.activeBackend)
                }
                "duplicate_page" -> {
                    host.duplicatePage()
                    ToolExecutionResult(request.toolId, true, "Duplicated current page.", backendUsed = avail.activeBackend)
                }
                "delete_page" -> {
                    val ok = host.deletePage()
                    ToolExecutionResult(request.toolId, ok, if (ok) "Deleted current page." else "Cannot delete the only remaining page.", backendUsed = avail.activeBackend)
                }
                "save_document" -> {
                    host.saveDocument()
                    ToolExecutionResult(request.toolId, true, host.lastStatusMessage() ?: "Save triggered.", backendUsed = avail.activeBackend)
                }
                "export_pdf" -> {
                    host.exportPdf()
                    ToolExecutionResult(request.toolId, true, host.lastStatusMessage() ?: "PDF export started.", backendUsed = avail.activeBackend)
                }
                "run_ocr" -> host.runOcr()
                "run_magic_detect" -> host.runMagicDetect()
                "run_magic_text" -> host.runMagicText()
                "run_magic_separation" -> host.runMagicSeparation()
                "run_magic_background" -> host.runMagicBackground()
                "run_smart_reconstruct" -> host.runSmartReconstruct()
                "run_gemini_poster_rebuild" -> host.runGeminiPosterRebuild()
                "run_offline_visual_rebuild" -> host.runOfflineVisualRebuild()
                "run_visual_diff_qa" -> {
                    val msg = host.runVisualDiffQa()
                    ToolExecutionResult(request.toolId, true, host.lastVisualDiffSummary() ?: msg, backendUsed = "VisualReconstructionValidator")
                }
                "set_magic_tool_mode" -> {
                    val modeName = request.args["mode"].toString().uppercase()
                    val mode = MagicToolMode.entries.firstOrNull { it.name.equals(modeName, ignoreCase = true) }
                        ?: return ToolExecutionResult(request.toolId, false, "Unknown magic mode '$modeName'.", errorCode = "BAD_ARG")
                    host.setMagicToolMode(mode)
                    ToolExecutionResult(request.toolId, true, "Switched interactive tool to ${mode.name}.", backendUsed = avail.activeBackend)
                }
                "undo_last_action" -> {
                    val ok = host.undo()
                    ToolExecutionResult(request.toolId, ok, if (ok) "Undid last change." else "Nothing to undo.", backendUsed = avail.activeBackend)
                }
                "redo_last_action" -> {
                    val ok = host.redo()
                    ToolExecutionResult(request.toolId, ok, if (ok) "Redid change." else "Nothing to redo.", backendUsed = avail.activeBackend)
                }
                "accept_preview" -> {
                    val ok = host.acceptPreview()
                    ToolExecutionResult(request.toolId, ok, if (ok) "Accepted preview." else "No active preview to accept.", backendUsed = avail.activeBackend)
                }
                "reject_preview" -> {
                    val ok = host.rejectPreview()
                    ToolExecutionResult(request.toolId, ok, if (ok) "Rejected preview and reverted." else "No active preview to reject.", backendUsed = avail.activeBackend)
                }
                "check_tool_status" -> {
                    val statuses = JSONArray()
                    for (t in definitions.keys) {
                        val a = checkAvailability(t)
                        statuses.put(JSONObject().apply {
                            put("tool", t)
                            put("status", a.status.label)
                            put("backend", a.activeBackend)
                            put("detail", a.detail)
                        })
                    }
                    ToolExecutionResult(
                        toolId = request.toolId,
                        success = true,
                        summary = "Checked status of ${definitions.size} registered tool(s).",
                        dataJson = statuses.toString(),
                        backendUsed = "Local"
                    )
                }
                "inspect_app_capabilities" -> {
                    val report = host.inspectAppCapabilities()
                    ToolExecutionResult(request.toolId, true, "Collected live app capability inventory.", dataJson = report, backendUsed = "LibreDraw Control")
                }
                "diagnose_ai_models" -> {
                    val report = host.diagnoseAiModels()
                    ToolExecutionResult(request.toolId, true, "Diagnosed ONNX & AI engine statuses.", dataJson = report, backendUsed = "OnnxModelManager")
                }
                "inspect_pdf_rendering" -> {
                    val report = host.inspectPdfRendering()
                    ToolExecutionResult(request.toolId, true, "Inspected current page rendering state.", dataJson = report, backendUsed = "PdfParser Diagnostics")
                }
                "get_admin_audit_log" -> {
                    val report = host.getAdminAuditLog()
                    ToolExecutionResult(request.toolId, true, "Loaded recent admin audit entries.", dataJson = report, backendUsed = "Admin Audit")
                }
                "refresh_services" -> {
                    val msg = host.refreshServices()
                    ToolExecutionResult(request.toolId, true, msg, backendUsed = "LibreDraw Control")
                }
                "clear_temp_cache" -> {
                    val msg = host.clearTempCache()
                    ToolExecutionResult(request.toolId, true, msg, backendUsed = "Cache Maintenance")
                }
                "validate_model_slot" -> {
                    val slotName = request.args["slotName"]?.toString().orEmpty()
                    host.validateModelSlot(slotName)
                }
                "open_recent_document" -> {
                    val query = request.args["query"]?.toString()?.takeIf { it.isNotBlank() }
                    host.openRecentDocument(query)
                }
                "open_ai_models_manager" -> {
                    host.openAiModelsManager()
                    ToolExecutionResult(request.toolId, true, "Opened AI Engines & Local Models dialog.", backendUsed = "LibreDraw Control")
                }
                "open_skills_manager" -> {
                    host.openSkillsManager()
                    ToolExecutionResult(request.toolId, true, "Opened AI Skills Registry dialog.", backendUsed = "LibreDraw Control")
                }
                "open_page_tools" -> {
                    host.openPageTools()
                    ToolExecutionResult(request.toolId, true, "Opened Page Tools dialog.", backendUsed = "LibreDraw Control")
                }
                "open_export_dialog" -> {
                    host.openExportDialog()
                    ToolExecutionResult(request.toolId, true, "Opened Export dialog.", backendUsed = "LibreDraw Control")
                }
                "update_user_preferences" -> {
                    val msg = host.updateUserPreferences(
                        language = request.args["language"]?.toString()?.takeIf { it.isNotBlank() },
                        detailLevel = request.args["detailLevel"]?.toString()?.takeIf { it.isNotBlank() },
                        exportFormat = request.args["exportFormat"]?.toString()?.takeIf { it.isNotBlank() },
                        designNotes = request.args["designNotes"]?.toString()?.takeIf { it.isNotBlank() }
                    )
                    ToolExecutionResult(request.toolId, true, msg, backendUsed = "AiConversationMemory")
                }
                "search_github" -> {
                    val query = request.args["query"].toString()
                    val report = host.searchGitHub(query)
                    ToolExecutionResult(request.toolId, !report.contains("Unavailable for"), "Searched GitHub for '$query'.", dataJson = report, backendUsed = "GitHub REST API")
                }
                "inspect_github_repo" -> {
                    val owner = request.args["owner"].toString()
                    val repo = request.args["repo"].toString()
                    val report = host.inspectGitHubRepo(owner, repo)
                    ToolExecutionResult(request.toolId, !report.contains("Unavailable for"), "Inspected README for $owner/$repo.", dataJson = report, backendUsed = "GitHub REST API")
                }
                "search_huggingface" -> {
                    val query = request.args["query"].toString()
                    val report = host.searchHuggingFace(query)
                    ToolExecutionResult(request.toolId, !report.contains("Unavailable for"), "Searched Hugging Face for '$query'.", dataJson = report, backendUsed = "Hugging Face API")
                }
                "search_web" -> {
                    val query = request.args["query"].toString()
                    val report = host.searchWeb(query)
                    ToolExecutionResult(request.toolId, !report.contains("Unavailable for"), "Looked up web reference for '$query'.", dataJson = report, backendUsed = "DuckDuckGo Instant Answer")
                }
                "search_pinterest" -> {
                    val query = request.args["query"].toString()
                    val report = host.searchPinterest(query)
                    ToolExecutionResult(request.toolId, true, "Prepared Pinterest inspiration link for '$query'.", dataJson = report, backendUsed = "Curated Search Link")
                }
                "switch_chat_mode" -> host.switchChatMode(request.args["mode"].toString())
                "check_provider_health" -> {
                    val report = host.checkProviderHealth()
                    ToolExecutionResult(request.toolId, true, "Checked AI provider health.", dataJson = report, backendUsed = "AiProviderRouter")
                }
                "remove_background_bgninja" -> {
                    val id = request.args["elementId"]?.toString()?.takeIf { it.isNotBlank() }
                    host.removeBackgroundBgNinja(id)
                }
                "inspect_uploaded_file" -> host.inspectUploadedFile(request.args["filePath"].toString())
                "inspect_zip_archive" -> host.inspectZipArchive(request.args["filePath"].toString())
                "extract_zip_archive" -> host.extractZipArchive(request.args["filePath"].toString())
                "create_zip_archive" -> host.createZipArchive(
                    sourceDirPath = request.args["sourceDirPath"].toString(),
                    outputName = request.args["outputName"].toString()
                )
                "analyze_coding_project" -> host.analyzeCodingProject(request.args["zipOrDirPath"].toString())
                "create_document_file" -> host.createDocumentFile(
                    title = request.args["title"].toString(),
                    format = request.args["format"].toString(),
                    subtitle = request.args["subtitle"]?.toString().orEmpty(),
                    content = request.args["content"]?.toString().orEmpty(),
                    tableCsv = request.args["tableCsv"]?.toString()?.takeIf { it.isNotBlank() }
                )
                else -> ToolExecutionResult(request.toolId, false, "Tool '${request.toolId}' has no execution handler.", errorCode = "NO_HANDLER")
            }
        } catch (t: Throwable) {
            ToolExecutionResult(
                toolId = request.toolId,
                success = false,
                summary = "Tool '${request.toolId}' failed: ${t.message ?: t.javaClass.simpleName}",
                errorCode = "EXECUTION_ERROR"
            )
        }
    }

    private fun executeInspectDocument(): ToolExecutionResult {
        val doc = host.currentDocument() ?: return ToolExecutionResult("inspect_document", false, "No document open.")
        val page = host.currentPage()
        val obj = JSONObject().apply {
            put("title", doc.title)
            put("pageCount", doc.pageCount)
            put("isImageDocument", doc.isImageDocument)
            put("currentPageNumber", host.currentPageIndex() + 1)
            put("isScannedPage", host.isScannedPage())
            put("canUndo", host.canUndo())
            put("canRedo", host.canRedo())
            put("hasPendingPreview", host.hasPendingPreview())
            if (page != null) {
                put("pageWidthPt", page.widthPt)
                put("pageHeightPt", page.heightPt)
                put("elementCount", page.activeElements.size)
                put("hasRasterBackground", (page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap) != null)
            }
        }
        return ToolExecutionResult(
            toolId = "inspect_document",
            success = true,
            summary = "'${doc.title}' (${doc.pageCount} page(s)), page ${host.currentPageIndex() + 1}: ${page?.activeElements?.size ?: 0} element(s).",
            dataJson = obj.toString(),
            backendUsed = "LibreDraw Engine"
        )
    }

    private fun executeGetPageContent(): ToolExecutionResult {
        val page = host.currentPage() ?: return ToolExecutionResult("get_page_content", false, "No active page.")
        val selected = host.selectedElementIds()
        val active = page.activeElements
        val items = JSONArray()
        for (elem in active.take(60)) {
            items.put(elementSummaryJson(elem, elem.id in selected))
        }
        val obj = JSONObject().apply {
            put("pageIndex", host.currentPageIndex())
            put("pageNumber", host.currentPageIndex() + 1)
            put("widthPt", page.widthPt)
            put("heightPt", page.heightPt)
            put("totalElements", active.size)
            put("selectedIds", JSONArray(selected.toList()))
            put("elements", items)
        }
        return ToolExecutionResult(
            toolId = "get_page_content",
            success = true,
            summary = "Loaded ${active.size} element(s) from page ${host.currentPageIndex() + 1}.",
            dataJson = obj.toString(),
            backendUsed = "LibreDraw Engine"
        )
    }

    private fun elementSummaryJson(elem: PdfElement, isSelected: Boolean): JSONObject = JSONObject().apply {
        put("id", elem.id)
        put("type", elem.javaClass.simpleName)
        put("name", elem.displayName)
        put("category", elem.layerCategory.name)
        put("xPt", elem.bounds.left)
        put("yPt", elem.bounds.top)
        put("wPt", elem.bounds.width)
        put("hPt", elem.bounds.height)
        put("rotationDeg", elem.rotation)
        put("opacity", elem.opacity)
        put("locked", elem.isLocked)
        put("selected", isSelected)
        when (elem) {
            is PdfTextElement -> {
                put("text", elem.text.take(120))
                put("fontSizePt", elem.fontSizePt)
                put("alignment", elem.alignment.name)
                put("colorHex", "#%06X".format(0xFFFFFF and elem.colorArgb.toInt()))
            }
            is PdfImageElement -> {
                put("fitMode", elem.fitMode.name)
                put("hasBitmap", elem.bitmap != null)
            }
            is PdfTableElement -> {
                put("rows", elem.rows)
                put("cols", elem.cols)
            }
            is PdfShapeElement -> {
                put("shapeType", elem.shapeType.name)
            }
            else -> Unit
        }
    }

    private fun registerAllTools() {
        register(LibreDrawToolDefinition("inspect_document", "Document", "Read document title, page count, dimensions, and scanned/raster state."))
        register(LibreDrawToolDefinition("get_page_content", "Document", "List editable elements, IDs, text snippets, bounds, categories, and selection on current page."))
        register(LibreDrawToolDefinition("navigate_page", "Document", "Switch to a specific 1-based page number.",
            arguments = listOf(ToolArgumentSpec("pageNumber", "integer", true, "1-based page number"))))
        register(LibreDrawToolDefinition("search_document", "Document", "Search text across all pages.",
            arguments = listOf(
                ToolArgumentSpec("query", "string", true, "Search query text"),
                ToolArgumentSpec("caseSensitive", "boolean", false, "Case sensitive search")
            )))
        register(LibreDrawToolDefinition("extract_text", "Document", "Extract all editable text from the current page or entire document.",
            arguments = listOf(ToolArgumentSpec("allPages", "boolean", false, "True to extract across all pages"))))
        register(LibreDrawToolDefinition("compare_with_original", "Document", "Compare working document against original unmodified copy."))
        register(LibreDrawToolDefinition("rotate_page", "Document", "Rotate current page by delta degrees (90, -90, 180).",
            arguments = listOf(ToolArgumentSpec("deltaDegrees", "integer", false, "Rotation degrees")), isMutating = true))
        register(LibreDrawToolDefinition("crop_page", "Document", "Crop page margins evenly by fraction (0.01..0.40).",
            arguments = listOf(ToolArgumentSpec("insetFraction", "number", false, "Margin inset fraction")), isMutating = true))
        register(LibreDrawToolDefinition("duplicate_page", "Document", "Duplicate the current page.", isMutating = true))
        register(LibreDrawToolDefinition("delete_page", "Document", "Delete the current page.", requiresConfirmation = true, isMutating = true))
        register(LibreDrawToolDefinition("save_document", "Document", "Save editable working copy of the document."))
        register(LibreDrawToolDefinition("export_pdf", "Document", "Export document to PDF copy."))

        register(LibreDrawToolDefinition("select_element", "Selection", "Select an element by ID (omit elementId to clear).",
            arguments = listOf(ToolArgumentSpec("elementId", "string", false, "Target element ID"))))
        register(LibreDrawToolDefinition("select_all_elements", "Selection", "Select all elements on the current page."))
        register(LibreDrawToolDefinition("invert_selection", "Selection", "Invert element selection on the current page."))
        register(LibreDrawToolDefinition("select_by_category", "Selection", "Select elements by LayerCategory.",
            arguments = listOf(ToolArgumentSpec("category", "string", true, "Category name", LayerCategory.entries.map { it.name }))))

        register(LibreDrawToolDefinition("insert_text", "Text", "Insert a new editable text element on the current page.",
            arguments = listOf(
                ToolArgumentSpec("text", "string", true, "Text to insert"),
                ToolArgumentSpec("xPt", "number", false, "Left X coordinate in points"),
                ToolArgumentSpec("yPt", "number", false, "Top Y coordinate in points"),
                ToolArgumentSpec("fontSizePt", "number", false, "Font size in points"),
                ToolArgumentSpec("colorHex", "string", false, "Hex color like #111827"),
                ToolArgumentSpec("fontFamily", "string", false, "Font family e.g. Arial, Times, Courier"),
                ToolArgumentSpec("bold", "boolean", false, "Bold weight"),
                ToolArgumentSpec("italic", "boolean", false, "Italic style"),
                ToolArgumentSpec("alignment", "string", false, "Alignment", TextAlignment.entries.map { it.name })
            ), isMutating = true))
        register(LibreDrawToolDefinition("replace_text", "Text", "Replace text content of an editable text element.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Target text element ID"),
                ToolArgumentSpec("newText", "string", true, "Replacement text")
            ), isMutating = true))
        register(LibreDrawToolDefinition("format_text", "Text", "Change font, size, color, bold, italic, underline, spacing, or alignment of text.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Target text element ID"),
                ToolArgumentSpec("fontSizePt", "number", false, "Font size in points"),
                ToolArgumentSpec("colorHex", "string", false, "Hex color like #DC2626"),
                ToolArgumentSpec("bold", "boolean", false, "Bold weight"),
                ToolArgumentSpec("italic", "boolean", false, "Italic style"),
                ToolArgumentSpec("underline", "boolean", false, "Underline style"),
                ToolArgumentSpec("fontFamily", "string", false, "Font family"),
                ToolArgumentSpec("lineSpacingMultiplier", "number", false, "Line spacing multiplier"),
                ToolArgumentSpec("alignment", "string", false, "Alignment", TextAlignment.entries.map { it.name })
            ), isMutating = true))
        register(LibreDrawToolDefinition("clean_text_background", "Text", "Inpaint raster background behind selected or specified text element.",
            arguments = listOf(ToolArgumentSpec("elementId", "string", false, "Text element ID")), isMutating = true))

        register(LibreDrawToolDefinition("move_resize_element", "Object", "Move, resize, or rotate an element.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Target element ID"),
                ToolArgumentSpec("xPt", "number", false, "Left X in points"),
                ToolArgumentSpec("yPt", "number", false, "Top Y in points"),
                ToolArgumentSpec("widthPt", "number", false, "Width in points"),
                ToolArgumentSpec("heightPt", "number", false, "Height in points"),
                ToolArgumentSpec("rotationDeg", "number", false, "Rotation degrees")
            ), isMutating = true))
        register(LibreDrawToolDefinition("flip_element", "Object", "Flip an element horizontally or vertically.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Target element ID"),
                ToolArgumentSpec("axis", "string", true, "Flip axis", listOf("HORIZONTAL", "VERTICAL"))
            ), isMutating = true))
        register(LibreDrawToolDefinition("update_shape", "Object", "Change shape type, fill color, stroke color, or stroke width.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Shape element ID"),
                ToolArgumentSpec("shapeType", "string", false, "Shape type", ShapeType.entries.map { it.name }),
                ToolArgumentSpec("fillColorHex", "string", false, "Fill hex color"),
                ToolArgumentSpec("strokeColorHex", "string", false, "Stroke hex color"),
                ToolArgumentSpec("strokeWidthPt", "number", false, "Stroke width in points"),
                ToolArgumentSpec("clearFill", "boolean", false, "True to make fill transparent")
            ), isMutating = true))
        register(LibreDrawToolDefinition("duplicate_element", "Object", "Duplicate an element on the current page.",
            arguments = listOf(ToolArgumentSpec("elementId", "string", true, "Target element ID")), isMutating = true))
        register(LibreDrawToolDefinition("delete_element", "Object", "Delete an element by ID.",
            arguments = listOf(ToolArgumentSpec("elementId", "string", true, "Target element ID")),
            requiresConfirmation = true, isMutating = true))
        register(LibreDrawToolDefinition("restore_deleted_element", "Object", "Restore a previously deleted element (or latest deleted).",
            arguments = listOf(ToolArgumentSpec("elementId", "string", false, "Deleted element ID (optional)")), isMutating = true))
        register(LibreDrawToolDefinition("change_opacity", "Object", "Change element opacity (0.0..1.0).",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Target element ID"),
                ToolArgumentSpec("opacity", "number", true, "Opacity 0.0 to 1.0")
            ), isMutating = true))
        register(LibreDrawToolDefinition("reorder_layer", "Layer", "Change element z-order.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Target element ID"),
                ToolArgumentSpec("direction", "string", true, "Layer move", listOf("FRONT", "BACK", "FORWARD", "BACKWARD"))
            ), isMutating = true))
        register(LibreDrawToolDefinition("align_selected", "Layer", "Align currently selected elements.",
            arguments = listOf(ToolArgumentSpec("mode", "string", true, "Alignment", AlignMode.entries.map { it.name })), isMutating = true))
        register(LibreDrawToolDefinition("group_selected", "Layer", "Group currently selected elements.", isMutating = true))
        register(LibreDrawToolDefinition("ungroup_selected", "Layer", "Ungroup currently selected elements.", isMutating = true))
        register(LibreDrawToolDefinition("toggle_lock_selected", "Layer", "Lock or unlock selected elements.", isMutating = true))

        register(LibreDrawToolDefinition("adjust_image", "Image", "Adjust brightness, contrast, or saturation of an image element.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Image element ID"),
                ToolArgumentSpec("brightness", "number", false, "Brightness (-1..1)"),
                ToolArgumentSpec("contrast", "number", false, "Contrast (0.2..2.5)"),
                ToolArgumentSpec("saturation", "number", false, "Saturation (0..2)")
            ), isMutating = true))
        register(LibreDrawToolDefinition("sharpen_image", "Image", "Sharpen an image element with a 3x3 Laplacian kernel.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Image element ID"),
                ToolArgumentSpec("strength", "number", false, "Sharpen strength (0.2..3.0)")
            ), isMutating = true))
        register(LibreDrawToolDefinition("enhance_image", "Image", "Auto-enhance image element (balanced contrast, saturation, mild sharpen).",
            arguments = listOf(ToolArgumentSpec("elementId", "string", true, "Image element ID")), isMutating = true))
        register(LibreDrawToolDefinition("export_transparent_png", "Image", "Export an image element (with alpha mask if present) as transparent PNG.",
            arguments = listOf(ToolArgumentSpec("elementId", "string", false, "Image element ID"))))

        register(LibreDrawToolDefinition("edit_table_cell", "Table", "Update text in a specific cell of a table element.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Table element ID"),
                ToolArgumentSpec("row", "integer", true, "0-based row index"),
                ToolArgumentSpec("col", "integer", true, "0-based column index"),
                ToolArgumentSpec("text", "string", true, "New cell text")
            ), isMutating = true))
        register(LibreDrawToolDefinition("modify_table_structure", "Table", "Insert/delete rows or columns, or merge/split cells in a table.",
            arguments = listOf(
                ToolArgumentSpec("elementId", "string", true, "Table element ID"),
                ToolArgumentSpec("operation", "string", true, "Table operation",
                    listOf("INSERT_ROW", "DELETE_ROW", "INSERT_COL", "DELETE_COL", "MERGE_RIGHT", "MERGE_DOWN", "SPLIT")),
                ToolArgumentSpec("row", "integer", false, "0-based row index"),
                ToolArgumentSpec("col", "integer", false, "0-based column index")
            ), isMutating = true))

        register(LibreDrawToolDefinition("remove_background", "Background", "Remove background from selected image or active page.",
            arguments = listOf(ToolArgumentSpec("targetColorHex", "string", false, "Optional target color hex")), isMutating = true))
        register(LibreDrawToolDefinition("change_removed_bg_color", "Background", "Set fill color behind removed background.",
            arguments = listOf(ToolArgumentSpec("colorHex", "string", false, "Hex color or empty for transparent")), isMutating = true))
        register(LibreDrawToolDefinition("set_page_bg_color", "Background", "Set page backdrop color.",
            arguments = listOf(
                ToolArgumentSpec("colorHex", "string", false, "Hex color like #FFFFFF"),
                ToolArgumentSpec("applyToAllPages", "boolean", false, "Apply to all pages")
            ), isMutating = true))
        register(LibreDrawToolDefinition("set_background_blur", "Background", "Blur raster page background.",
            arguments = listOf(ToolArgumentSpec("radiusPx", "number", true, "Blur radius in px (0..30)")), isMutating = true))
        register(LibreDrawToolDefinition("set_transparent_background", "Background", "Toggle transparent page background.",
            arguments = listOf(ToolArgumentSpec("transparent", "boolean", true, "True for transparent")), isMutating = true))
        register(LibreDrawToolDefinition("restore_original_background", "Background", "Restore original unmodified page background.",
            arguments = listOf(ToolArgumentSpec("applyToAllPages", "boolean", false, "Apply to all pages")),
            requiresConfirmation = true, isMutating = true))

        register(LibreDrawToolDefinition("run_ocr", "AI", "Run OCR (PaddleOCR ONNX or ML Kit fallback) on current scanned page.", isMutating = true))
        register(LibreDrawToolDefinition("run_magic_detect", "AI", "Detect objects/regions on raster page (MobileSAM or OpenCV fallback).", isMutating = true))
        register(LibreDrawToolDefinition("run_magic_text", "AI", "Extract editable text layers from raster page.", isMutating = true))
        register(LibreDrawToolDefinition("run_magic_separation", "AI", "Separate foreground objects from background.", isMutating = true))
        register(LibreDrawToolDefinition("run_magic_background", "AI", "Reconstruct raster background (LaMa ONNX or OpenCV Telea fallback).", isMutating = true))
        register(LibreDrawToolDefinition("run_smart_reconstruct", "AI", "Run full orchestrated document reconstruction pipeline.", isMutating = true))
        register(LibreDrawToolDefinition("run_gemini_poster_rebuild", "AI", "Decompose poster into typed layers using Gemini Vision.", isMutating = true))
        register(LibreDrawToolDefinition("run_offline_visual_rebuild", "AI", "Decompose visual page offline into editable layers.", isMutating = true))
        register(LibreDrawToolDefinition("run_visual_diff_qa", "AI", "Run visual diff QA comparing reconstructed page vs original."))
        register(LibreDrawToolDefinition("set_magic_tool_mode", "Selection", "Activate interactive Magic Studio mode on canvas.",
            arguments = listOf(ToolArgumentSpec("mode", "string", true, "Magic mode", MagicToolMode.entries.map { it.name }))))

        register(LibreDrawToolDefinition("undo_last_action", "History", "Undo the last document edit.", requiresDocument = false, isMutating = true))
        register(LibreDrawToolDefinition("redo_last_action", "History", "Redo the last undone edit.", requiresDocument = false, isMutating = true))
        register(LibreDrawToolDefinition("accept_preview", "History", "Accept active AI preview.", requiresDocument = false))
        register(LibreDrawToolDefinition("reject_preview", "History", "Reject active AI preview and revert.", requiresDocument = false))
        register(LibreDrawToolDefinition("check_tool_status", "System", "Report live operational status and active backend of every tool.", requiresDocument = false))
        // Level 1: Read & Explain
        register(LibreDrawToolDefinition("inspect_app_capabilities", "System", "Return live inventory of LibreDraw screens, file formats, tools, skills, ONNX models, and limits.", requiresDocument = false))
        register(LibreDrawToolDefinition("diagnose_ai_models", "System", "Inspect installed/ready/missing ONNX model slots, dictionary status, and fallbacks.", requiresDocument = false))
        register(LibreDrawToolDefinition("inspect_pdf_rendering", "System", "Inspect current page text colors, opacity, invisible OCR layers, image rotations, and table metadata."))
        register(LibreDrawToolDefinition("get_admin_audit_log", "Admin", "Show recent administrative actions, permission levels, approvals, and results.", requiresDocument = false))
        // Level 2: Safe Reversible Operations
        register(LibreDrawToolDefinition("refresh_services", "Admin", "Re-discover skills, refresh ONNX model statuses, and reload dashboard lists.", requiresDocument = false))
        register(LibreDrawToolDefinition("clear_temp_cache", "Admin", "Safely clear only temporary cache files without touching documents, models, or memory.", requiresDocument = false))
        register(LibreDrawToolDefinition("update_user_preferences", "Memory", "Save persistent user preferences for language, response detail, export format, or design notes.",
            arguments = listOf(
                ToolArgumentSpec("language", "string", false, "Preferred language e.g. Auto, English, Kiswahili"),
                ToolArgumentSpec("detailLevel", "string", false, "Response detail", listOf("CONCISE", "BALANCED", "DETAILED")),
                ToolArgumentSpec("exportFormat", "string", false, "Default export format e.g. PDF, PNG, JPG"),
                ToolArgumentSpec("designNotes", "string", false, "Short design preference note")
            ), requiresDocument = false))
        // Level 3: Repair (Approval Required)
        register(LibreDrawToolDefinition("validate_model_slot", "Admin", "Re-validate and smoke-test an installed ONNX model slot.",
            arguments = listOf(ToolArgumentSpec("slotName", "string", true, "ONNX slot name", OnnxModelSlot.entries.map { it.name })),
            requiresDocument = false, requiresConfirmation = true))
        // Central App Navigation Controls
        register(LibreDrawToolDefinition("open_recent_document", "Navigation", "Open a recent document matching an optional title query.",
            arguments = listOf(ToolArgumentSpec("query", "string", false, "Optional title or filename filter")), requiresDocument = false))
        register(LibreDrawToolDefinition("open_ai_models_manager", "Navigation", "Open AI Engines & Local Models dialog (install/verify ONNX models & PaddleOCR dict).", requiresDocument = false))
        register(LibreDrawToolDefinition("open_skills_manager", "Navigation", "Open AI Skills Registry dialog (enable/disable/import skills).", requiresDocument = false))
        register(LibreDrawToolDefinition("open_page_tools", "Navigation", "Open Page Tools dialog (rotate, crop, duplicate, compare, snapshots)."))
        register(LibreDrawToolDefinition("open_export_dialog", "Navigation", "Open Universal Export dialog (PDF, PNG, JPG, print)."))
        // Safe Online Research (HTTPS allowlist; never executes code)
        register(LibreDrawToolDefinition("search_github", "Research", "Search GitHub repositories for libraries, tools, or ONNX models.",
            arguments = listOf(ToolArgumentSpec("query", "string", true, "Search query")), requiresDocument = false))
        register(LibreDrawToolDefinition("inspect_github_repo", "Research", "Fetch and summarize a GitHub repository README (read-only; never executes code).",
            arguments = listOf(
                ToolArgumentSpec("owner", "string", true, "GitHub owner/org"),
                ToolArgumentSpec("repo", "string", true, "Repository name")
            ), requiresDocument = false))
        register(LibreDrawToolDefinition("search_huggingface", "Research", "Search Hugging Face for models and check ONNX availability and license.",
            arguments = listOf(ToolArgumentSpec("query", "string", true, "Model search query")), requiresDocument = false))
        register(LibreDrawToolDefinition("search_web", "Research", "Run a safe read-only web lookup via DuckDuckGo Instant Answers.",
            arguments = listOf(ToolArgumentSpec("query", "string", true, "Lookup query")), requiresDocument = false))
        register(LibreDrawToolDefinition("search_pinterest", "Research", "Generate curated Pinterest search link for design inspiration (honest non-scraping).",
            arguments = listOf(ToolArgumentSpec("query", "string", true, "Visual design query")), requiresDocument = false))
        // Multi-Mode Chat, Multi-Provider Health, BGNinja, Safe ZIP, Coding Agent & Universal Document Builder
        register(LibreDrawToolDefinition("switch_chat_mode", "System", "Switch active chat mode while preserving conversation history.",
            arguments = listOf(ToolArgumentSpec("mode", "string", true, "Target chat mode",
                listOf("GENERAL_CHAT", "CODING_AGENT", "DOCUMENT_BUILDER", "RESEARCH_AGENT", "IMAGE_DESIGN_AGENT", "FILE_ZIP_AGENT"))),
            requiresDocument = false))
        register(LibreDrawToolDefinition("check_provider_health", "System", "Inspect live AI provider status, cooldowns, fallback priority, and active provider.", requiresDocument = false))
        register(LibreDrawToolDefinition("remove_background_bgninja", "Image", "Remove image background via BGNinja no-key API (requires user consent; sends image externally; shows attribution).",
            arguments = listOf(ToolArgumentSpec("elementId", "string", false, "Optional target image element ID")),
            requiresDocument = true, requiresConfirmation = true, isMutating = true))
        register(LibreDrawToolDefinition("inspect_uploaded_file", "Files", "Safely inspect a file (code, markup, CSV, OOXML, ZIP, PDF, image) and report metadata & preview.",
            arguments = listOf(ToolArgumentSpec("filePath", "string", true, "Absolute file path inside app workspace")), requiresDocument = false))
        register(LibreDrawToolDefinition("inspect_zip_archive", "Files", "Safely list ZIP entries, total size, compression, and flag risky/executable scripts.",
            arguments = listOf(ToolArgumentSpec("filePath", "string", true, "Path to ZIP archive")), requiresDocument = false))
        register(LibreDrawToolDefinition("extract_zip_archive", "Files", "Safely extract ZIP archive into an isolated workspace directory (ZIP Slip protected).",
            arguments = listOf(ToolArgumentSpec("filePath", "string", true, "Path to ZIP archive")), requiresDocument = false))
        register(LibreDrawToolDefinition("create_zip_archive", "Files", "Repackage a workspace folder into a new verified ZIP archive (never overwrites originals).",
            arguments = listOf(
                ToolArgumentSpec("sourceDirPath", "string", true, "Workspace directory path"),
                ToolArgumentSpec("outputName", "string", true, "New output ZIP filename")
            ), requiresDocument = false))
        register(LibreDrawToolDefinition("analyze_coding_project", "Coding", "Analyze an Android/Kotlin/JS/Python ZIP or workspace directory (architecture, deps, symbols, static warnings).",
            arguments = listOf(ToolArgumentSpec("zipOrDirPath", "string", true, "Path to ZIP or extracted workspace directory")), requiresDocument = false))
        register(LibreDrawToolDefinition("create_document_file", "Documents", "Create a real editable document (PDF, DOCX, XLSX with SUM formulas, PPTX, CSV, TXT, MD, HTML, XML, JSON, SVG).",
            arguments = listOf(
                ToolArgumentSpec("title", "string", true, "Document title"),
                ToolArgumentSpec("format", "string", true, "Output format",
                    listOf("PDF", "DOCX", "XLSX", "PPTX", "CSV", "TXT", "MD", "HTML", "XML", "JSON", "SVG")),
                ToolArgumentSpec("subtitle", "string", false, "Optional subtitle"),
                ToolArgumentSpec("content", "string", false, "Sections or body text (use '## Heading' lines to split sections)"),
                ToolArgumentSpec("tableCsv", "string", false, "Optional CSV rows (first line = headers) for tables/XLSX")
            ), requiresDocument = false))
    }

    private fun asFloat(v: Any?): Float? = when (v) {
        is Number -> v.toFloat()
        is String -> v.trim().toFloatOrNull()
        else -> null
    }

    private fun asInt(v: Any?): Int? = when (v) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull()
        else -> null
    }

    private fun asBoolean(v: Any?): Boolean? = when (v) {
        is Boolean -> v
        is String -> when (v.trim().lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> null
        }
        else -> null
    }
}
