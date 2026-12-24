package com.example.ai.agent

import com.example.ai.tools.OperationRecord
import com.example.ai.tools.ToolExecutionResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class ResponseDetailPreference(val label: String) {
    CONCISE("Concise"),
    BALANCED("Balanced"),
    DETAILED("Detailed")
}

/**
 * Lightweight document context snapshot stored in memory without embedding large binary bitmaps.
 */
data class DocumentMemorySnapshot(
    val documentKey: String,
    val title: String,
    val uriString: String? = null,
    val sourceType: String = "PDF",
    val pageCount: Int = 1,
    val widthPt: Float = 612f,
    val heightPt: Float = 792f,
    val lastPageIndex: Int = 0,
    val editingStateLabel: String = "Original unmodified",
    val extractedTextSummary: String = "",
    val detectedObjectsSummary: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Persistent user preferences remembered across sessions.
 */
data class AiUserPreferences(
    val preferredLanguage: String = "Auto (match user)",
    val responseDetail: ResponseDetailPreference = ResponseDetailPreference.BALANCED,
    val preferredExportFormat: String = "PDF",
    val designNotes: String = ""
)

/**
 * A persisted chat session strictly scoped so one document's memory never leaks into another.
 */
data class ConversationSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Chat",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val linkedDocumentKey: String? = null,
    val linkedDocumentTitle: String? = null,
    val taskContinuityNote: String = "",
    val activeMode: String = AiChatMode.GENERAL_CHAT.name,
    val lastProviderUsed: String? = null,
    val messages: List<AiChatMessage> = emptyList()
)

/**
 * Local JSON-backed persistent memory for LibreDraw's conversational AI agent.
 * Keeps conversation history, document memory, operation history, and user preferences
 * strictly separated on disk under `filesDir/ai_memory/`.
 */
