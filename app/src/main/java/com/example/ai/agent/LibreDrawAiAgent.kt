package com.example.ai.agent

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.example.ai.providers.AiProviderId
import com.example.ai.providers.AiProviderRequest
import com.example.ai.providers.AiProviderRouter
import com.example.ai.providers.GeminiFirebaseProviderClient
import com.example.ai.skills.AiSkillRegistry
import com.example.ai.skills.LoadedSkill
import com.example.ai.tools.LibreDrawToolRegistry
import com.example.ai.tools.OperationRecord
import com.example.ai.tools.ToolExecutionRequest
import com.example.ai.tools.ToolExecutionResult
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

enum class ChatRole {
    USER,
    ASSISTANT,
    SYSTEM
}

data class AiChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val loadedSkillIds: List<String> = emptyList(),
    val executedSteps: List<ToolExecutionResult> = emptyList(),
    val hasAttachment: Boolean = false,
    val attachmentLabel: String? = null,
    val isError: Boolean = false,
    val awaitingConfirmation: Boolean = false,
    val providerUsed: String? = null,
    val usedFallback: Boolean = false,
    val generatedFiles: List<String> = emptyList()
)

/**
 * Represents a structured multi-step plan returned by the active AI provider (Gemini primary, Groq fallback).
 */
data class AgentPlan(
    val assistantMessage: String,
    val needsClarification: Boolean = false,
    val clarificationQuestion: String = "",
    val requiresUserConfirmation: Boolean = false,
    val steps: List<ToolExecutionRequest> = emptyList(),
    val referencedSkillIds: List<String> = emptyList(),
    val providerUsed: String? = null,
    val modelUsed: String? = null,
    val usedFallback: Boolean = false
)

data class PendingAgentConfirmation(
    val id: String = UUID.randomUUID().toString(),
    val summary: String,
    val steps: List<ToolExecutionRequest>,
    val loadedSkillIds: List<String>,
    val originalUserPrompt: String
)

/**
 * Execution outcome returned after running a validated [AgentPlan] through [LibreDrawToolRegistry].
 */
data class AgentExecutionSummary(
    val stepResults: List<ToolExecutionResult>,
    val operationRecords: List<OperationRecord>,
    val stoppedOnError: Boolean,
    val requiresPreviewApproval: Boolean
)

/**
 * Gemini-powered Conversational AI Agent integrated with LibreDraw's existing Firebase AI Logic
 * configuration, [AiSkillRegistry] (dynamic selective SKILL.md loading), and [LibreDrawToolRegistry].
 *
 * - Never executes arbitrary code.
 * - Rejects unregistered tools and invalid arguments before invoking any editing handler.
 * - Stops dependent steps if a step fails and surfaces authentic errors.
 */
class LibreDrawAiAgent(
    private val skillRegistry: AiSkillRegistry,
    private val toolRegistry: LibreDrawToolRegistry,
    private val providerRouter: AiProviderRouter? = null
) {
    /**
     * Exposes the shared structured response schema so [GeminiFirebaseProviderClient] stays
     * aligned with the agent's exact JSON plan contract.
     */
    val planResponseSchemaInternal: Schema
        get() = planResponseSchema
    private val planResponseSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "assistantMessage" to Schema.string(description = "Helpful natural reply (concise for simple queries, structured Markdown for explanations, code, comparisons, or research). Match the user's language (English, Kiswahili, or mixed)."),
                "needsClarification" to Schema.boolean(description = "True if the request is ambiguous and you must ask the user before editing."),
                "clarificationQuestion" to Schema.string(description = "Question to ask the user when needsClarification is true", nullable = true),
                "requiresConfirmation" to Schema.boolean(description = "True before destructive or Level 3/4 admin actions (delete_page, delete_element, restore_original_background, validate_model_slot)."),
                "selectedSkills" to Schema.array(
                    items = Schema.string(),
                    description = "IDs of skills used to plan this response."
                ),
                "steps" to Schema.array(
                    description = "Ordered tool calls to execute via LibreDrawToolRegistry. Empty if only answering or asking for clarification.",
                    items = Schema.obj(
                        properties = mapOf(
                            "toolId" to Schema.string(description = "Exact registered tool ID from the tool catalog."),
                            "rationale" to Schema.string(description = "Brief reason for calling this tool."),
                            "args" to Schema.array(
                                description = "Key-value arguments matching the tool schema.",
                                items = Schema.obj(
                                    properties = mapOf(
                                        "key" to Schema.string(description = "Argument name"),
                                        "value" to Schema.string(description = "Argument value as string")
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            optionalProperties = listOf("clarificationQuestion")
        )
    }

    private fun buildPlanConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = planResponseSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildPlanConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildPlanConfig(ThinkingLevel.MINIMAL)
        )
    }

    /**
     * Dynamically discovers & loads relevant skills, builds a compact grounded prompt,
     * and asks Gemini for a structured [AgentPlan].
     */
    suspend fun planTurn(
        userMessage: String,
        documentContextSummary: String,
        recentHistory: List<AiChatMessage>,
        recentOperations: List<OperationRecord>,
        attachedImage: Bitmap? = null,
        memorySummary: String = "",
        capabilityInventory: String = "",
        researchContext: String = "",
        activeMode: AiChatMode = AiChatMode.GENERAL_CHAT,
        overrideProvider: AiProviderId? = null,
        onSkillsLoaded: (List<LoadedSkill>) -> Unit = {}
    ): Result<Pair<AgentPlan, List<LoadedSkill>>> {
        val selectedSkillEntries = skillRegistry.selectSkillsForIntent(
            userMessage = userMessage,
            maxSkills = 5,
            skipDefaultFallback = activeMode.skipDefaultDocumentSkillFallback
        )
        val loadedSkills = mutableListOf<LoadedSkill>()
        for (entry in selectedSkillEntries) {
            val loaded = skillRegistry.loadSkillInstructions(entry.manifest.id).getOrNull()
            if (loaded != null) loadedSkills.add(loaded)
        }
        onSkillsLoaded(loadedSkills)

        val router = providerRouter
        if (router == null && Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return Result.failure(IllegalStateException("Gemini AI planning requires an Android device with network access."))
        }

        val promptText = buildAgentPrompt(
            userMessage = userMessage,
            documentContextSummary = documentContextSummary,
            loadedSkills = loadedSkills,
            recentHistory = recentHistory,
            recentOperations = recentOperations,
            memorySummary = memorySummary,
            capabilityInventory = capabilityInventory,
            researchContext = researchContext,
            activeMode = activeMode
        )

        val scaledAttachment = attachedImage?.let { scaleForVision(it, 1024) }
        return try {
            val (firstJson, usedProviderLabel, usedModel, usedFallback) = dispatchPlanRequest(
                promptText = promptText,
                scaledAttachment = scaledAttachment,
                router = router,
                overrideProvider = overrideProvider
            )
            if (firstJson.isBlank()) {
                return Result.failure(IllegalStateException("AI provider returned an empty response."))
            }
            val parsedFirst = parseAgentPlan(firstJson)
                ?: return Result.failure(IllegalStateException("Failed to parse structured action plan from $usedProviderLabel."))
            val firstPlan = parsedFirst.copy(
                providerUsed = usedProviderLabel,
                modelUsed = usedModel,
                usedFallback = usedFallback
            )

            // 2-pass dynamic skill loading: only when provider explicitly referenced another valid skill
            val extraIds = findNewlyRequestedSkillIds(
                requestedIds = firstPlan.referencedSkillIds,
                alreadyLoadedIds = loadedSkills.map { it.manifest.id }.toSet()
            )
            if (extraIds.isNotEmpty() && !firstPlan.needsClarification) {
                var addedAny = false
                for (id in extraIds) {
                    val extra = skillRegistry.loadSkillInstructions(id).getOrNull()
                    if (extra != null) {
                        loadedSkills.add(extra)
                        addedAny = true
                    }
                }
                if (addedAny) {
                    onSkillsLoaded(loadedSkills)
                    val secondPrompt = buildAgentPrompt(
                        userMessage = userMessage,
                        documentContextSummary = documentContextSummary,
                        loadedSkills = loadedSkills,
                        recentHistory = recentHistory,
                        recentOperations = recentOperations,
                        memorySummary = memorySummary,
                        capabilityInventory = capabilityInventory,
                        researchContext = researchContext,
                        activeMode = activeMode
                    )
                    val (secondJson, p2, m2, fb2) = dispatchPlanRequest(
                        promptText = secondPrompt,
                        scaledAttachment = scaledAttachment,
                        router = router,
                        overrideProvider = overrideProvider
                    )
                    val secondPlan = parseAgentPlan(secondJson)
                    if (secondPlan != null) {
                        return Result.success(
                            secondPlan.copy(
                                providerUsed = p2,
                                modelUsed = m2,
                                usedFallback = fb2
                            ) to loadedSkills
                        )
                    }
                }
            }
            Result.success(firstPlan to loadedSkills)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: TimeoutCancellationException) {
            Log.e(TAG, "AI agent planning timed out", t)
            Result.failure(IllegalStateException("AI request timed out. Please try again."))
        } catch (e: Exception) {
            Log.e(TAG, "AI agent planning failed", e)
            Result.failure(e)
        } finally {
            if (scaledAttachment != null && scaledAttachment !== attachedImage) {
                scaledAttachment.recycle()
            }
        }
    }

    private data class RawPlanDispatchResult(
        val json: String,
        val providerLabel: String,
        val modelUsed: String,
        val usedFallback: Boolean
    )

    private suspend fun dispatchPlanRequest(
        promptText: String,
        scaledAttachment: Bitmap?,
        router: AiProviderRouter?,
        overrideProvider: AiProviderId?
    ): RawPlanDispatchResult {
        if (router != null) {
            val sysHint = "Respond ONLY with valid JSON matching this schema: " +
                "{\"assistantMessage\":\"string\",\"needsClarification\":false," +
                "\"clarificationQuestion\":\"\",\"requiresConfirmation\":false," +
                "\"selectedSkills\":[\"skill-id\"]," +
                "\"steps\":[{\"toolId\":\"exact_tool_id\",\"rationale\":\"why\",\"args\":[{\"key\":\"k\",\"value\":\"v\"}]}]}."
            val routed = router.routeRequest(
                request = AiProviderRequest(
                    prompt = promptText,
                    systemInstruction = sysHint,
                    jsonMode = true,
                    attachedImage = scaledAttachment,
                    maxTokens = 8192,
                    temperature = 0.35f
                ),
                overrideProvider = overrideProvider
            ).getOrThrow()
            return RawPlanDispatchResult(
                json = routed.text,
                providerLabel = routed.providerId.displayName,
                modelUsed = routed.modelUsed,
                usedFallback = routed.usedFallback
            )
        }

        val inputContent = content {
            if (scaledAttachment != null) image(scaledAttachment)
            text(promptText)
        }
        val text = invokeModel(inputContent)
        return RawPlanDispatchResult(
            json = text,
            providerLabel = AiProviderId.GEMINI.displayName,
            modelUsed = GeminiFirebaseProviderClient.PRIMARY_MODEL,
            usedFallback = false
        )
    }

    private suspend fun invokeModel(inputContent: com.google.firebase.ai.type.Content): String = runWithFallback { model ->
        val buffer = StringBuilder()
        model.generateContentStream(inputContent).collect { chunk ->
            chunk.text?.let { buffer.append(it) }
        }
        buffer.toString()
    }

    internal fun findNewlyRequestedSkillIds(
        requestedIds: List<String>,
        alreadyLoadedIds: Set<String>,
        maxExtra: Int = 3
    ): List<String> = requestedIds
        .map { it.trim() }
        .filter { it.isNotEmpty() && it !in alreadyLoadedIds }
        .distinct()
        .filter { id ->
            val skill = skillRegistry.getSkill(id)
            skill != null && skill.manifest.enabled && skill.validationStatus == com.example.ai.skills.SkillValidationStatus.VALID
        }
        .take(maxExtra)

    /**
     * Assembles the dynamic prompt containing ONLY the loaded relevant skill instructions
     * (never dumping the entire skill library into every request).
     */
    internal fun buildAgentPrompt(
        userMessage: String,
        documentContextSummary: String,
        loadedSkills: List<LoadedSkill>,
        recentHistory: List<AiChatMessage>,
        recentOperations: List<OperationRecord>,
        memorySummary: String = "",
        capabilityInventory: String = "",
        researchContext: String = "",
        activeMode: AiChatMode = AiChatMode.GENERAL_CHAT
    ): String = buildString {
        appendLine("You are LibreDraw AI — a complete, general-purpose, multimodal, self-aware assistant AND the universal control centre for LibreDraw.")
        appendLine("ACTIVE CHAT MODE: ${activeMode.displayName}")
        appendLine(activeMode.systemFocus)
        appendLine("CORE BEHAVIOR:")
        appendLine("1. GENERAL CONVERSATION: Answer everyday questions, coding, software architecture, design, photography, math, troubleshooting, writing, and Kiswahili/English/mixed-language questions naturally and helpfully — even with NO document open. NEVER force PDF editing when the user is just chatting or asking a question.")
        appendLine("2. MULTIMODAL VISION & PEOPLE: When an image is attached, describe visible scene, objects, layout, documents, text, colors, and people (count, approximate position, clothing, visible pose, foreground vs background). Never claim identity, race, ethnicity, nationality, religion, health, emotions as fact, or personality. Be honest that vision boxes are approximate — precise pixel cutout masks require MobileSAM/OpenCV segmentation.")
        appendLine("3. TOOL GROUNDING: Use ONLY exact toolIds listed under AVAILABLE TOOLS. Never invent tools, fake execution, or claim an edit completed unless included in steps.")
        appendLine("4. ELEMENT IDS & CONFIRMATION: Use exact element IDs from LIVE DOCUMENT CONTEXT or RECENT OPERATIONS. Set requiresConfirmation=true for destructive actions (delete_page, delete_element, restore_original_background, validate_model_slot) and external image uploads (remove_background_bgninja if consent not yet granted).")
        appendLine("5. MEMORY DISTINCTION: Clearly separate saved facts under MEMORY CONTEXT (preferences, earlier document snapshots) from live state under LIVE DOCUMENT CONTEXT.")
        appendLine("6. HONEST CAPABILITIES & 10-POINT FAILURES: When a format, provider, model, or tool is missing or fails, explain truthfully using the live inventory: (1) requested, (2) understood, (3) attempted, (4) succeeded, (5) failed, (6) why, (7) missing dependency, (8) what is needed, (9) alternative, (10) next step.")
        appendLine("7. FORMATTING & LANGUAGE: Match the user's language (English, Kiswahili, or mixed). Use concise answers for simple requests and clear Markdown (headings, bullets, bold, code blocks, tables) for detailed answers, research, or comparisons. Always cite real URLs from ONLINE RESEARCH RESULTS and never fabricate links.")
        appendLine("8. AMBIGUITY: If a document edit request is ambiguous or lacks needed info, set needsClarification=true and leave steps empty.")
        appendLine()
        appendLine("LIVE DOCUMENT CONTEXT:")
        appendLine(documentContextSummary)
        appendLine()
        if (memorySummary.isNotBlank()) {
            appendLine("MEMORY CONTEXT (remembered across turns/sessions — NOT live canvas):")
            appendLine(memorySummary)
            appendLine()
        }
        if (capabilityInventory.isNotBlank()) {
            appendLine("LIVE APP CAPABILITY INVENTORY:")
            appendLine(capabilityInventory)
            appendLine()
        }
        if (researchContext.isNotBlank()) {
            appendLine("ONLINE RESEARCH RESULTS (verified HTTPS read-only lookups — never claim unverified items):")
            appendLine(researchContext)
            appendLine()
        }
        appendLine("SKILL INDEX (available in registry):")
        appendLine(skillRegistry.buildCompactSkillIndex().ifBlank { "(none)" })
        appendLine()
        if (loadedSkills.isNotEmpty()) {
            appendLine("LOADED RELEVANT SKILLS:")
            for (skill in loadedSkills) {
                val depReport = skillRegistry.evaluateDependencies(skill.manifest.id, toolRegistry)
                appendLine("=== SKILL: ${skill.manifest.id} v${skill.manifest.version} [Status: ${depReport.readiness.label} — ${depReport.summary}] ===")
                appendLine(skill.instructions.take(6000))
                appendLine()
            }
        }
        appendLine("AVAILABLE TOOLS:")
        appendLine(toolRegistry.buildCompactToolCatalog())
        appendLine()
        if (recentOperations.isNotEmpty()) {
            appendLine("RECENT OPERATIONS (scoped to this conversation):")
            recentOperations.takeLast(10).forEach { op ->
                val ids = if (op.affectedElementIds.isNotEmpty()) " ids=${op.affectedElementIds.joinToString(",")}" else ""
                appendLine("- [${if (op.success) "OK" else "ERR"}] ${op.toolId}$ids p${op.pageIndex + 1}: ${op.summary}")
            }
            appendLine()
        }
        if (recentHistory.isNotEmpty()) {
            appendLine("RECENT CONVERSATION:")
            recentHistory.takeLast(12).forEach { msg ->
                val attachNote = if (msg.hasAttachment) " [attached: ${msg.attachmentLabel ?: "image"}]" else ""
                appendLine("${msg.role.name}$attachNote: ${msg.text.take(800)}")
            }
            appendLine()
        }
        appendLine("USER REQUEST:")
        appendLine(userMessage)
    }

    /**
     * Parses Gemini's raw structured JSON into an [AgentPlan].
     */
    internal fun parseAgentPlan(rawJson: String): AgentPlan? = runCatching {
        val obj = JSONObject(rawJson)
        val assistantMsg = obj.optString("assistantMessage").ifBlank { "I prepared an action plan." }
        val needsClarification = obj.optBoolean("needsClarification", false)
        val clarificationQ = obj.optString("clarificationQuestion").trim()
        val requiresConfirm = obj.optBoolean("requiresConfirmation", false)
        val skillsArr = obj.optJSONArray("selectedSkills") ?: JSONArray()
        val skillIds = (0 until skillsArr.length()).mapNotNull { skillsArr.optString(it).takeIf(String::isNotBlank) }

        val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
        val steps = mutableListOf<ToolExecutionRequest>()
        for (i in 0 until stepsArr.length()) {
            val s = stepsArr.optJSONObject(i) ?: continue
            val toolId = s.optString("toolId").trim()
            if (toolId.isEmpty()) continue
            val rationale = s.optString("rationale").trim()
            val argsMap = linkedMapOf<String, Any?>()
            val argsArr = s.optJSONArray("args")
            if (argsArr != null) {
                for (j in 0 until argsArr.length()) {
                    val kv = argsArr.optJSONObject(j) ?: continue
                    val k = kv.optString("key").trim()
                    if (k.isNotEmpty()) argsMap[k] = kv.optString("value")
                }
            }
            steps.add(ToolExecutionRequest(toolId = toolId, args = argsMap, rationale = rationale))
        }

        AgentPlan(
            assistantMessage = assistantMsg,
            needsClarification = needsClarification,
            clarificationQuestion = clarificationQ,
            requiresUserConfirmation = requiresConfirm,
            steps = steps,
            referencedSkillIds = skillIds
        )
    }.getOrNull()

    /**
     * Returns true if any step in [plan] requires explicit user approval before executing.
     */
    fun planRequiresConfirmation(plan: AgentPlan): Boolean {
        if (plan.requiresUserConfirmation) return true
        return plan.steps.any { toolRegistry.getTool(it.toolId)?.requiresConfirmation == true }
    }

    /**
     * Executes planned steps sequentially through [LibreDrawToolRegistry].
     * Stops immediately on failure so dependent operations never run blindly.
     */
    suspend fun executeSteps(
        steps: List<ToolExecutionRequest>,
        currentPageIndex: Int,
        onStepProgress: (index: Int, total: Int, toolId: String) -> Unit = { _, _, _ -> }
    ): AgentExecutionSummary {
        val results = mutableListOf<ToolExecutionResult>()
        val records = mutableListOf<OperationRecord>()
        var stoppedOnError = false
        var needsPreview = false

        for ((index, req) in steps.withIndex()) {
            currentCoroutineContext().ensureActive()
            onStepProgress(index + 1, steps.size, req.toolId)

            val res = toolRegistry.execute(req)
            results.add(res)
            records.add(
                OperationRecord(
                    toolId = req.toolId,
                    pageIndex = currentPageIndex,
                    affectedElementIds = res.affectedElementIds,
                    summary = res.summary,
                    success = res.success,
                    backendUsed = res.backendUsed
                )
            )
            if (res.requiresUserPreview) needsPreview = true
            if (!res.success) {
                stoppedOnError = true
                break
            }
        }

        return AgentExecutionSummary(
            stepResults = results,
            operationRecords = records,
            stoppedOnError = stoppedOnError,
            requiresPreviewApproval = needsPreview
        )
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; failing over to gemini-3.5-flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) return false
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private fun scaleForVision(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
    }

    companion object {
        private const val TAG = "LibreDrawAiAgent"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }
}