class AiConversationMemory(
    private val memoryDir: File
) {
    private val sessionsFile = File(memoryDir, "sessions.json")
    private val documentsFile = File(memoryDir, "documents.json")
    private val operationsFile = File(memoryDir, "operations.json")
    private val preferencesFile = File(memoryDir, "preferences.json")

    private val lock = Any()

    init {
        if (!memoryDir.exists()) memoryDir.mkdirs()
    }

    // --- Sessions (Conversation History) ---

    fun listSessions(): List<ConversationSession> = synchronized(lock) {
        loadSessionsUnlocked().sortedByDescending { it.updatedAtMs }
    }

    fun getSession(sessionId: String): ConversationSession? = synchronized(lock) {
        loadSessionsUnlocked().firstOrNull { it.id == sessionId }
    }

    fun upsertSession(session: ConversationSession) = synchronized(lock) {
        val current = loadSessionsUnlocked().toMutableList()
        val idx = current.indexOfFirst { it.id == session.id }
        val trimmedMessages = session.messages.takeLast(MAX_MESSAGES_PER_SESSION)
        val updated = session.copy(
            messages = trimmedMessages,
            updatedAtMs = System.currentTimeMillis()
        )
        if (idx >= 0) current[idx] = updated else current.add(0, updated)
        val bounded = current.sortedByDescending { it.updatedAtMs }.take(MAX_SESSIONS)
        saveSessionsUnlocked(bounded)
    }

    fun deleteSession(sessionId: String) = synchronized(lock) {
        val filtered = loadSessionsUnlocked().filterNot { it.id == sessionId }
        saveSessionsUnlocked(filtered)
        val opsMap = loadOperationsMapUnlocked()
        if (opsMap.remove(sessionId) != null) {
            saveOperationsMapUnlocked(opsMap)
        }
    }

    fun clearAll() = synchronized(lock) {
        sessionsFile.delete()
        documentsFile.delete()
        operationsFile.delete()
    }

    // --- Document Memory (metadata & structured summaries only, never bitmaps) ---

    fun saveDocumentMemory(snapshot: DocumentMemorySnapshot) = synchronized(lock) {
        val list = loadDocumentsUnlocked().toMutableList()
        list.removeAll { it.documentKey == snapshot.documentKey }
        list.add(0, snapshot.copy(updatedAtMs = System.currentTimeMillis()))
        saveDocumentsUnlocked(list.take(MAX_DOCUMENT_SNAPSHOTS))
    }

    fun getDocumentMemory(documentKey: String): DocumentMemorySnapshot? = synchronized(lock) {
        loadDocumentsUnlocked().firstOrNull { it.documentKey == documentKey }
    }

    fun listDocumentMemories(): List<DocumentMemorySnapshot> = synchronized(lock) {
        loadDocumentsUnlocked()
    }

    // --- Operation Memory (scoped by sessionId so documents never cross-contaminate) ---

    fun getOperationsForSession(sessionId: String): List<OperationRecord> = synchronized(lock) {
        loadOperationsMapUnlocked()[sessionId].orEmpty()
    }

    fun saveOperationsForSession(sessionId: String, ops: List<OperationRecord>) = synchronized(lock) {
        val map = loadOperationsMapUnlocked()
        map[sessionId] = ops.takeLast(MAX_OPERATIONS_PER_SESSION)
        saveOperationsMapUnlocked(map)
    }

    // --- User Preferences ---

    fun getPreferences(): AiUserPreferences = synchronized(lock) {
        if (!preferencesFile.exists()) return@synchronized AiUserPreferences()
        runCatching {
            val obj = JSONObject(preferencesFile.readText())
            val detailName = obj.optString("responseDetail", ResponseDetailPreference.BALANCED.name)
            AiUserPreferences(
                preferredLanguage = obj.optString("preferredLanguage", "Auto (match user)"),
                responseDetail = ResponseDetailPreference.entries.firstOrNull { it.name == detailName }
                    ?: ResponseDetailPreference.BALANCED,
                preferredExportFormat = obj.optString("preferredExportFormat", "PDF"),
                designNotes = obj.optString("designNotes", "")
            )
        }.getOrDefault(AiUserPreferences())
    }

    fun savePreferences(prefs: AiUserPreferences) = synchronized(lock) {
        val obj = JSONObject().apply {
            put("preferredLanguage", prefs.preferredLanguage)
            put("responseDetail", prefs.responseDetail.name)
            put("preferredExportFormat", prefs.preferredExportFormat)
            put("designNotes", prefs.designNotes.take(400))
        }
        writeAtomic(preferencesFile, obj.toString(2))
    }

    /**
     * Builds a grounded memory context snippet strictly for the given session and document key.
     * Clearly labels remembered facts versus active canvas state so Gemini never conflates them.
     */
    fun buildPromptMemorySummary(sessionId: String, activeDocumentKey: String?): String {
        val prefs = getPreferences()
        val session = getSession(sessionId)
        val docMem = activeDocumentKey?.let { getDocumentMemory(it) }
        return buildString {
            appendLine("USER PREFERENCES (saved): language=${prefs.preferredLanguage}, detail=${prefs.responseDetail.label}, defaultExport=${prefs.preferredExportFormat}")
            if (prefs.designNotes.isNotBlank()) {
                appendLine("Saved design notes: ${prefs.designNotes}")
            }
            if (session != null && session.taskContinuityNote.isNotBlank()) {
                appendLine("Task continuity note (from earlier in this conversation): ${session.taskContinuityNote}")
            }
            if (docMem != null) {
                appendLine("Remembered document metadata for '${docMem.title}': pages=${docMem.pageCount}, size=${docMem.widthPt.toInt()}x${docMem.heightPt.toInt()}pt, lastPage=${docMem.lastPageIndex + 1}, state=${docMem.editingStateLabel}")
                if (docMem.extractedTextSummary.isNotBlank()) {
                    appendLine("Remembered extracted text snippet: ${docMem.extractedTextSummary.take(600)}")
                }
                if (docMem.detectedObjectsSummary.isNotBlank()) {
                    appendLine("Remembered detected objects: ${docMem.detectedObjectsSummary.take(300)}")
                }
            } else {
                appendLine("Remembered document metadata: none for active document.")
            }
        }.trim()
    }

    // --- Serialization Helpers ---

    private fun loadSessionsUnlocked(): List<ConversationSession> {
        if (!sessionsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(sessionsFile.readText())
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val msgsArr = obj.optJSONArray("messages") ?: JSONArray()
                val msgs = (0 until msgsArr.length()).mapNotNull { j ->
                    val m = msgsArr.optJSONObject(j) ?: return@mapNotNull null
                    val roleName = m.optString("role", ChatRole.USER.name)
                    val role = ChatRole.entries.firstOrNull { it.name == roleName } ?: ChatRole.USER
                    val skillsArr = m.optJSONArray("loadedSkillIds") ?: JSONArray()
                    val stepsArr = m.optJSONArray("executedSteps") ?: JSONArray()
                    val genFilesArr = m.optJSONArray("generatedFiles") ?: JSONArray()
                    AiChatMessage(
                        id = m.optString("id", UUID.randomUUID().toString()),
                        role = role,
                        text = m.optString("text"),
                        timestampMs = m.optLong("timestampMs", System.currentTimeMillis()),
                        loadedSkillIds = (0 until skillsArr.length()).map { skillsArr.optString(it) }.filter { it.isNotBlank() },
                        executedSteps = (0 until stepsArr.length()).mapNotNull { k ->
                            val st = stepsArr.optJSONObject(k) ?: return@mapNotNull null
                            ToolExecutionResult(
                                toolId = st.optString("toolId"),
                                success = st.optBoolean("success"),
                                summary = st.optString("summary"),
                                backendUsed = st.optString("backendUsed"),
                                errorCode = st.optString("errorCode").takeIf { it.isNotBlank() }
                            )
                        },
                        hasAttachment = m.optBoolean("hasAttachment", false),
                        attachmentLabel = m.optString("attachmentLabel").takeIf { it.isNotBlank() },
                        isError = m.optBoolean("isError", false),
                        awaitingConfirmation = m.optBoolean("awaitingConfirmation", false),
                        providerUsed = m.optString("providerUsed").takeIf { it.isNotBlank() },
                        usedFallback = m.optBoolean("usedFallback", false),
                        generatedFiles = (0 until genFilesArr.length()).map { genFilesArr.optString(it) }.filter { it.isNotBlank() }
                    )
                }
                ConversationSession(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    title = obj.optString("title", "Chat"),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                    updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
                    linkedDocumentKey = obj.optString("linkedDocumentKey").takeIf { it.isNotBlank() },
                    linkedDocumentTitle = obj.optString("linkedDocumentTitle").takeIf { it.isNotBlank() },
                    taskContinuityNote = obj.optString("taskContinuityNote", ""),
                    activeMode = obj.optString("activeMode", AiChatMode.GENERAL_CHAT.name),
                    lastProviderUsed = obj.optString("lastProviderUsed").takeIf { it.isNotBlank() },
                    messages = msgs
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveSessionsUnlocked(sessions: List<ConversationSession>) {
        val arr = JSONArray()
        for (s in sessions) {
            val obj = JSONObject().apply {
                put("id", s.id)
                put("title", s.title.take(100))
                put("createdAtMs", s.createdAtMs)
                put("updatedAtMs", s.updatedAtMs)
                put("linkedDocumentKey", s.linkedDocumentKey.orEmpty())
                put("linkedDocumentTitle", s.linkedDocumentTitle.orEmpty())
                put("taskContinuityNote", s.taskContinuityNote.take(400))
                put("activeMode", s.activeMode)
                put("lastProviderUsed", s.lastProviderUsed.orEmpty())
                val msgsArr = JSONArray()
                for (m in s.messages) {
                    msgsArr.put(JSONObject().apply {
                        put("id", m.id)
                        put("role", m.role.name)
                        put("text", m.text.take(MAX_MESSAGE_CHARS))
                        put("timestampMs", m.timestampMs)
                        put("loadedSkillIds", JSONArray(m.loadedSkillIds))
                        val stepsArr = JSONArray()
                        m.executedSteps.forEach { st ->
                            stepsArr.put(JSONObject().apply {
                                put("toolId", st.toolId)
                                put("success", st.success)
                                put("summary", st.summary.take(300))
                                put("backendUsed", st.backendUsed)
                                put("errorCode", st.errorCode.orEmpty())
                            })
                        }
                        put("executedSteps", stepsArr)
                        put("hasAttachment", m.hasAttachment)
                        put("attachmentLabel", m.attachmentLabel.orEmpty())
                        put("isError", m.isError)
                        put("awaitingConfirmation", m.awaitingConfirmation)
                        put("providerUsed", m.providerUsed.orEmpty())
                        put("usedFallback", m.usedFallback)
                        put("generatedFiles", JSONArray(m.generatedFiles))
                    })
                }
                put("messages", msgsArr)
            }
            arr.put(obj)
        }
        writeAtomic(sessionsFile, arr.toString())
    }

    private fun loadDocumentsUnlocked(): List<DocumentMemorySnapshot> {
        if (!documentsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(documentsFile.readText())
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                DocumentMemorySnapshot(
                    documentKey = obj.optString("documentKey"),
                    title = obj.optString("title"),
                    uriString = obj.optString("uriString").takeIf { it.isNotBlank() },
                    sourceType = obj.optString("sourceType", "PDF"),
                    pageCount = obj.optInt("pageCount", 1),
                    widthPt = obj.optDouble("widthPt", 612.0).toFloat(),
                    heightPt = obj.optDouble("heightPt", 792.0).toFloat(),
                    lastPageIndex = obj.optInt("lastPageIndex", 0),
                    editingStateLabel = obj.optString("editingStateLabel", "Original unmodified"),
                    extractedTextSummary = obj.optString("extractedTextSummary", ""),
                    detectedObjectsSummary = obj.optString("detectedObjectsSummary", ""),
                    updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveDocumentsUnlocked(list: List<DocumentMemorySnapshot>) {
        val arr = JSONArray()
        for (d in list) {
            arr.put(JSONObject().apply {
                put("documentKey", d.documentKey)
                put("title", d.title.take(120))
                put("uriString", d.uriString.orEmpty())
                put("sourceType", d.sourceType)
                put("pageCount", d.pageCount)
                put("widthPt", d.widthPt.toDouble())
                put("heightPt", d.heightPt.toDouble())
                put("lastPageIndex", d.lastPageIndex)
                put("editingStateLabel", d.editingStateLabel)
                put("extractedTextSummary", d.extractedTextSummary.take(1500))
                put("detectedObjectsSummary", d.detectedObjectsSummary.take(600))
                put("updatedAtMs", d.updatedAtMs)
            })
        }
        writeAtomic(documentsFile, arr.toString())
    }

    private fun loadOperationsMapUnlocked(): MutableMap<String, List<OperationRecord>> {
        if (!operationsFile.exists()) return mutableMapOf()
        return runCatching {
            val root = JSONObject(operationsFile.readText())
            val out = mutableMapOf<String, List<OperationRecord>>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val sid = keys.next()
                val arr = root.optJSONArray(sid) ?: continue
                val ops = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val idsArr = o.optJSONArray("affectedElementIds") ?: JSONArray()
                    OperationRecord(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        timestampMs = o.optLong("timestampMs", System.currentTimeMillis()),
                        toolId = o.optString("toolId"),
                        pageIndex = o.optInt("pageIndex", 0),
                        affectedElementIds = (0 until idsArr.length()).map { idsArr.optString(it) }.filter { it.isNotBlank() },
                        targetCoordsPt = o.optString("targetCoordsPt").takeIf { it.isNotBlank() },
                        summary = o.optString("summary"),
                        success = o.optBoolean("success"),
                        backendUsed = o.optString("backendUsed")
                    )
                }
                out[sid] = ops
            }
            out
        }.getOrDefault(mutableMapOf())
    }

    private fun saveOperationsMapUnlocked(map: Map<String, List<OperationRecord>>) {
        val root = JSONObject()
        for ((sid, ops) in map) {
            val arr = JSONArray()
            ops.forEach { op ->
                arr.put(JSONObject().apply {
                    put("id", op.id)
                    put("timestampMs", op.timestampMs)
                    put("toolId", op.toolId)
                    put("pageIndex", op.pageIndex)
                    put("affectedElementIds", JSONArray(op.affectedElementIds))
                    put("targetCoordsPt", op.targetCoordsPt.orEmpty())
                    put("summary", op.summary.take(300))
                    put("success", op.success)
                    put("backendUsed", op.backendUsed)
                })
            }
            root.put(sid, arr)
        }
        writeAtomic(operationsFile, root.toString())
    }

    private fun writeAtomic(target: File, content: String) {
        runCatching {
            if (!memoryDir.exists()) memoryDir.mkdirs()
            val tmp = File(memoryDir, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_SESSIONS = 30
        private const val MAX_MESSAGES_PER_SESSION = 80
        private const val MAX_OPERATIONS_PER_SESSION = 50
        private const val MAX_DOCUMENT_SNAPSHOTS = 40
        private const val MAX_MESSAGE_CHARS = 8000
    }
}
