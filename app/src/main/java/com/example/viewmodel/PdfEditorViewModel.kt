package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AgentCapability
import com.example.ai.AiModelPackageManager
import com.example.ai.AiPackageInstallReport
import com.example.ai.AiPackageManifest
import com.example.ai.AiProcessingOrchestrator
import com.example.ai.GeminiPosterSceneAnalyzer
import com.example.ai.JsonSceneReconstructor
import com.example.ai.LocalAiProviderConfig
import com.example.ai.LocalAiProviderManager
import com.example.ai.RemotePackageDownloadProgress
import com.example.ai.ObjectSegmentationEngine
import com.example.ai.OnnxModelManager
import com.example.ai.OnnxModelSlot
import com.example.ai.OnnxModelStatus
import com.example.ai.OrchestratorState
import com.example.ai.QualityAssuranceReport
import com.example.ai.ReconstructedObject
import com.example.ai.VisualDiffReport
import com.example.ai.VisualReconstructionValidator
import com.example.ai.VisualUnderstandingEngine
import com.example.model.BackgroundComplexity
import com.example.model.DocumentSourceType
import com.example.model.EditingStatus
import com.example.model.ElementOrigin
import com.example.ai.DocumentStructureEngine
import com.example.model.BlendModeType
import com.example.model.HandleType
import com.example.model.ImageCanvasSizingMode
import com.example.model.ImageExportFormat
import com.example.model.ImageFitMode
import com.example.model.LayerCategory
import com.example.model.MagicToolMode
import com.example.model.ObjectGroup
import com.example.model.PageBackgroundConfig
import com.example.model.PageContentClassification
import com.example.model.PdfDocumentModel
import com.example.model.PdfElement
import com.example.model.PdfExportMode
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTableCell
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.StudioScreen
import com.example.model.TextAlignment
import com.example.model.VectorAnchorPoint
import com.example.pdf.BackgroundInpaintingEngine
import com.example.pdf.DocumentComparisonResult
import com.example.pdf.ExportOptions
import com.example.pdf.ExportValidationReport
import com.example.pdf.FlattenedReconstructionEngine
import com.example.pdf.ImageMetadata
import com.example.pdf.PdfCoordinateTransformer
import com.example.pdf.PdfExporter
import com.example.pdf.PdfParser
import com.example.pdf.PdfSearchHit
import com.example.pdf.PdfToolsEngine
import com.example.pdf.RecentFilesManager
import com.example.pdf.RecentPdfEntry
import com.example.pdf.SamplePdfProvider
import com.example.pdf.SavedProjectEntry
import com.example.pdf.SavedProjectsManager
import com.example.pdf.TextConsolidationEngine
import com.example.pdf.UniversalExporter
import com.example.pdf.UniversalImageImporter
import com.example.ai.PdfBitmapCache
import com.example.pdf.PdfThumbnailProvider
import com.example.pdf.ViewportFitMode
import com.example.pdf.ViewportTransform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

enum class StudioPanelTab {
    NONE,
    LAYERS,
    PROPERTIES,
    BACKGROUND,
    MAGIC,
    CHAT
}

enum class AlignMode {
    LEFT,
    CENTER_X,
    RIGHT,
    TOP,
    CENTER_Y,
    BOTTOM
}

data class PdfEditorUiState(
    val currentScreen: StudioScreen = StudioScreen.HOME,
    val document: PdfDocumentModel? = null,
    val originalDocument: PdfDocumentModel? = null,
    val hasUnsavedChanges: Boolean = false,
    val currentPageIndex: Int = 0,
    val selectedElementIds: Set<String> = emptySet(),
    val editingTextElementId: String? = null,
    val editingTextValue: String = "",
    val longPressedElementId: String? = null,
    val isMultiSelectMode: Boolean = false,
    val isReaderMode: Boolean = true,
    val canvasScale: Float = 1.0f,
    val fitMode: ViewportFitMode = ViewportFitMode.FIT_PAGE,
    val documentLoadId: Int = 0,
    val resetFitZoomTrigger: Int = 0,
    val scrollToPageRequest: Pair<Int, Int>? = null, // (pageIndex, requestCounter)
    val canvasPanOffset: Offset = Offset.Zero,
    val activeHandle: HandleType = HandleType.NONE,
    val isTransforming: Boolean = false,
    val clipboardElements: List<PdfElement> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isScannedPage: Boolean = false,
    val ocrInProgress: Boolean = false,
    val backgroundComplexityWarning: String? = null,
    val statusMessage: String? = null,
    val exportSuccessFile: File? = null,
    val showTextOverflowWarning: Boolean = false,
    val showExportDialog: Boolean = false,
    val activePanelTab: StudioPanelTab = StudioPanelTab.NONE,
    val showPropertiesPanel: Boolean = false,
    val showPageDrawer: Boolean = false,
    val showRecentFilesDialog: Boolean = false,
    val showDocumentInfoDialog: Boolean = false,
    val recentFiles: List<RecentPdfEntry> = emptyList(),
    val savedProjects: List<SavedProjectEntry> = emptyList(),
    val isSaving: Boolean = false,
    val lastSavedTime: Long? = null,
    // Professional AI Reconstruction & Studio Tools State
    val orchestratorState: OrchestratorState = OrchestratorState(),
    val magicToolMode: MagicToolMode = MagicToolMode.NONE,
    val showGrid: Boolean = false,
    val showRulers: Boolean = false,
    val snapToGrid: Boolean = false,
    val lastQaReport: QualityAssuranceReport? = null,
    val lastExportValidation: ExportValidationReport? = null,
    val showExportOptionsDialog: Boolean = false,
    val showSearchDialog: Boolean = false,
    val searchHits: List<PdfSearchHit> = emptyList(),
    val showAiProvidersDialog: Boolean = false,
    val onnxModelStatuses: List<OnnxModelStatus> = emptyList(),
    val onnxDownloadProgress: Map<OnnxModelSlot, Float> = emptyMap(),
    val remoteManifestUrl: String = "",
    val pendingRemoteManifest: AiPackageManifest? = null,
    val packageDownloadProgress: RemotePackageDownloadProgress? = null,
    val packageInstallReport: AiPackageInstallReport? = null,
    val isPackageBusy: Boolean = false,
    val localAiProviders: List<LocalAiProviderConfig> = emptyList(),
    val showPageToolsDialog: Boolean = false,
    val comparisonResult: DocumentComparisonResult? = null,
    val versionSnapshots: List<File> = emptyList(),
    // Universal Image Import & Export State
    val pendingImageImportUris: List<Uri> = emptyList(),
    val pendingImageMetadata: ImageMetadata? = null,
    val showImageImportDialog: Boolean = false,
    val showUniversalExportDialog: Boolean = false,
    val lastExportedFile: File? = null,
    // JSON Poster Decomposition, Layer Isolation & Original File Editing
    val editOriginalBackground: Boolean = false,
    val isolateLayersOnExtract: Boolean = true,
    val showSceneJsonDialog: Boolean = false,
    val showOverwriteConfirmDialog: Boolean = false,
    // Table Editing, Explicit Cloud Consent & Visual Diff QA
    val selectedTableCell: Pair<Int, Int>? = null,
    val allowCloudGeminiVision: Boolean = false,
    val showCloudConsentDialog: Boolean = false,
    val lastVisualDiffReport: VisualDiffReport? = null,
    val showVisualDiffDialog: Boolean = false,
    val lastVisualComparisonBitmaps: Pair<Bitmap?, Bitmap?> = null to null,
    // Photoshop-Grade Studio Tools State
    val lastRemovedBgColorArgb: Long? = null,
    val lastSampledColorArgb: Long? = null,
    val cloneBrushConfig: com.example.ai.CloneBrushConfig = com.example.ai.CloneBrushConfig(),
    val cloneSourcePointPdf: Pair<Float, Float>? = null,
    val selectionState: com.example.ai.SelectionState = com.example.ai.SelectionState(),
    val pendingAiPreviewTitle: String? = null,
    val isOpeningDocument: Boolean = false,
    val documentOpenStage: String = "",
    // Conversational AI Chat Editor & Native Skill Registry State
    val chatMessages: List<com.example.ai.agent.AiChatMessage> = emptyList(),
    val chatOperationHistory: List<com.example.ai.tools.OperationRecord> = emptyList(),
    val isAiChatBusy: Boolean = false,
    val aiChatProgressText: String = "",
    val pendingAgentConfirmation: com.example.ai.agent.PendingAgentConfirmation? = null,
    val lastChatUserPrompt: String? = null,
    val attachedChatImageUri: Uri? = null,
    val showSkillManagementDialog: Boolean = false,
    val registeredSkills: List<com.example.ai.skills.RegisteredSkill> = emptyList(),
    val skillDependencyReports: Map<String, com.example.ai.skills.SkillDependencyReport> = emptyMap(),
    val skillRejectedReports: List<String> = emptyList(),
    val skillOperationMessage: String? = null,
    // Persistent Memory, History, Preferences, Admin Audit & Integrated OCR
    val chatSessions: List<com.example.ai.agent.ConversationSession> = emptyList(),
    val activeChatSessionId: String = "",
    val showChatHistoryDialog: Boolean = false,
    val aiUserPreferences: com.example.ai.agent.AiUserPreferences = com.example.ai.agent.AiUserPreferences(),
    val adminAuditLog: List<com.example.ai.agent.AdminAuditEntry> = emptyList(),
    val lastExtractedOcrText: String? = null,
    // Multi-Provider AI Router, Chat Modes, Full-Screen Chat, Workspace & Document Builder
    val activeChatMode: com.example.ai.agent.AiChatMode = com.example.ai.agent.AiChatMode.GENERAL_CHAT,
    val showFullScreenChat: Boolean = false,
    val showAiProvidersSettingsDialog: Boolean = false,
    val providerConfigs: List<com.example.ai.providers.AiProviderConfig> = emptyList(),
    val providerHealths: List<com.example.ai.providers.AiProviderHealth> = emptyList(),
    val preferredChatProvider: com.example.ai.providers.AiProviderId? = null,
    val providerMaskedKeys: Map<com.example.ai.providers.AiProviderId, String?> = emptyMap(),
    val providerStatusMessage: String? = null,
    val isProviderBusy: Boolean = false,
    val activeWorkspaceDir: String? = null,
    val activeWorkspaceLabel: String? = null,
    val lastActiveProviderLabel: String = "Gemini (Primary)"
) {
    val currentPage: PdfPageModel?
        get() = document?.getPage(currentPageIndex)

    val singleSelectedElement: PdfElement?
        get() = if (selectedElementIds.size == 1) {
            currentPage?.findElementById(selectedElementIds.first())
        } else null

    val clipboardElement: PdfElement?
        get() = clipboardElements.firstOrNull()
}

class PdfEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(PdfEditorUiState())
    val uiState: StateFlow<PdfEditorUiState> = _uiState.asStateFlow()

    private val undoStack = mutableListOf<PdfDocumentModel>()
    private val redoStack = mutableListOf<PdfDocumentModel>()
    private val recentFilesManager = RecentFilesManager(application)
    private val savedProjectsManager = SavedProjectsManager(application)
    private val localAiProviderManager = LocalAiProviderManager(application)
    private val aiOrchestrator = AiProcessingOrchestrator(
        AiProcessingOrchestrator.defaultAgents(localAiProviderManager)
    )
    private var activeAiJob: Job? = null
    private var documentOpenJob: Job? = null
    private val documentOpenSeq = AtomicInteger(0)
    private var validationJob: Job? = null
    private var packageJob: Job? = null
    private var aiChatJob: Job? = null
    private var ocrJob: Job? = null
    private var lastChatSentPromptKey: String? = null
    private var lastChatSentTimeMs: Long = 0L

    private val aiKeyStore: com.example.ai.providers.EncryptedKeyStore by lazy {
        com.example.ai.providers.EncryptedKeyStore(application)
    }
    private val aiProviderConfigManager: com.example.ai.providers.AiProviderConfigManager by lazy {
        com.example.ai.providers.AiProviderConfigManager(
            configFile = File(application.filesDir, "ai_memory/providers_config.json"),
            keyStore = aiKeyStore
        )
    }
    private val bgNinjaService: com.example.ai.providers.BgNinjaBackgroundRemovalService by lazy {
        com.example.ai.providers.BgNinjaBackgroundRemovalService()
    }
    private val toolHost: com.example.ai.tools.LibreDrawToolHost by lazy { buildToolHost() }
    val toolRegistry: com.example.ai.tools.LibreDrawToolRegistry by lazy {
        com.example.ai.tools.LibreDrawToolRegistry(toolHost)
    }
    val skillRegistry: com.example.ai.skills.AiSkillRegistry by lazy {
        com.example.ai.skills.AiSkillRegistry(context = application, toolRegistry = toolRegistry)
    }
    private val aiProviderRouter: com.example.ai.providers.AiProviderRouter by lazy {
        val geminiClient = com.example.ai.providers.GeminiFirebaseProviderClient(
            planResponseSchema = aiAgentSchemaProvider
        )
        val groqClient = com.example.ai.providers.OpenAiCompatibleProviderClient(
            providerId = com.example.ai.providers.AiProviderId.GROQ,
            keyStore = aiKeyStore
        )
        val xaiClient = com.example.ai.providers.OpenAiCompatibleProviderClient(
            providerId = com.example.ai.providers.AiProviderId.XAI_GROK,
            keyStore = aiKeyStore
        )
        val openRouterClient = com.example.ai.providers.OpenAiCompatibleProviderClient(
            providerId = com.example.ai.providers.AiProviderId.OPENROUTER,
            keyStore = aiKeyStore
        )
        val openAiClient = com.example.ai.providers.OpenAiCompatibleProviderClient(
            providerId = com.example.ai.providers.AiProviderId.OPENAI,
            keyStore = aiKeyStore
        )
        val anthropicClient = com.example.ai.providers.AnthropicProviderClient(
            providerId = com.example.ai.providers.AiProviderId.ANTHROPIC,
            keyStore = aiKeyStore
        )
        val huggingFaceClient = com.example.ai.providers.OpenAiCompatibleProviderClient(
            providerId = com.example.ai.providers.AiProviderId.HUGGINGFACE,
            keyStore = aiKeyStore
        )
        com.example.ai.providers.AiProviderRouter(
            configManager = aiProviderConfigManager,
            clients = listOf(
                geminiClient,
                groqClient,
                xaiClient,
                openRouterClient,
                openAiClient,
                anthropicClient,
                huggingFaceClient
            )
        )
    }
    private val aiAgentSchemaProvider: com.google.firebase.ai.type.Schema by lazy {
        com.example.ai.agent.LibreDrawAiAgent(skillRegistry = skillRegistry, toolRegistry = toolRegistry).planResponseSchemaInternal
    }
    private val aiAgent: com.example.ai.agent.LibreDrawAiAgent by lazy {
        com.example.ai.agent.LibreDrawAiAgent(
            skillRegistry = skillRegistry,
            toolRegistry = toolRegistry,
            providerRouter = aiProviderRouter
        )
    }
    private val conversationMemory: com.example.ai.agent.AiConversationMemory by lazy {
        com.example.ai.agent.AiConversationMemory(File(application.filesDir, "ai_memory"))
    }
    private val capabilityAdminManager: com.example.ai.agent.AppCapabilityAndAdminManager by lazy {
        com.example.ai.agent.AppCapabilityAndAdminManager(File(application.filesDir, "ai_memory/admin_audit.json"))
    }
    private val onlineResearchEngine: com.example.ai.agent.OnlineResearchEngine by lazy {
        com.example.ai.agent.OnlineResearchEngine()
    }
    private val aiWorkspaceRoot: File by lazy {
        File(application.filesDir, "ai_workspace").apply { mkdirs() }
    }
    private val generatedDocsDir: File by lazy {
        File(application.filesDir, "generated_docs").apply { mkdirs() }
    }

    // Transform tracking
    private var transformInitialBounds: PdfRect? = null
    private var transformInitialRotation: Float = 0f
    private var transformStartPoint: PointF? = null
    private var transformTargetId: String? = null

    init {
        OnnxModelManager.initialize(application)
        PdfToolsEngine.listCustomFonts(application)
        refreshDashboardLists()
        viewModelScope.launch {
            aiOrchestrator.state.collect { orch ->
                _uiState.update { it.copy(orchestratorState = orch) }
            }
        }
        val savedManifestUrl = AiModelPackageManager.getConfiguredManifestUrl(application)
        _uiState.update {
            it.copy(
                remoteManifestUrl = savedManifestUrl,
                onnxModelStatuses = OnnxModelManager.getAllModelStatuses(downloadAvailable = savedManifestUrl.isNotBlank()),
                localAiProviders = localAiProviderManager.getAllConfigs()
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            skillRegistry.discoverAllSkills()
            refreshSkillsSnapshot()
            val savedPrefs = conversationMemory.getPreferences()
            val savedSessions = conversationMemory.listSessions()
            val savedAudit = capabilityAdminManager.getAuditLog()
            val activeSession = savedSessions.firstOrNull() ?: com.example.ai.agent.ConversationSession(
                title = "New Chat"
            ).also { conversationMemory.upsertSession(it) }
            val restoredOps = conversationMemory.getOperationsForSession(activeSession.id)
            _uiState.update {
                it.copy(
                    aiUserPreferences = savedPrefs,
                    chatSessions = if (savedSessions.isEmpty()) listOf(activeSession) else savedSessions,
                    activeChatSessionId = activeSession.id,
                    chatMessages = activeSession.messages,
                    chatOperationHistory = restoredOps,
                    adminAuditLog = savedAudit
                )
            }
        }
    }

    fun refreshDashboardLists() {
        _uiState.update {
            it.copy(
                recentFiles = recentFilesManager.getRecentFiles(),
                savedProjects = savedProjectsManager.getSavedProjects()
            )
        }
    }

    fun navigateToHome() {
        _uiState.update {
            it.copy(
                currentScreen = StudioScreen.HOME,
                editingTextElementId = null,
                longPressedElementId = null,
                recentFiles = recentFilesManager.getRecentFiles(),
                savedProjects = savedProjectsManager.getSavedProjects()
            )
        }
    }

    fun resumeActiveDocument() {
        if (_uiState.value.document == null) return
        _uiState.update { it.copy(currentScreen = StudioScreen.EDITOR) }
    }

    fun showDocumentInfo(show: Boolean) {
        _uiState.update { it.copy(showDocumentInfoDialog = show) }
    }

    private fun launchDocumentOpen(
        initialStage: String,
        errorPrefix: String,
        block: suspend (updateStage: (String) -> Unit) -> Unit
    ) {
        // Guard against duplicate concurrent open jobs (latest request wins)
        documentOpenJob?.cancel(CancellationException("Superseded by newer document open request"))
        aiOrchestrator.cancelActiveJob("Document switch")
        val seq = documentOpenSeq.incrementAndGet()
        _uiState.update {
            it.copy(isOpeningDocument = true, documentOpenStage = initialStage, statusMessage = null)
        }
        documentOpenJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                block { stage ->
                    if (documentOpenSeq.get() == seq) {
                        _uiState.update { it.copy(documentOpenStage = stage) }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                e.printStackTrace()
                if (documentOpenSeq.get() == seq) {
                    withContext(Dispatchers.Main) {
                        _uiState.update { it.copy(statusMessage = "$errorPrefix: ${e.message}") }
                    }
                }
            } finally {
                if (documentOpenSeq.get() == seq) {
                    _uiState.update { it.copy(isOpeningDocument = false, documentOpenStage = "") }
                }
            }
        }
    }

    fun closeDocument() {
        documentOpenJob?.cancel(CancellationException("Document closed"))
        documentOpenJob = null
        documentOpenSeq.incrementAndGet()
        aiOrchestrator.cancelActiveJob("Document closed")
        activeAiJob?.cancel()
        activeAiJob = null
        PdfBitmapCache.clear()
        PdfThumbnailProvider.evictAll()
        undoStack.clear()
        redoStack.clear()
        _uiState.update {
            it.copy(
                currentScreen = StudioScreen.HOME,
                document = null,
                originalDocument = null,
                hasUnsavedChanges = false,
                selectedElementIds = emptySet(),
                editingTextElementId = null,
                isOpeningDocument = false,
                documentOpenStage = "",
                canUndo = false,
                canRedo = false,
                activePanelTab = StudioPanelTab.NONE,
                showPropertiesPanel = false
            )
        }
    }

    fun loadSample(sampleType: SamplePdfProvider.SampleType) {
        launchDocumentOpen("Preparing sample PDF...", "Failed to load sample") { updateStage ->
            val context = getApplication<Application>()
            val file = SamplePdfProvider.getSampleFile(context, sampleType)
            updateStage("Parsing PDF pages...")
            val doc = PdfParser.parse(context, file)
            withContext(Dispatchers.Main) {
                applyLoadedDocument(doc, "Loaded ${doc.title} (${doc.pageCount} pages)")
            }
        }
    }

    fun loadFromUri(uri: Uri) {
        launchDocumentOpen("Reading document metadata...", "Failed to open PDF") { updateStage ->
            val context = getApplication<Application>()
            val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIndex >= 0) cursor.getString(nameIndex) else null
            } ?: (uri.lastPathSegment ?: "Imported.pdf")

            val stream = context.contentResolver.openInputStream(uri)
            if (stream == null) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Unable to open selected file stream.") }
                }
                return@launchDocumentOpen
            }
            stream.use { input ->
                updateStage("Parsing $displayName...")
                val doc = PdfParser.parse(context, input, title = displayName, sourceUri = uri)
                recentFilesManager.addRecentFile(uri, displayName, doc.pageCount)
                withContext(Dispatchers.Main) {
                    applyLoadedDocument(doc, "Opened $displayName (${doc.pageCount} pages)")
                }
            }
        }
    }

    fun openSavedProject(entry: SavedProjectEntry) {
        launchDocumentOpen("Opening saved project...", "Failed to open project") { updateStage ->
            val context = getApplication<Application>()
            if (!entry.file.exists()) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Saved file no longer exists") }
                }
                return@launchDocumentOpen
            }
            updateStage("Parsing ${entry.title}...")
            val doc = PdfParser.parse(context, entry.file).copy(title = entry.title)
            withContext(Dispatchers.Main) {
                applyLoadedDocument(doc, "Opened saved project: ${entry.title}")
            }
        }
    }

    fun deleteSavedProject(entry: SavedProjectEntry) {
        savedProjectsManager.deleteProject(entry)
        refreshDashboardLists()
        _uiState.update { it.copy(statusMessage = "Removed ${entry.title}") }
    }

    fun createBlankDocument(
        title: String = "Untitled Document",
        widthPt: Float = 612f,
        heightPt: Float = 792f,
        pageCount: Int = 1,
        bgColorArgb: Long? = null
    ) {
        val safeTitle = title.ifBlank { "Untitled Document" }
        val safeCount = pageCount.coerceIn(1, 20)
        val initialBg = PageBackgroundConfig(
            colorArgb = bgColorArgb,
            isLocked = true,
            isCustomBackground = bgColorArgb != null,
            label = if (bgColorArgb == null) "Default White Paper" else "Custom Paper Color"
        )
        val pages = (0 until safeCount).map { idx ->
            PdfPageModel(
                pageIndex = idx,
                widthPt = widthPt,
                heightPt = heightPt,
                contentClassification = PageContentClassification.NATIVE_EDITABLE,
                backgroundConfig = initialBg,
                originalBackgroundConfig = initialBg
            )
        }
        val doc = PdfDocumentModel(
            title = safeTitle,
            pages = pages,
            isModified = false
        )
        applyLoadedDocument(
            doc = doc,
            message = "Created $safeTitle ($safeCount page${if (safeCount > 1) "s" else ""})",
            startInEditMode = true
        )
    }

    private fun applyLoadedDocument(
        doc: PdfDocumentModel,
        message: String,
        startInEditMode: Boolean = false
    ) {
        PdfBitmapCache.clear()
        PdfThumbnailProvider.evictAll()
        undoStack.clear()
        redoStack.clear()
        val page0 = doc.getPage(0)
        _uiState.update {
            it.copy(
                currentScreen = StudioScreen.EDITOR,
                document = doc,
                originalDocument = doc,
                hasUnsavedChanges = false,
                currentPageIndex = 0,
                selectedElementIds = emptySet(),
                editingTextElementId = null,
                longPressedElementId = null,
                isReaderMode = !startInEditMode,
                fitMode = ViewportFitMode.FIT_PAGE,
                documentLoadId = it.documentLoadId + 1,
                scrollToPageRequest = 0 to ((it.scrollToPageRequest?.second ?: 0) + 1),
                canUndo = false,
                canRedo = false,
                isScannedPage = page0?.isScannedPage ?: false,
                backgroundComplexityWarning = null,
                activePanelTab = StudioPanelTab.NONE,
                showPropertiesPanel = false,
                recentFiles = recentFilesManager.getRecentFiles(),
                savedProjects = savedProjectsManager.getSavedProjects(),
                lastExtractedOcrText = null,
                statusMessage = message
            )
        }
        persistActiveDocumentMemory(doc, pageIndex = 0)
    }

    fun restoreOriginalDocument() {
        val orig = _uiState.value.originalDocument ?: return
        pushUndo()
        _uiState.update {
            it.copy(
                document = orig,
                hasUnsavedChanges = false,
                selectedElementIds = emptySet(),
                editingTextElementId = null,
                isScannedPage = orig.getPage(it.currentPageIndex)?.isScannedPage ?: false,
                backgroundComplexityWarning = null,
                statusMessage = "Restored original document snapshot"
            )
        }
    }

    fun saveDocument() {
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val saveDir = File(context.filesDir, "saved_pdfs")
                if (!saveDir.exists()) saveDir.mkdirs()

                val cleanTitle = doc.title.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
                val targetName = if (cleanTitle.endsWith("_edited")) "$cleanTitle.pdf" else "${cleanTitle}_edited.pdf"
                val targetFile = File(saveDir, targetName)
                PdfExporter.export(context, doc, targetFile).getOrThrow()

                val classLabel = classifyDocLabel(doc)
                savedProjectsManager.recordSavedProject(
                    file = targetFile,
                    title = doc.title.removeSuffix(".pdf"),
                    pageCount = doc.pageCount,
                    classificationLabel = classLabel
                )

                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            hasUnsavedChanges = false,
                            lastSavedTime = System.currentTimeMillis(),
                            savedProjects = savedProjectsManager.getSavedProjects(),
                            statusMessage = "Saved working copy (${targetFile.name})"
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            statusMessage = "Failed to save: ${e.message}"
                        )
                    }
                }
            }
        }
    }

    private fun classifyDocLabel(doc: PdfDocumentModel): String = when {
        doc.pages.any { it.contentClassification == PageContentClassification.MIXED_NATIVE_AND_FLATTENED } -> "Mixed PDF"
        doc.pages.any { it.contentClassification == PageContentClassification.FLATTENED_IMAGE } -> "Flattened / OCR"
        else -> "Native Editable"
    }

    fun saveDocumentAs(targetUri: Uri) {
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch(Dispatchers.IO) {
            var tempFile: File? = null
            try {
                val context = getApplication<Application>()
                tempFile = File(context.cacheDir, "save_as_${System.currentTimeMillis()}.pdf")
                PdfExporter.export(context, doc, tempFile).getOrThrow()

                context.contentResolver.openOutputStream(targetUri)?.use { output ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(output)
                    }
                } ?: throw IllegalStateException("Unable to open destination file")

                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            hasUnsavedChanges = false,
                            lastSavedTime = System.currentTimeMillis(),
                            statusMessage = "Saved PDF copy successfully"
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            statusMessage = "Save As failed: ${e.message}"
                        )
                    }
                }
            } finally {
                tempFile?.delete()
            }
        }
    }

    fun requestOverwriteOriginalFile(show: Boolean) {
        _uiState.update { it.copy(showOverwriteConfirmDialog = show) }
    }

    fun overwriteOriginalFile() {
        val doc = _uiState.value.document ?: return
        val targetUri = doc.sourceUri
        _uiState.update { it.copy(showOverwriteConfirmDialog = false) }
        if (targetUri == null) {
            _uiState.update {
                it.copy(statusMessage = "No writable original file URI attached — use 'Save As...' or 'Export Image' instead.")
            }
            return
        }
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch(Dispatchers.IO) {
            var tempFile: File? = null
            try {
                val context = getApplication<Application>()
                val isImageDoc = doc.sourceType == DocumentSourceType.IMAGE
                if (isImageDoc) {
                    val fmt = when {
                        doc.sourceMimeType.contains("png", ignoreCase = true) ->
                            if (doc.hasAlphaChannel || doc.pages.firstOrNull()?.backgroundConfig?.isTransparent == true) {
                                ImageExportFormat.TRANSPARENT_PNG
                            } else ImageExportFormat.PNG
                        doc.sourceMimeType.contains("webp", ignoreCase = true) -> ImageExportFormat.WEBP
                        else -> ImageExportFormat.JPEG
                    }
                    tempFile = File(context.cacheDir, "overwrite_${System.currentTimeMillis()}.${fmt.extension}")
                    UniversalExporter.export(
                        context = context,
                        document = doc,
                        outputFile = tempFile,
                        format = fmt,
                        pageIndex = _uiState.value.currentPageIndex.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0)),
                        quality = 94
                    ).getOrThrow()
                } else {
                    tempFile = File(context.cacheDir, "overwrite_${System.currentTimeMillis()}.pdf")
                    PdfExporter.export(context, doc, tempFile).getOrThrow()
                }

                val stream = try {
                    context.contentResolver.openOutputStream(targetUri, "wt")
                } catch (_: Exception) {
                    context.contentResolver.openOutputStream(targetUri, "w")
                } ?: throw IllegalStateException("Original file provider does not allow write access")

                stream.use { output ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(output)
                    }
                }

                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            hasUnsavedChanges = false,
                            lastSavedTime = System.currentTimeMillis(),
                            statusMessage = "Updated original file: ${doc.title}"
                        )
                    }
                }
            } catch (sec: SecurityException) {
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            statusMessage = "Original photo URI is read-only — open via Storage/Files to overwrite, or use 'Save As...'."
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            statusMessage = "Could not overwrite original (${e.message ?: "read-only"}). Try 'Save As...'."
                        )
                    }
                }
            } finally {
                tempFile?.delete()
            }
        }
    }

    fun prepareShareFile(onReady: (File) -> Unit) {
        val doc = _uiState.value.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val exportDir = File(context.cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()
                val safeName = doc.title.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val shareFile = File(exportDir, "${safeName}_share.pdf")
                PdfExporter.export(context, doc, shareFile).getOrThrow()
                withContext(Dispatchers.Main) {
                    onReady(shareFile)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Share failed: ${e.message}") }
                }
            }
        }
    }

    fun toggleReaderMode() {
        _uiState.update {
            val newMode = !it.isReaderMode
            it.copy(
                isReaderMode = newMode,
                selectedElementIds = if (newMode) emptySet() else it.selectedElementIds,
                activePanelTab = if (newMode) StudioPanelTab.NONE else it.activePanelTab,
                showPropertiesPanel = if (newMode) false else it.showPropertiesPanel,
                statusMessage = if (newMode) "Switched to PDF Reader view" else "Switched to Edit mode"
            )
        }
    }

    fun setReaderMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                isReaderMode = enabled,
                selectedElementIds = if (enabled) emptySet() else it.selectedElementIds,
                activePanelTab = if (enabled) StudioPanelTab.NONE else it.activePanelTab,
                showPropertiesPanel = if (enabled) false else it.showPropertiesPanel
            )
        }
    }

    fun showRecentFilesDialog(show: Boolean) {
        _uiState.update {
            it.copy(
                showRecentFilesDialog = show,
                recentFiles = recentFilesManager.getRecentFiles()
            )
        }
    }

    fun openRecentEntry(entry: RecentPdfEntry) {
        val uri = Uri.parse(entry.uriString)
        loadFromUri(uri)
        showRecentFilesDialog(false)
    }

    private fun estimateUniqueBitmapBytes(docs: List<PdfDocumentModel>): Long {
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>())
        var total = 0L
        for (doc in docs) {
            for (page in doc.pages) {
                page.pageBackgroundBitmap?.let { if (!it.isRecycled && seen.add(it)) total += it.byteCount.toLong() }
                page.backgroundConfig.imageBitmap?.let { if (!it.isRecycled && seen.add(it)) total += it.byteCount.toLong() }
                for (elem in page.elements) {
                    if (elem is PdfImageElement) {
                        elem.bitmap?.let { if (!it.isRecycled && seen.add(it)) total += it.byteCount.toLong() }
                        elem.alphaMaskBitmap?.let { if (!it.isRecycled && seen.add(it)) total += it.byteCount.toLong() }
                    }
                }
            }
        }
        return total
    }

    private fun pushUndo() {
        val currentDoc = _uiState.value.document ?: return
        undoStack.add(currentDoc)
        // Enforce both step cap and unique bitmap memory budget to prevent OOM during long edit sessions
        while (undoStack.size > MAX_UNDO_STEPS || (undoStack.size > 1 && estimateUniqueBitmapBytes(undoStack) > MAX_UNDO_BYTES)) {
            undoStack.removeAt(0)
        }
        redoStack.clear()
        _uiState.update { it.copy(canUndo = true, canRedo = false, hasUnsavedChanges = true) }
    }

    override fun onCleared() {
        super.onCleared()
        documentOpenJob?.cancel(CancellationException("ViewModel cleared"))
        activeAiJob?.cancel(CancellationException("ViewModel cleared"))
        validationJob?.cancel(CancellationException("ViewModel cleared"))
        packageJob?.cancel(CancellationException("ViewModel cleared"))
        aiOrchestrator.cancelActiveJob("ViewModel cleared")
        OnnxModelManager.releaseSessionIfIdle()
        PdfBitmapCache.clear()
        PdfThumbnailProvider.evictAll()
        undoStack.clear()
        redoStack.clear()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val currentDoc = _uiState.value.document ?: return
        val previousDoc = undoStack.removeAt(undoStack.lastIndex)
        redoStack.add(currentDoc)
        _uiState.update {
            it.copy(
                document = previousDoc,
                canUndo = undoStack.isNotEmpty(),
                canRedo = true,
                hasUnsavedChanges = undoStack.isNotEmpty(),
                isScannedPage = previousDoc.getPage(it.currentPageIndex)?.isScannedPage ?: false,
                statusMessage = "Undo"
            )
        }
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val currentDoc = _uiState.value.document ?: return
        val nextDoc = redoStack.removeAt(redoStack.lastIndex)
        undoStack.add(currentDoc)
        _uiState.update {
            it.copy(
                document = nextDoc,
                canUndo = true,
                canRedo = redoStack.isNotEmpty(),
                hasUnsavedChanges = true,
                isScannedPage = nextDoc.getPage(it.currentPageIndex)?.isScannedPage ?: false,
                statusMessage = "Redo"
            )
        }
    }

    fun selectPage(index: Int, requestScroll: Boolean = true) {
        val doc = _uiState.value.document ?: return
        if (index in 0 until doc.pageCount) {
            _uiState.update {
                val pageChanged = index != it.currentPageIndex
                val nextReq = if (requestScroll) {
                    index to ((it.scrollToPageRequest?.second ?: 0) + 1)
                } else {
                    it.scrollToPageRequest
                }
                it.copy(
                    currentPageIndex = index,
                    selectedElementIds = if (requestScroll && pageChanged) emptySet() else it.selectedElementIds,
                    editingTextElementId = if (requestScroll && pageChanged) null else it.editingTextElementId,
                    longPressedElementId = null,
                    scrollToPageRequest = nextReq,
                    isScannedPage = doc.getPage(index)?.isScannedPage ?: false
                )
            }
        }
    }

    fun onVisiblePageChanged(index: Int) {
        val doc = _uiState.value.document ?: return
        if (index in 0 until doc.pageCount && index != _uiState.value.currentPageIndex) {
            _uiState.update {
                it.copy(
                    currentPageIndex = index,
                    isScannedPage = doc.getPage(index)?.isScannedPage ?: false
                )
            }
        }
    }

    fun requestFitPageZoom() {
        _uiState.update {
            it.copy(
                fitMode = ViewportFitMode.FIT_PAGE,
                resetFitZoomTrigger = it.resetFitZoomTrigger + 1
            )
        }
    }

    fun requestFitWidthZoom() {
        _uiState.update {
            it.copy(
                fitMode = ViewportFitMode.FIT_WIDTH,
                resetFitZoomTrigger = it.resetFitZoomTrigger + 1
            )
        }
    }

    fun selectObject(id: String?, isToggle: Boolean = false) {
        if (id == null) {
            _uiState.update {
                it.copy(
                    selectedElementIds = emptySet(),
                    selectedTableCell = null,
                    editingTextElementId = null,
                    longPressedElementId = null
                )
            }
            return
        }

        _uiState.update { state ->
            val newSelection = if (state.isMultiSelectMode || isToggle) {
                if (state.selectedElementIds.contains(id)) {
                    state.selectedElementIds - id
                } else {
                    state.selectedElementIds + id
                }
            } else {
                setOf(id)
            }
            val selectedTable = if (newSelection.size == 1) {
                state.currentPage?.findElementById(newSelection.first()) as? PdfTableElement
            } else null
            state.copy(
                selectedElementIds = newSelection,
                selectedTableCell = if (selectedTable != null) (0 to 0) else null,
                editingTextElementId = null,
                longPressedElementId = null
            )
        }
    }

    fun selectLayerElements(ids: Set<String>) {
        _uiState.update {
            it.copy(
                isReaderMode = false,
                selectedElementIds = ids,
                editingTextElementId = null,
                longPressedElementId = null
            )
        }
    }

    fun setLongPressedElement(id: String?) {
        _uiState.update {
            if (id != null) {
                it.copy(
                    isReaderMode = false,
                    selectedElementIds = if (it.selectedElementIds.contains(id)) it.selectedElementIds else setOf(id),
                    longPressedElementId = id
                )
            } else {
                it.copy(longPressedElementId = null)
            }
        }
    }

    fun toggleMultiSelectMode() {
        _uiState.update {
            val next = !it.isMultiSelectMode
            it.copy(
                isMultiSelectMode = next,
                isReaderMode = if (next) false else it.isReaderMode,
                statusMessage = if (next) "Multi-select enabled" else "Single-select mode"
            )
        }
    }

    fun startTextEditing(id: String) {
        val page = _uiState.value.currentPage ?: return
        val element = page.findElementById(id) as? PdfTextElement ?: return
        if (page.isEffectivelyLocked(element)) {
            _uiState.update { it.copy(statusMessage = "Object is locked. Unlock it to edit text.") }
            return
        }
        _uiState.update {
            it.copy(
                isReaderMode = false,
                selectedElementIds = setOf(id),
                editingTextElementId = id,
                editingTextValue = element.text,
                showTextOverflowWarning = false,
                longPressedElementId = null
            )
        }
    }

    fun updateEditingText(newValue: String) {
        val targetId = _uiState.value.editingTextElementId ?: return
        val elem = _uiState.value.currentPage?.findElementById(targetId) as? PdfTextElement ?: return
        val isOverflow = newValue.length > elem.originalText.length * 1.5f && newValue.length > 30

        _uiState.update { it.copy(editingTextValue = newValue, showTextOverflowWarning = isOverflow) }

        val updated = elem.copy(text = newValue, isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun finishTextEditing() {
        val targetId = _uiState.value.editingTextElementId ?: return
        pushUndo()
        val textValue = _uiState.value.editingTextValue
        val elem = _uiState.value.currentPage?.findElementById(targetId) as? PdfTextElement
        if (elem != null) {
            val updated = elem.copy(text = textValue, isModified = true)
            updateElementInCurrentPage(updated, pushToUndo = false)
        }
        _uiState.update {
            it.copy(editingTextElementId = null, showTextOverflowWarning = false, statusMessage = "Text updated")
        }
    }

    fun cancelTextEditing() {
        val targetId = _uiState.value.editingTextElementId ?: return
        val elem = _uiState.value.currentPage?.findElementById(targetId) as? PdfTextElement
        if (elem != null) {
            val reverted = elem.copy(text = elem.originalText)
            updateElementInCurrentPage(reverted, pushToUndo = false)
        }
        _uiState.update { it.copy(editingTextElementId = null, showTextOverflowWarning = false) }
    }

    fun fitTextToBox() {
        val targetId = _uiState.value.singleSelectedElement?.id ?: return
        val elem = _uiState.value.currentPage?.findElementById(targetId) as? PdfTextElement ?: return
        pushUndo()
        val ratio = (elem.originalText.length.toFloat() / elem.text.length.coerceAtLeast(1).toFloat()).coerceIn(0.5f, 1f)
        val newFontSize = (elem.fontSizePt * ratio).coerceAtLeast(6f)
        val updated = elem.copy(fontSizePt = newFontSize, isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
        _uiState.update { it.copy(showTextOverflowWarning = false, statusMessage = "Adjusted font size to fit: ${newFontSize.toInt()}pt") }
    }

    fun expandBoxToText() {
        val targetId = _uiState.value.singleSelectedElement?.id ?: return
        val elem = _uiState.value.currentPage?.findElementById(targetId) as? PdfTextElement ?: return
        pushUndo()
        val lines = elem.text.split("\n").size.coerceAtLeast(1)
        val neededHeight = (lines * elem.fontSizePt * elem.lineSpacingMultiplier) + 8f
        val newBounds = elem.bounds.copy(bottom = elem.bounds.top + maxOf(elem.bounds.height, neededHeight))
        val updated = elem.copy(bounds = newBounds, isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
        _uiState.update { it.copy(showTextOverflowWarning = false, statusMessage = "Expanded bounding box") }
    }

    fun startTransform(handle: HandleType, touchPdfPoint: PointF) {
        val page = _uiState.value.currentPage ?: return
        val single = _uiState.value.singleSelectedElement ?: return
        if (page.isEffectivelyLocked(single)) return

        transformTargetId = single.id
        transformInitialBounds = single.bounds
        transformInitialRotation = single.rotation
        transformStartPoint = touchPdfPoint

        _uiState.update { it.copy(activeHandle = handle, isTransforming = true) }
    }

    fun updateTransform(currentPdfPoint: PointF) {
        val targetId = transformTargetId ?: return
        val initialBounds = transformInitialBounds ?: return
        val startPoint = transformStartPoint ?: return
        val page = _uiState.value.currentPage ?: return
        val currentElem = page.findElementById(targetId) ?: return
        if (page.isEffectivelyLocked(currentElem)) return

        val rawDx = currentPdfPoint.x - startPoint.x
        val rawDy = currentPdfPoint.y - startPoint.y
        val gridStep = 12f
        val snap: (Float) -> Float = { v ->
            if (_uiState.value.snapToGrid) (v / gridStep).roundToInt() * gridStep else v
        }
        val dx = snap(rawDx)
        val dy = snap(rawDy)

        when (_uiState.value.activeHandle) {
            HandleType.NONE -> {
                val snappedLeft = snap(initialBounds.left + rawDx)
                val snappedTop = snap(initialBounds.top + rawDy)
                val newBounds = PdfRect.fromLtwh(snappedLeft, snappedTop, initialBounds.width, initialBounds.height)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.ROTATE -> {
                val center = PointF(initialBounds.centerX, initialBounds.centerY)
                val newAngle = PdfCoordinateTransformer.computeRotationAngle(currentPdfPoint, center)
                val updated = currentElem.copyWith(rotation = newAngle, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.TOP_LEFT -> {
                val newBounds = initialBounds.resized(dLeft = dx, dTop = dy, dRight = 0f, dBottom = 0f)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.TOP_CENTER -> {
                val newBounds = initialBounds.resized(dLeft = 0f, dTop = dy, dRight = 0f, dBottom = 0f)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.TOP_RIGHT -> {
                val newBounds = initialBounds.resized(dLeft = 0f, dTop = dy, dRight = dx, dBottom = 0f)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.CENTER_RIGHT -> {
                val newBounds = initialBounds.resized(dLeft = 0f, dTop = 0f, dRight = dx, dBottom = 0f)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.BOTTOM_RIGHT -> {
                val newBounds = initialBounds.resized(dLeft = 0f, dTop = 0f, dRight = dx, dBottom = dy)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.BOTTOM_CENTER -> {
                val newBounds = initialBounds.resized(dLeft = 0f, dTop = 0f, dRight = 0f, dBottom = dy)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.BOTTOM_LEFT -> {
                val newBounds = initialBounds.resized(dLeft = dx, dTop = 0f, dRight = 0f, dBottom = dy)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
            HandleType.CENTER_LEFT -> {
                val newBounds = initialBounds.resized(dLeft = dx, dTop = 0f, dRight = 0f, dBottom = 0f)
                val updated = currentElem.copyWith(bounds = newBounds, isModified = true)
                updateElementInCurrentPage(updated, pushToUndo = false)
            }
        }
    }

    fun endTransform() {
        if (_uiState.value.isTransforming) {
            pushUndo()
            _uiState.update { it.copy(activeHandle = HandleType.NONE, isTransforming = false) }
            transformTargetId = null
            transformInitialBounds = null
            transformStartPoint = null
        }
    }

    fun replaceSelectedImage(uri: Uri) {
        val page = _uiState.value.currentPage ?: return
        val selectedId = _uiState.value.singleSelectedElement?.id ?: return
        val currentElem = page.findElementById(selectedId) as? PdfImageElement ?: return
        if (page.isEffectivelyLocked(currentElem)) {
            _uiState.update { it.copy(statusMessage = "Image is locked. Unlock it first.") }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                } ?: return@launch

                withContext(Dispatchers.Main) {
                    pushUndo()
                    val updated = currentElem.copy(
                        bitmap = bitmap,
                        localImageUri = uri,
                        isReplaced = true,
                        isModified = true
                    )
                    updateElementInCurrentPage(updated, pushToUndo = false)
                    _uiState.update { it.copy(statusMessage = "Image replaced (${bitmap.width}x${bitmap.height})") }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Failed to load image: ${e.message}") }
                }
            }
        }
    }

    fun insertNewTextElement() {
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val maxZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val cx = (page.widthPt * 0.2f).coerceAtLeast(36f)
        val cy = (page.heightPt * 0.25f).coerceAtLeast(60f)
        val newText = PdfTextElement(
            pageIndex = page.pageIndex,
            bounds = PdfRect.fromLtwh(cx, cy, (page.widthPt * 0.5f).coerceAtLeast(160f), 34f),
            zIndex = maxZ,
            isModified = true,
            name = "Added Text",
            origin = ElementOrigin.VIRTUAL_OVERLAY,
            text = "New Text Block",
            fontFamily = "Arial",
            fontSizePt = 14f,
            colorArgb = 0xFF0F172AL
        )
        val updatedPage = page.withAddedElement(newText)
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                isReaderMode = false,
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = setOf(newText.id),
                editingTextElementId = newText.id,
                editingTextValue = newText.text,
                statusMessage = "Inserted new text object"
            )
        }
    }

    fun insertNewShapeElement(shapeType: ShapeType = ShapeType.RECTANGLE) {
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val maxZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val left = page.widthPt * 0.25f
        val top = page.heightPt * 0.35f
        val height = if (shapeType == ShapeType.LINE || shapeType == ShapeType.ARROW) 24f else 84f
        val newShape = PdfShapeElement(
            pageIndex = page.pageIndex,
            bounds = PdfRect.fromLtwh(left, top, 140f, height),
            zIndex = maxZ,
            isModified = true,
            name = "${shapeType.name.lowercase().replaceFirstChar { it.uppercase() }} Shape",
            origin = ElementOrigin.VIRTUAL_OVERLAY,
            shapeType = shapeType,
            fillColorArgb = if (shapeType == ShapeType.LINE || shapeType == ShapeType.ARROW) null else 0x332563EBL,
            strokeColorArgb = 0xFF2563EBL,
            strokeWidthPt = 2f
        )
        val updatedPage = page.withAddedElement(newShape)
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                isReaderMode = false,
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = setOf(newShape.id),
                activePanelTab = StudioPanelTab.PROPERTIES,
                showPropertiesPanel = true,
                statusMessage = "Inserted ${shapeType.name.lowercase()} shape"
            )
        }
    }

    fun insertNewImageElement(uri: Uri) {
        val page = _uiState.value.currentPage ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                } ?: return@launch

                withContext(Dispatchers.Main) {
                    pushUndo()
                    val latestPage = _uiState.value.currentPage ?: page
                    val maxZ = (latestPage.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
                    val targetW = minOf(220f, latestPage.widthPt * 0.5f)
                    val aspect = bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1).toFloat()
                    val targetH = (targetW * aspect).coerceIn(48f, latestPage.heightPt * 0.45f)
                    val left = (latestPage.widthPt - targetW) / 2f
                    val top = (latestPage.heightPt - targetH) / 3f

                    val imgElem = PdfImageElement(
                        pageIndex = latestPage.pageIndex,
                        bounds = PdfRect.fromLtwh(left, top, targetW, targetH),
                        zIndex = maxZ,
                        isModified = true,
                        name = "Inserted Image",
                        origin = ElementOrigin.IMPORTED,
                        originalResourceName = uri.lastPathSegment ?: "Inserted Image",
                        bitmap = bitmap,
                        localImageUri = uri,
                        fitMode = ImageFitMode.FIT_CENTER
                    )
                    val updatedPage = latestPage.withAddedElement(imgElem)
                    val doc = _uiState.value.document ?: return@withContext
                    _uiState.update {
                        it.copy(
                            isReaderMode = false,
                            document = doc.withUpdatedPage(updatedPage),
                            selectedElementIds = setOf(imgElem.id),
                            activePanelTab = StudioPanelTab.PROPERTIES,
                            showPropertiesPanel = true,
                            statusMessage = "Inserted image (${bitmap.width}x${bitmap.height})"
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Failed to insert image: ${e.message}") }
                }
            }
        }
    }

    fun updateImageFitMode(fitMode: ImageFitMode) {
        updateImageProperties(fitMode = fitMode)
    }

    fun updateImageProperties(
        fitMode: ImageFitMode? = null,
        opacity: Float? = null,
        cropRectNormalized: PdfRect? = null,
        preserveAspectRatio: Boolean? = null
    ) {
        val selectedId = _uiState.value.singleSelectedElement?.id ?: return
        val currentElem = _uiState.value.currentPage?.findElementById(selectedId) as? PdfImageElement ?: return
        pushUndo()
        val updated = currentElem.copy(
            fitMode = fitMode ?: currentElem.fitMode,
            opacity = (opacity ?: currentElem.opacity).coerceIn(0.05f, 1f),
            cropNormalizedRect = cropRectNormalized ?: currentElem.cropNormalizedRect,
            preserveAspectRatio = preserveAspectRatio ?: currentElem.preserveAspectRatio,
            isModified = true
        )
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun updateElementGeometry(
        left: Float? = null,
        top: Float? = null,
        width: Float? = null,
        height: Float? = null,
        rotation: Float? = null
    ) {
        val page = _uiState.value.currentPage ?: return
        val elem = _uiState.value.singleSelectedElement ?: return
        if (page.isEffectivelyLocked(elem)) return
        pushUndo()
        val newLeft = left ?: elem.bounds.left
        val newTop = top ?: elem.bounds.top
        val newWidth = (width ?: elem.bounds.width).coerceAtLeast(8f)
        val newHeight = (height ?: elem.bounds.height).coerceAtLeast(8f)
        val newBounds = PdfRect.fromLtwh(newLeft, newTop, newWidth, newHeight)
        val updated = elem.copyWith(
            bounds = newBounds,
            rotation = (rotation ?: elem.rotation) % 360f,
            isModified = true
        )
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun updateElementOpacity(opacity: Float) {
        val page = _uiState.value.currentPage ?: return
        val elem = _uiState.value.singleSelectedElement ?: return
        if (page.isEffectivelyLocked(elem)) return
        pushUndo()
        val updated = elem.copyWith(opacity = opacity.coerceIn(0.05f, 1f), isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun updateTextFormatting(
        fontFamily: String? = null,
        fontSizePt: Float? = null,
        isBold: Boolean? = null,
        isItalic: Boolean? = null,
        isUnderline: Boolean? = null,
        colorArgb: Long? = null,
        alignment: TextAlignment? = null,
        letterSpacing: Float? = null,
        lineSpacingMultiplier: Float? = null
    ) {
        val selectedId = _uiState.value.singleSelectedElement?.id ?: return
        val currentElem = _uiState.value.currentPage?.findElementById(selectedId) as? PdfTextElement ?: return
        pushUndo()

        val updated = currentElem.copy(
            fontFamily = fontFamily ?: currentElem.fontFamily,
            fontSizePt = fontSizePt ?: currentElem.fontSizePt,
            isBold = isBold ?: currentElem.isBold,
            isItalic = isItalic ?: currentElem.isItalic,
            isUnderline = isUnderline ?: currentElem.isUnderline,
            colorArgb = colorArgb ?: currentElem.colorArgb,
            alignment = alignment ?: currentElem.alignment,
            letterSpacing = letterSpacing ?: currentElem.letterSpacing,
            lineSpacingMultiplier = lineSpacingMultiplier ?: currentElem.lineSpacingMultiplier,
            isModified = true
        )
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun updateShapeProperties(
        shapeType: ShapeType? = null,
        fillColorArgb: Long? = null,
        strokeColorArgb: Long? = null,
        strokeWidthPt: Float? = null,
        clearFill: Boolean = false
    ) {
        val selectedId = _uiState.value.singleSelectedElement?.id ?: return
        val currentElem = _uiState.value.currentPage?.findElementById(selectedId) as? PdfShapeElement ?: return
        pushUndo()

        val updated = currentElem.copy(
            shapeType = shapeType ?: currentElem.shapeType,
            fillColorArgb = if (clearFill) null else (fillColorArgb ?: currentElem.fillColorArgb),
            strokeColorArgb = strokeColorArgb ?: currentElem.strokeColorArgb,
            strokeWidthPt = strokeWidthPt ?: currentElem.strokeWidthPt,
            isModified = true
        )
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun deleteSelected() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val unlockedIds = selectedIds.filter { id ->
            val elem = page.findElementById(id)
            elem != null && !page.isEffectivelyLocked(elem)
        }
        if (unlockedIds.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Selected object(s) are locked. Unlock before deleting.") }
            return
        }

        pushUndo()
        var updatedPage = page
        for (id in unlockedIds) {
            updatedPage = updatedPage.withDeletedElement(id)
        }
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = emptySet(),
                longPressedElementId = null,
                statusMessage = "Deleted ${unlockedIds.size} object(s)"
            )
        }
    }

    fun duplicateSelected() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val targets = page.activeElements.filter { it.id in selectedIds }
        if (targets.isEmpty()) return

        pushUndo()
        var maxZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        var updatedPage = page
        val newIds = mutableSetOf<String>()

        for (item in targets) {
            val clone = cloneElementForPage(
                source = item,
                targetPageIndex = page.pageIndex,
                newZIndex = maxZ++,
                offsetX = 14f,
                offsetY = 14f
            )
            updatedPage = updatedPage.withAddedElement(clone)
            newIds.add(clone.id)
        }

        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = newIds,
                longPressedElementId = null,
                statusMessage = "Duplicated ${newIds.size} object(s)"
            )
        }
    }

    fun copySelected() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val items = page.activeElements.filter { it.id in selectedIds }
        if (items.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboardElements = items,
                longPressedElementId = null,
                statusMessage = "Copied ${items.size} object(s) to Studio clipboard"
            )
        }
    }

    fun cutSelected() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val items = page.activeElements.filter { it.id in selectedIds && !page.isEffectivelyLocked(it) }
        if (items.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Selected object(s) are locked and cannot be cut") }
            return
        }

        pushUndo()
        var updatedPage = page
        for (item in items) {
            updatedPage = updatedPage.withDeletedElement(item.id)
        }
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                clipboardElements = items,
                selectedElementIds = emptySet(),
                longPressedElementId = null,
                statusMessage = "Cut ${items.size} object(s) to Studio clipboard"
            )
        }
    }

    fun paste() {
        val clip = _uiState.value.clipboardElements
        if (clip.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        pushUndo()

        var maxZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        var updatedPage = page
        val pastedIds = mutableSetOf<String>()

        for (item in clip) {
            val pasted = cloneElementForPage(
                source = item,
                targetPageIndex = page.pageIndex,
                newZIndex = maxZ++,
                offsetX = 18f,
                offsetY = 18f,
                clampWidth = page.widthPt,
                clampHeight = page.heightPt
            )
            updatedPage = updatedPage.withAddedElement(pasted)
            pastedIds.add(pasted.id)
        }

        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                isReaderMode = false,
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = pastedIds,
                longPressedElementId = null,
                statusMessage = "Pasted ${pastedIds.size} object(s) onto Page ${page.pageIndex + 1}"
            )
        }
    }

    private fun cloneElementForPage(
        source: PdfElement,
        targetPageIndex: Int,
        newZIndex: Int,
        offsetX: Float,
        offsetY: Float,
        clampWidth: Float? = null,
        clampHeight: Float? = null
    ): PdfElement {
        var newBounds = source.bounds.offset(offsetX, offsetY)
        if (clampWidth != null && clampHeight != null) {
            val maxX = (clampWidth - newBounds.width).coerceAtLeast(0f)
            val maxY = (clampHeight - newBounds.height).coerceAtLeast(0f)
            val clampedLeft = newBounds.left.coerceIn(0f, maxX)
            val clampedTop = newBounds.top.coerceIn(0f, maxY)
            newBounds = PdfRect.fromLtwh(clampedLeft, clampedTop, newBounds.width, newBounds.height)
        }
        val newId = UUID.randomUUID().toString()
        val copyName = if (source.name.isNotBlank()) "${source.name} Copy" else ""
        return when (source) {
            is PdfTextElement -> source.copy(
                id = newId,
                pageIndex = targetPageIndex,
                bounds = newBounds,
                zIndex = newZIndex,
                isLocked = false,
                groupId = null,
                isModified = true,
                name = copyName
            )
            is PdfImageElement -> source.copy(
                id = newId,
                pageIndex = targetPageIndex,
                bounds = newBounds,
                zIndex = newZIndex,
                isLocked = false,
                groupId = null,
                isModified = true,
                isBackgroundImage = false,
                name = copyName
            )
            is PdfShapeElement -> source.copy(
                id = newId,
                pageIndex = targetPageIndex,
                bounds = newBounds,
                zIndex = newZIndex,
                isLocked = false,
                groupId = null,
                isModified = true,
                name = copyName
            )
            is PdfTableElement -> source.copy(
                id = newId,
                pageIndex = targetPageIndex,
                bounds = newBounds,
                zIndex = newZIndex,
                isLocked = false,
                groupId = null,
                isModified = true,
                name = copyName
            )
        }
    }

    fun bringForward() {
        val single = _uiState.value.singleSelectedElement ?: return
        val page = _uiState.value.currentPage ?: return
        val active = page.activeElements.sortedBy { it.zIndex }
        val idx = active.indexOfFirst { it.id == single.id }
        if (idx in 0 until active.lastIndex) {
            pushUndo()
            val next = active[idx + 1]
            val swap1 = single.copyWith(zIndex = next.zIndex, isModified = true)
            val swap2 = next.copyWith(zIndex = single.zIndex, isModified = true)
            val updatedPage = page.withUpdatedElement(swap1).withUpdatedElement(swap2)
            val doc = _uiState.value.document ?: return
            _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage), statusMessage = "Brought forward") }
        }
    }

    fun sendBackward() {
        val single = _uiState.value.singleSelectedElement ?: return
        val page = _uiState.value.currentPage ?: return
        val active = page.activeElements.sortedBy { it.zIndex }
        val idx = active.indexOfFirst { it.id == single.id }
        if (idx > 0) {
            pushUndo()
            val prev = active[idx - 1]
            val swap1 = single.copyWith(zIndex = prev.zIndex, isModified = true)
            val swap2 = prev.copyWith(zIndex = single.zIndex, isModified = true)
            val updatedPage = page.withUpdatedElement(swap1).withUpdatedElement(swap2)
            val doc = _uiState.value.document ?: return
            _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage), statusMessage = "Sent backward") }
        }
    }

    fun bringToFront() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        var nextZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        var updatedPage = page
        for (elem in page.activeElements.filter { it.id in selectedIds }) {
            updatedPage = updatedPage.withUpdatedElement(elem.copyWith(zIndex = nextZ++, isModified = true))
        }
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage), statusMessage = "Brought to front") }
    }

    fun sendToBack() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val selectedList = page.activeElements.filter { it.id in selectedIds }
        val otherList = page.activeElements.filter { it.id !in selectedIds }
        val reordered = selectedList + otherList
        var updatedPage = page
        reordered.forEachIndexed { index, elem ->
            updatedPage = updatedPage.withUpdatedElement(elem.copyWith(zIndex = index, isModified = true))
        }
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage), statusMessage = "Sent to back") }
    }

    fun groupSelected() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.size < 2) {
            _uiState.update { it.copy(statusMessage = "Select 2 or more objects to group") }
            return
        }
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val group = ObjectGroup(name = "Group ${page.groups.size + 1}")
        var updatedPage = page.copy(groups = page.groups + group)
        for (id in selectedIds) {
            val elem = updatedPage.findElementById(id) ?: continue
            updatedPage = updatedPage.withUpdatedElement(elem.copyWith(groupId = group.id, isModified = true))
        }
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                statusMessage = "Grouped ${selectedIds.size} objects as ${group.name}"
            )
        }
    }

    fun ungroupSelected() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val affectedGroupIds = selectedIds.mapNotNull { page.findElementById(it)?.groupId }.toSet()
        if (affectedGroupIds.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "No grouped objects selected") }
            return
        }
        pushUndo()
        var updatedPage = page
        for (elem in page.activeElements) {
            if (elem.groupId in affectedGroupIds) {
                updatedPage = updatedPage.withUpdatedElement(elem.copyWith(groupId = null, isModified = true))
            }
        }
        updatedPage = updatedPage.copy(groups = updatedPage.groups.filterNot { it.id in affectedGroupIds })
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                statusMessage = "Ungrouped selection"
            )
        }
    }

    fun ungroupById(groupId: String) {
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        var updatedPage = page
        for (elem in page.activeElements) {
            if (elem.groupId == groupId) {
                updatedPage = updatedPage.withUpdatedElement(elem.copyWith(groupId = null, isModified = true))
            }
        }
        updatedPage = updatedPage.copy(groups = updatedPage.groups.filterNot { it.id == groupId })
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(document = doc.withUpdatedPage(updatedPage), statusMessage = "Group ungrouped")
        }
    }

    fun alignSelected(mode: AlignMode) {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val targets = page.activeElements.filter { it.id in selectedIds && !page.isEffectivelyLocked(it) }
        if (targets.isEmpty()) return

        pushUndo()
        val refLeft = if (targets.size == 1) 0f else targets.minOf { it.bounds.left }
        val refRight = if (targets.size == 1) page.widthPt else targets.maxOf { it.bounds.right }
        val refTop = if (targets.size == 1) 0f else targets.minOf { it.bounds.top }
        val refBottom = if (targets.size == 1) page.heightPt else targets.maxOf { it.bounds.bottom }
        val refCenterX = (refLeft + refRight) / 2f
        val refCenterY = (refTop + refBottom) / 2f

        var updatedPage = page
        for (elem in targets) {
            val b = elem.bounds
            val newBounds = when (mode) {
                AlignMode.LEFT -> PdfRect.fromLtwh(refLeft, b.top, b.width, b.height)
                AlignMode.CENTER_X -> PdfRect.fromLtwh(refCenterX - b.width / 2f, b.top, b.width, b.height)
                AlignMode.RIGHT -> PdfRect.fromLtwh(refRight - b.width, b.top, b.width, b.height)
                AlignMode.TOP -> PdfRect.fromLtwh(b.left, refTop, b.width, b.height)
                AlignMode.CENTER_Y -> PdfRect.fromLtwh(b.left, refCenterY - b.height / 2f, b.width, b.height)
                AlignMode.BOTTOM -> PdfRect.fromLtwh(b.left, refBottom - b.height, b.width, b.height)
            }
            updatedPage = updatedPage.withUpdatedElement(elem.copyWith(bounds = newBounds, isModified = true))
        }
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                statusMessage = "Aligned ${targets.size} object(s)"
            )
        }
    }

    fun distributeSelected(horizontal: Boolean) {
        val selectedIds = _uiState.value.selectedElementIds
        val page = _uiState.value.currentPage ?: return
        val targets = page.activeElements.filter { it.id in selectedIds && !page.isEffectivelyLocked(it) }
        if (targets.size < 3) {
            _uiState.update { it.copy(statusMessage = "Select 3 or more unlocked objects to distribute") }
            return
        }

        pushUndo()
        var updatedPage = page
        if (horizontal) {
            val sorted = targets.sortedBy { it.bounds.centerX }
            val minCx = sorted.first().bounds.centerX
            val maxCx = sorted.last().bounds.centerX
            val step = (maxCx - minCx) / (sorted.size - 1)
            sorted.forEachIndexed { idx, elem ->
                val targetLeft = (minCx + idx * step) - elem.bounds.width / 2f
                val nb = PdfRect.fromLtwh(targetLeft, elem.bounds.top, elem.bounds.width, elem.bounds.height)
                updatedPage = updatedPage.withUpdatedElement(elem.copyWith(bounds = nb, isModified = true))
            }
        } else {
            val sorted = targets.sortedBy { it.bounds.centerY }
            val minCy = sorted.first().bounds.centerY
            val maxCy = sorted.last().bounds.centerY
            val step = (maxCy - minCy) / (sorted.size - 1)
            sorted.forEachIndexed { idx, elem ->
                val targetTop = (minCy + idx * step) - elem.bounds.height / 2f
                val nb = PdfRect.fromLtwh(elem.bounds.left, targetTop, elem.bounds.width, elem.bounds.height)
                updatedPage = updatedPage.withUpdatedElement(elem.copyWith(bounds = nb, isModified = true))
            }
        }

        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                statusMessage = "Distributed ${targets.size} objects"
            )
        }
    }

    fun toggleLockSelected() {
        val single = _uiState.value.singleSelectedElement ?: return
        toggleElementLock(single.id)
    }

    // --- Layer Tree & Group Operations ---

    fun toggleElementVisibility(elementId: String) {
        val page = _uiState.value.currentPage ?: return
        val elem = page.findElementById(elementId) ?: return
        pushUndo()
        val updated = elem.copyWith(isVisible = !elem.isVisible, isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun toggleElementLock(elementId: String) {
        val page = _uiState.value.currentPage ?: return
        val elem = page.findElementById(elementId) ?: return
        pushUndo()
        val updated = elem.copyWith(isLocked = !elem.isLocked, isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
        _uiState.update {
            it.copy(statusMessage = if (updated.isLocked) "Object locked" else "Object unlocked")
        }
    }

    fun renameElement(elementId: String, newName: String) {
        val page = _uiState.value.currentPage ?: return
        val elem = page.findElementById(elementId) ?: return
        pushUndo()
        val updated = elem.copyWith(name = newName.trim(), isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    fun duplicateElementById(elementId: String) {
        val page = _uiState.value.currentPage ?: return
        val elem = page.findElementById(elementId) ?: return
        pushUndo()
        val maxZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val clone = cloneElementForPage(elem, page.pageIndex, maxZ, 14f, 14f)
        val updatedPage = page.withAddedElement(clone)
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = setOf(clone.id),
                statusMessage = "Duplicated layer"
            )
        }
    }

    fun deleteElementById(elementId: String) {
        val page = _uiState.value.currentPage ?: return
        val elem = page.findElementById(elementId) ?: return
        if (page.isEffectivelyLocked(elem)) {
            _uiState.update { it.copy(statusMessage = "Layer is locked. Unlock it to delete.") }
            return
        }
        pushUndo()
        val updatedPage = page.withDeletedElement(elementId)
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = it.selectedElementIds - elementId,
                statusMessage = "Deleted layer"
            )
        }
    }

    /**
     * Reorders an element within the page's z-order.
     * [toTopOrderIndex] is indexed in descending z-order (0 = top-most layer shown first in Layers panel).
     */
    fun reorderElementInPage(elementId: String, toTopOrderIndex: Int) {
        val page = _uiState.value.currentPage ?: return
        val topOrdered = page.activeElements.sortedByDescending { it.zIndex }.toMutableList()
        val fromIdx = topOrdered.indexOfFirst { it.id == elementId }
        if (fromIdx < 0) return
        val clampedTarget = toTopOrderIndex.coerceIn(0, topOrdered.lastIndex)
        if (fromIdx == clampedTarget) return

        pushUndo()
        val moved = topOrdered.removeAt(fromIdx)
        topOrdered.add(clampedTarget, moved)

        // Reassign zIndex monotonically from bottom (0) to top (lastIndex)
        var updatedPage = page
        val total = topOrdered.size
        topOrdered.forEachIndexed { visualIdx, elem ->
            val newZ = (total - 1) - visualIdx
            updatedPage = updatedPage.withUpdatedElement(elem.copyWith(zIndex = newZ, isModified = true))
        }
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage)) }
    }

    fun toggleGroupVisibility(groupId: String) {
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val updatedGroups = page.groups.map {
            if (it.id == groupId) it.copy(isVisible = !it.isVisible) else it
        }
        val updatedPage = page.copy(groups = updatedGroups)
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage)) }
    }

    fun toggleGroupLock(groupId: String) {
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val updatedGroups = page.groups.map {
            if (it.id == groupId) it.copy(isLocked = !it.isLocked) else it
        }
        val updatedPage = page.copy(groups = updatedGroups)
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage)) }
    }

    fun toggleGroupExpanded(groupId: String) {
        val page = _uiState.value.currentPage ?: return
        val updatedGroups = page.groups.map {
            if (it.id == groupId) it.copy(isExpanded = !it.isExpanded) else it
        }
        val updatedPage = page.copy(groups = updatedGroups)
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage)) }
    }

    fun renameGroup(groupId: String, newName: String) {
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val updatedGroups = page.groups.map {
            if (it.id == groupId) it.copy(name = newName.trim().ifBlank { it.name }) else it
        }
        val updatedPage = page.copy(groups = updatedGroups)
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage)) }
    }

    fun toggleNativeOcg(ocgName: String) {
        val page = _uiState.value.currentPage ?: return
        pushUndo()
        val updatedOcgs = page.nativeOcgLayers.map {
            if (it.name == ocgName) it.copy(visible = !it.visible) else it
        }
        val updatedPage = page.copy(nativeOcgLayers = updatedOcgs)
        val doc = _uiState.value.document ?: return
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage)) }
    }

    // --- Background Management ---

    fun toggleEditOriginalBackground() {
        _uiState.update {
            val next = !it.editOriginalBackground
            it.copy(
                editOriginalBackground = next,
                statusMessage = if (next) {
                    "Editing BOTH copy and Original background snapshot"
                } else {
                    "Editing working copy only (Original snapshot protected)"
                }
            )
        }
    }

    fun commitCurrentBackgroundAsOriginal(applyToAllPages: Boolean = false) {
        val doc = _uiState.value.document ?: return
        pushUndo()
        val commitPage: (PdfPageModel) -> PdfPageModel = { p ->
            val currentBg = p.backgroundConfig
            p.copy(
                originalBackgroundConfig = currentBg,
                pageBackgroundBitmap = if (currentBg.isRemoved) null else (currentBg.imageBitmap ?: p.pageBackgroundBitmap)
            )
        }
        val updatedDoc = if (applyToAllPages) {
            doc.copy(pages = doc.pages.map(commitPage), isModified = true)
        } else {
            val page = _uiState.value.currentPage ?: return
            doc.withUpdatedPage(commitPage(page))
        }
        _uiState.update {
            it.copy(
                document = updatedDoc,
                hasUnsavedChanges = true,
                statusMessage = if (applyToAllPages) "Committed active backgrounds as new Originals" else "Committed active background as new Original"
            )
        }
    }

    private fun applyBackgroundConfigUpdate(
        page: PdfPageModel,
        newBg: PageBackgroundConfig,
        alsoUpdateOriginal: Boolean = _uiState.value.editOriginalBackground
    ): PdfPageModel {
        return if (alsoUpdateOriginal) {
            page.copy(
                backgroundConfig = newBg,
                originalBackgroundConfig = newBg,
                pageBackgroundBitmap = if (newBg.isRemoved) null else (newBg.imageBitmap ?: page.pageBackgroundBitmap)
            )
        } else {
            page.copy(backgroundConfig = newBg)
        }
    }

    fun setPageBackgroundColor(colorArgb: Long?, applyToAllPages: Boolean = false) {
        val doc = _uiState.value.document ?: return
        val alsoOrig = _uiState.value.editOriginalBackground
        pushUndo()
        val applyColor: (PdfPageModel) -> PdfPageModel = { p ->
            val newBg = p.backgroundConfig.copy(
                colorArgb = colorArgb,
                isRemoved = false,
                isCustomBackground = !alsoOrig,
                label = if (colorArgb == null) "White Paper" else "Custom Paper Color"
            )
            applyBackgroundConfigUpdate(p, newBg, alsoOrig)
        }
        val updatedDoc = if (applyToAllPages) {
            doc.copy(pages = doc.pages.map(applyColor), isModified = true)
        } else {
            val page = _uiState.value.currentPage ?: return
            doc.withUpdatedPage(applyColor(page))
        }
        _uiState.update {
            it.copy(
                document = updatedDoc,
                statusMessage = buildString {
                    append(if (applyToAllPages) "Applied background color to all pages" else "Updated page background color")
                    if (alsoOrig) append(" + original snapshot")
                }
            )
        }
    }

    fun setPageBackgroundImage(uri: Uri, applyToAllPages: Boolean = false) {
        val alsoOrig = _uiState.value.editOriginalBackground
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                } ?: return@launch

                withContext(Dispatchers.Main) {
                    val doc = _uiState.value.document ?: return@withContext
                    pushUndo()
                    val applyImg: (PdfPageModel) -> PdfPageModel = { p ->
                        val newBg = p.backgroundConfig.copy(
                            imageBitmap = bitmap,
                            imageUri = uri,
                            isRemoved = false,
                            hasOriginalRasterBackground = alsoOrig || p.backgroundConfig.hasOriginalRasterBackground,
                            isCustomBackground = !alsoOrig,
                            label = if (alsoOrig) "Updated Original Background" else "Custom Background Image"
                        )
                        applyBackgroundConfigUpdate(p, newBg, alsoOrig)
                    }
                    val updatedDoc = if (applyToAllPages) {
                        doc.copy(pages = doc.pages.map(applyImg), isModified = true)
                    } else {
                        val page = _uiState.value.currentPage ?: return@withContext
                        doc.withUpdatedPage(applyImg(page))
                    }
                    _uiState.update {
                        it.copy(
                            document = updatedDoc,
                            statusMessage = buildString {
                                append(if (applyToAllPages) "Applied background image to all pages" else "Updated page background image")
                                if (alsoOrig) append(" + original snapshot")
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Failed to load background image: ${e.message}") }
                }
            }
        }
    }

    fun updatePageBackgroundTransform(
        opacity: Float? = null,
        cropRectNormalized: PdfRect? = null,
        offsetXPt: Float? = null,
        offsetYPt: Float? = null,
        scale: Float? = null,
        applyToAllPages: Boolean = false
    ) {
        val doc = _uiState.value.document ?: return
        val alsoOrig = _uiState.value.editOriginalBackground
        pushUndo()
        val transformPage: (PdfPageModel) -> PdfPageModel = { p ->
            val bg = p.backgroundConfig
            val newBg = bg.copy(
                opacity = (opacity ?: bg.opacity).coerceIn(0.05f, 1f),
                cropRectNormalized = cropRectNormalized ?: bg.cropRectNormalized,
                offsetXPt = offsetXPt ?: bg.offsetXPt,
                offsetYPt = offsetYPt ?: bg.offsetYPt,
                scale = (scale ?: bg.scale).coerceIn(0.25f, 3f),
                isCustomBackground = !alsoOrig
            )
            applyBackgroundConfigUpdate(p, newBg, alsoOrig)
        }
        val updatedDoc = if (applyToAllPages) {
            doc.copy(pages = doc.pages.map(transformPage), isModified = true)
        } else {
            val page = _uiState.value.currentPage ?: return
            doc.withUpdatedPage(transformPage(page))
        }
        _uiState.update { it.copy(document = updatedDoc) }
    }

    fun togglePageBackgroundLock() {
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        pushUndo()
        val updatedPage = page.copy(
            backgroundConfig = page.backgroundConfig.copy(isLocked = !page.backgroundConfig.isLocked)
        )
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                statusMessage = if (updatedPage.backgroundConfig.isLocked) "Background locked" else "Background unlocked"
            )
        }
    }

    fun removePageBackground(applyToAllPages: Boolean = false) {
        val doc = _uiState.value.document ?: return
        val alsoOrig = _uiState.value.editOriginalBackground
        pushUndo()
        val removeBg: (PdfPageModel) -> PdfPageModel = { p ->
            val newBg = p.backgroundConfig.copy(
                colorArgb = null,
                imageBitmap = null,
                imageUri = null,
                isRemoved = true,
                isCustomBackground = false,
                label = "Removed Background"
            )
            applyBackgroundConfigUpdate(p, newBg, alsoOrig)
        }
        val updatedDoc = if (applyToAllPages) {
            doc.copy(pages = doc.pages.map(removeBg), isModified = true)
        } else {
            val page = _uiState.value.currentPage ?: return
            doc.withUpdatedPage(removeBg(page))
        }
        _uiState.update {
            it.copy(
                document = updatedDoc,
                statusMessage = if (alsoOrig) "Removed copy & original background (content preserved)" else "Background removed (content preserved)"
            )
        }
    }

    fun restoreOriginalBackground(applyToAllPages: Boolean = false) {
        val doc = _uiState.value.document ?: return
        pushUndo()
        val updatedDoc = if (applyToAllPages) {
            doc.copy(
                pages = doc.pages.map { p -> p.copy(backgroundConfig = p.originalBackgroundConfig) },
                isModified = true
            )
        } else {
            val page = _uiState.value.currentPage ?: return
            doc.withUpdatedPage(page.copy(backgroundConfig = page.originalBackgroundConfig))
        }
        _uiState.update {
            it.copy(
                document = updatedDoc,
                backgroundComplexityWarning = null,
                statusMessage = "Restored original PDF background"
            )
        }
    }

    // --- Text Consolidation & Flattened OCR / Inpainting ---

    fun consolidateSelectedText() {
        val single = _uiState.value.singleSelectedElement as? PdfTextElement ?: return
        val page = _uiState.value.currentPage ?: return
        val related = TextConsolidationEngine.findRelatedFragments(single, page.elements)
        if (related.size <= 1) {
            _uiState.update { it.copy(statusMessage = "No adjacent fragments found to consolidate") }
            return
        }

        pushUndo()
        val consolidated = TextConsolidationEngine.consolidate(related)

        var updatedPage = page
        for (rel in related) {
            updatedPage = updatedPage.withDeletedElement(rel.id)
        }
        updatedPage = updatedPage.withAddedElement(consolidated)

        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = setOf(consolidated.id),
                statusMessage = "Consolidated ${related.size} text fragments into 1 block"
            )
        }
    }

    fun runOcrOnScannedPage() {
        val page = _uiState.value.currentPage ?: return
        val isolateBg = _uiState.value.isolateLayersOnExtract
        val alsoOrig = _uiState.value.editOriginalBackground
        _uiState.update {
            it.copy(
                ocrInProgress = true,
                statusMessage = "Extracting layers & isolating background with OCR..."
            )
        }

        ocrJob?.cancel()
        ocrJob = viewModelScope.launch(Dispatchers.Default) {
            val result = FlattenedReconstructionEngine.reconstructPage(page)
            val extractedElements: List<PdfElement> = result.shapeElements + result.textElements

            val srcBg = currentRasterBackground(page)
            var isolatedBgBitmap = srcBg
            var isolatedBgCleaned = false
            if (isolateBg && srcBg != null && extractedElements.isNotEmpty()) {
                val eraseMask = JsonSceneReconstructor.buildEraseMaskForElements(
                    elements = extractedElements,
                    pageWidthPt = page.widthPt,
                    pageHeightPt = page.heightPt,
                    bitmapWidthPx = srcBg.width,
                    bitmapHeightPx = srcBg.height
                )
                if (eraseMask != null) {
                    val inpainted = BackgroundInpaintingEngine.inpaintWithMask(srcBg, eraseMask, dilatePx = 3)
                    eraseMask.recycle()
                    isolatedBgBitmap = inpainted.cleanedBitmap
                    isolatedBgCleaned = true
                }
            }

            val allPageElements = page.activeElements + extractedElements
            val sceneDoc = JsonSceneReconstructor.fromPageElements(
                page = page,
                elements = allPageElements,
                sourceBitmap = isolatedBgBitmap ?: srcBg
            )
            val sceneJsonString = JsonSceneReconstructor.serializeToJson(sceneDoc, pretty = true)

            withContext(Dispatchers.Main) {
                pushUndo()
                var updatedPage = page.copy(
                    isScannedPage = false,
                    backgroundComplexity = result.backgroundComplexity,
                    sceneJson = sceneJsonString
                )
                if (isolatedBgCleaned && isolatedBgBitmap != null) {
                    val newBg = updatedPage.backgroundConfig.copy(
                        imageBitmap = isolatedBgBitmap,
                        isRemoved = false,
                        isCustomBackground = !alsoOrig,
                        label = if (alsoOrig) "Isolated Original Background" else "Isolated Layer Background"
                    )
                    updatedPage = applyBackgroundConfigUpdate(updatedPage, newBg, alsoOrig)
                }
                for (elem in extractedElements) {
                    updatedPage = updatedPage.withAddedElement(elem)
                }

                val doc = _uiState.value.document ?: return@withContext
                val modeNote = if (result.usedMlKit) "ML Kit OCR" else "Region Analyzer"
                val isoNote = if (isolatedBgCleaned) " (isolated from background)" else ""
                _uiState.update {
                    it.copy(
                        document = doc.withUpdatedPage(updatedPage),
                        ocrInProgress = false,
                        isScannedPage = false,
                        backgroundComplexityWarning = result.warningMessage,
                        statusMessage = "$modeNote: ${result.textElements.size} text + ${result.shapeElements.size} border layers$isoNote"
                    )
                }
            }
        }
    }

    fun cleanBackgroundBehindSelectedText() {
        val page = _uiState.value.currentPage ?: return
        val selectedText = _uiState.value.singleSelectedElement as? PdfTextElement ?: return
        val sourceBitmap = page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap
        if (sourceBitmap == null) {
            _uiState.update { it.copy(statusMessage = "No raster background behind selected text to clean") }
            return
        }
        val alsoOrig = _uiState.value.editOriginalBackground

        viewModelScope.launch(Dispatchers.Default) {
            val inpaint = BackgroundInpaintingEngine.inpaintRegion(
                sourceBitmap = sourceBitmap,
                regionPdfRect = selectedText.bounds,
                pageWidthPt = page.widthPt,
                pageHeightPt = page.heightPt
            )
            withContext(Dispatchers.Main) {
                val doc = _uiState.value.document ?: return@withContext
                val latestPage = _uiState.value.currentPage ?: page
                pushUndo()
                val newBg = latestPage.backgroundConfig.copy(
                    imageBitmap = inpaint.cleanedBitmap,
                    isRemoved = false,
                    isCustomBackground = !alsoOrig,
                    label = if (alsoOrig) "Inpainted Original Background" else "Inpainted Scanned Background"
                )
                val updatedPage = applyBackgroundConfigUpdate(
                    page = latestPage.copy(backgroundComplexity = inpaint.complexity),
                    newBg = newBg,
                    alsoUpdateOriginal = alsoOrig
                )
                _uiState.update {
                    it.copy(
                        document = doc.withUpdatedPage(updatedPage),
                        backgroundComplexityWarning = inpaint.warningMessage,
                        statusMessage = inpaint.warningMessage ?: if (alsoOrig) {
                            "Cleaned copy & original background behind text"
                        } else {
                            "Cleaned background behind selected text (original preserved)"
                        }
                    )
                }
            }
        }
    }

    fun exportDocument() {
        val doc = _uiState.value.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val exportDir = File(context.cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()
                val cleanTitle = doc.title.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outFile = File(exportDir, "${cleanTitle}_edited_${System.currentTimeMillis()}.pdf")
                PdfExporter.export(context, doc, outFile).getOrThrow()

                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            exportSuccessFile = outFile,
                            showExportDialog = true,
                            statusMessage = "Exported genuine PDF: ${outFile.name}"
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Export failed: ${e.message}") }
                }
            }
        }
    }

    fun dismissExportDialog() {
        _uiState.update { it.copy(showExportDialog = false) }
    }

    fun setCanvasScale(scale: Float) {
        _uiState.update {
            it.copy(
                canvasScale = scale.coerceIn(ViewportTransform.MIN_ZOOM_SCALE, ViewportTransform.MAX_ZOOM_SCALE),
                fitMode = ViewportFitMode.CUSTOM
            )
        }
    }

    fun setCanvasPan(pan: Offset) {
        _uiState.update { it.copy(canvasPanOffset = pan) }
    }

    fun updateViewportTransform(scale: Float, pan: Offset, isUserGesture: Boolean = true) {
        _uiState.update {
            it.copy(
                canvasScale = scale.coerceIn(ViewportTransform.MIN_ZOOM_SCALE, ViewportTransform.MAX_ZOOM_SCALE),
                canvasPanOffset = pan,
                fitMode = if (isUserGesture) ViewportFitMode.CUSTOM else it.fitMode
            )
        }
    }

    fun setActivePanelTab(tab: StudioPanelTab) {
        _uiState.update {
            val nextTab = if (it.activePanelTab == tab) StudioPanelTab.NONE else tab
            it.copy(
                activePanelTab = nextTab,
                showPropertiesPanel = nextTab == StudioPanelTab.PROPERTIES,
                isReaderMode = if (nextTab != StudioPanelTab.NONE) false else it.isReaderMode
            )
        }
    }

    fun togglePropertiesPanel() {
        setActivePanelTab(StudioPanelTab.PROPERTIES)
    }

    fun togglePageDrawer() {
        _uiState.update { it.copy(showPageDrawer = !it.showPageDrawer) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    // --- Professional AI Reconstruction & Magic Studio Workflows ---

    fun setMagicToolMode(mode: MagicToolMode) {
        _uiState.update {
            it.copy(
                magicToolMode = mode,
                isReaderMode = if (mode != MagicToolMode.NONE) false else it.isReaderMode,
                statusMessage = when (mode) {
                    MagicToolMode.NONE -> null
                    MagicToolMode.MAGIC_SELECT -> "Magic Select active — tap an object on the page"
                    MagicToolMode.MAGIC_GRAB -> "Magic Grab active — tap an object to lift & restore background"
                    MagicToolMode.MAGIC_ERASER -> "Magic Eraser active — tap a region to erase & reconstruct"
                    MagicToolMode.MAGIC_MASK_BRUSH -> "Mask Brush active — paint to refine selection mask"
                    MagicToolMode.RECT_SELECT -> "Rect Select active — drag a box around objects"
                    MagicToolMode.FREEHAND_LASSO -> "Lasso active — drag around objects to select"
                    MagicToolMode.POLYGON_LASSO -> "Polygon Lasso active — tap vertices to enclose objects"
                    MagicToolMode.SELECTION_BRUSH -> "Selection Brush active — paint over area to select"
                    MagicToolMode.CLONE_BRUSH -> "Clone Brush active — tap source then paint to duplicate"
                    MagicToolMode.EYEDROPPER -> "Eyedropper active — tap anywhere on page to pick color"
                    MagicToolMode.FREEHAND_DRAW -> "Freehand Draw active — draw vector ink strokes"
                    MagicToolMode.SIGNATURE_DRAW -> "Signature Draw active — sketch your signature"
                    MagicToolMode.MEASURE_RULER -> "Measurement Ruler active — tap two points on the page"
                }
            )
        }
    }

    fun toggleGrid() {
        _uiState.update {
            val next = !it.showGrid
            it.copy(
                showGrid = next,
                snapToGrid = if (next) true else it.snapToGrid,
                statusMessage = if (next) "Canvas grid enabled" else "Canvas grid hidden"
            )
        }
    }

    fun toggleRulers() {
        _uiState.update {
            val next = !it.showRulers
            it.copy(showRulers = next, statusMessage = if (next) "Rulers shown (pt)" else "Rulers hidden")
        }
    }

    fun toggleSnapToGrid() {
        _uiState.update {
            val next = !it.snapToGrid
            it.copy(snapToGrid = next, statusMessage = if (next) "Snap to grid ON (12 pt)" else "Snap to grid OFF")
        }
    }

    fun cancelAiProcessing() {
        activeAiJob?.cancel()
        activeAiJob = null
        OnnxModelManager.releaseActiveSession()
        _uiState.update {
            it.copy(
                orchestratorState = it.orchestratorState.copy(isRunning = false, currentStage = "Cancelled", progress = 0f),
                statusMessage = "AI processing cancelled"
            )
        }
    }

    private fun currentRasterBackground(page: PdfPageModel) =
        page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap

    fun runMagicDetect() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster imagery on this page. Native objects are already editable.") }
            return
        }
        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            val result = aiOrchestrator.runMagicDetect(page, source)
            if (result.cancelled) return@launch
            applyOrchestrationResult(page, result, "Magic Detect")
        }
    }

    fun runMagicText() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster imagery on this page for OCR text reconstruction.") }
            return
        }
        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            val result = aiOrchestrator.runPipeline(
                page = page,
                sourceBitmap = source,
                capabilities = listOf(
                    AgentCapability.OCR,
                    AgentCapability.LAYOUT_RECONSTRUCTION,
                    AgentCapability.QUALITY_ASSURANCE
                )
            )
            if (result.cancelled) return@launch
            applyOrchestrationResult(page, result, "Magic Text")
        }
    }

    fun runMagicSeparation() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster imagery on this page to separate.") }
            return
        }
        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            val result = aiOrchestrator.runPipeline(
                page = page,
                sourceBitmap = source,
                capabilities = listOf(
                    AgentCapability.OBJECT_SEGMENTATION,
                    AgentCapability.OBJECT_CLASSIFICATION,
                    AgentCapability.QUALITY_ASSURANCE
                )
            )
            if (result.cancelled) return@launch
            applyOrchestrationResult(page, result, "Magic Separation")
        }
    }

    fun runMagicBackground() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster imagery on this page to reconstruct background.") }
            return
        }
        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            val result = aiOrchestrator.runMagicBackground(page, source)
            if (result.cancelled) return@launch
            applyOrchestrationResult(page, result, "Magic Background")
        }
    }

    fun runRemovePersonBackground() {
        runRemoveBackgroundOnSelectedOrPage(targetColorArgb = null)
    }

    fun runRemoveBackgroundOnSelectedOrPage(targetColorArgb: Long? = null) {
        val page = _uiState.value.currentPage ?: return
        val singleSelected = _uiState.value.singleSelectedElement
        val selectedImage = singleSelected as? PdfImageElement

        val (sourceBmp: Bitmap, isElement: Boolean, elemBounds: PdfRect) = if (selectedImage?.bitmap != null) {
            Triple(selectedImage.bitmap!!, true, selectedImage.bounds)
        } else {
            val bg = currentRasterBackground(page)
            if (bg == null) {
                _uiState.update { it.copy(statusMessage = "Select an image or open a page with a photo to remove background.") }
                return
            }
            Triple(bg, false, PdfRect(0f, 0f, page.widthPt, page.heightPt))
        }

        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            _uiState.update { it.copy(statusMessage = "Precision background removal in progress (zero edge fringes)...") }
            val seg = ObjectSegmentationEngine.segmentPersonOrPortraitSubject(sourceBmp, elemBounds.width, elemBounds.height)
                ?: ObjectSegmentationEngine.segmentAtPoint(sourceBmp, elemBounds.width / 2f, elemBounds.height / 2f, elemBounds.width, elemBounds.height, page.pageIndex)

            if (seg != null) {
                withContext(Dispatchers.Main) {
                    pushUndo()
                    val cutout = if (targetColorArgb != null) {
                        val solid = Bitmap.createBitmap(seg.extractedTransparentBitmap.width, seg.extractedTransparentBitmap.height, Bitmap.Config.ARGB_8888)
                        solid.eraseColor(targetColorArgb.toInt())
                        val c = android.graphics.Canvas(solid)
                        c.drawBitmap(seg.extractedTransparentBitmap, 0f, 0f, null)
                        solid
                    } else {
                        seg.extractedTransparentBitmap
                    }

                    if (isElement && selectedImage != null) {
                        val updatedImg = selectedImage.copy(
                            bitmap = cutout,
                            alphaMaskBitmap = if (targetColorArgb == null) seg.alphaMaskFullRes else null,
                            isModified = true
                        )
                        updateElementInCurrentPage(updatedImg, pushToUndo = false)
                        _uiState.update {
                            it.copy(
                                statusMessage = "Background removed! Choose color below or export transparent PNG.",
                                lastRemovedBgColorArgb = targetColorArgb,
                                pendingAiPreviewTitle = "Background Removed (${if (targetColorArgb == null) "Transparent PNG" else "Color Fill"})"
                            )
                        }
                    } else {
                        val maxZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
                        val imgElem = PdfImageElement(
                            pageIndex = page.pageIndex,
                            bounds = seg.boundingBoxPdf,
                            zIndex = maxZ,
                            isModified = true,
                            name = "Isolated Subject",
                            origin = ElementOrigin.AI_SEGMENTED,
                            bitmap = cutout,
                            alphaMaskBitmap = if (targetColorArgb == null) seg.alphaMaskFullRes else null
                        )
                        val cleanedBgBmp = BackgroundInpaintingEngine.inpaintWithMask(sourceBmp, seg.alphaMaskFullRes, 2).cleanedBitmap
                        val newBg = page.backgroundConfig.copy(
                            isTransparent = true,
                            imageBitmap = cleanedBgBmp,
                            isRemoved = false,
                            label = "Removed Background"
                        )
                        val updatedPage = page.withAddedElement(imgElem).let { p ->
                            applyBackgroundConfigUpdate(p, newBg, _uiState.value.editOriginalBackground)
                        }
                        val doc = _uiState.value.document ?: return@withContext
                        val updatedDoc = doc.withUpdatedPage(updatedPage)
                        _uiState.update {
                            it.copy(
                                document = updatedDoc,
                                selectedElementIds = setOf(imgElem.id),
                                statusMessage = "Subject isolated! Choose background color or export PNG.",
                                lastRemovedBgColorArgb = targetColorArgb,
                                pendingAiPreviewTitle = "Background Removed (Subject Lifted)"
                            )
                        }
                    }
                }
            } else {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Could not clearly isolate subject. Try Magic Select or refine with Mask Brush.") }
                }
            }
        }
    }

    fun changeRemovedBackgroundColor(newColorArgb: Long?) {
        val selectedImage = _uiState.value.singleSelectedElement as? PdfImageElement
        val mask = selectedImage?.alphaMaskBitmap
        val raw = selectedImage?.bitmap
        if (selectedImage == null || mask == null || raw == null) {
            runRemoveBackgroundOnSelectedOrPage(newColorArgb)
            return
        }

        pushUndo()
        val cutout = ObjectSegmentationEngine.extractMaskedCutout(raw, mask, 0, 0, raw.width, raw.height)
        val finalBmp = if (newColorArgb != null) {
            val solid = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
            solid.eraseColor(newColorArgb.toInt())
            val c = android.graphics.Canvas(solid)
            c.drawBitmap(cutout, 0f, 0f, null)
            solid
        } else {
            cutout
        }
        val updated = selectedImage.copy(bitmap = finalBmp, isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
        _uiState.update {
            it.copy(
                lastRemovedBgColorArgb = newColorArgb,
                statusMessage = if (newColorArgb == null) "Set background to Transparent PNG" else "Updated background color"
            )
        }
    }

    fun sampleColorAtPdfPoint(pageIndex: Int, pdfX: Float, pdfY: Float): Long {
        val page = _uiState.value.document?.getPage(pageIndex) ?: return 0xFF000000L
        val bmp = currentRasterBackground(page)
        val sampledArgb = if (bmp != null) {
            val sx = bmp.width.toFloat() / page.widthPt.coerceAtLeast(1f)
            val sy = bmp.height.toFloat() / page.heightPt.coerceAtLeast(1f)
            val px = (pdfX * sx).roundToInt().coerceIn(0, bmp.width - 1)
            val py = (pdfY * sy).roundToInt().coerceIn(0, bmp.height - 1)
            bmp.getPixel(px, py).toLong() and 0xFFFFFFFFL
        } else {
            0xFF0F172AL
        }
        _uiState.update {
            it.copy(
                lastSampledColorArgb = sampledArgb,
                statusMessage = "Sampled Color: #${sampledArgb.toString(16).uppercase().takeLast(6)}"
            )
        }
        return sampledArgb
    }

    fun setCloneSourcePoint(xPt: Float, yPt: Float) {
        _uiState.update {
            it.copy(
                cloneSourcePointPdf = xPt to yPt,
                statusMessage = "Clone Source Anchor set at (${xPt.toInt()}, ${yPt.toInt()}) pt. Now paint target area."
            )
        }
    }

    fun handleCloneStampStroke(pageIndex: Int, targetPdfX: Float, targetPdfY: Float) {
        val doc = _uiState.value.document ?: return
        val page = doc.getPage(pageIndex) ?: return
        val srcAnchor = _uiState.value.cloneSourcePointPdf ?: return
        val baseBmp = currentRasterBackground(page) ?: return
        val mutable = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
        val stroke = com.example.ai.CloneBrushEngine.applyCloneStamp(
            canvasBitmap = mutable,
            sourceBitmap = baseBmp,
            sourcePdfX = srcAnchor.first,
            sourcePdfY = srcAnchor.second,
            targetPdfX = targetPdfX,
            targetPdfY = targetPdfY,
            pageWidthPt = page.widthPt,
            pageHeightPt = page.heightPt,
            config = _uiState.value.cloneBrushConfig
        )
        if (stroke != null) {
            pushUndo()
            val newBg = page.backgroundConfig.copy(imageBitmap = mutable, isRemoved = false, label = "Clone Stamp Edit")
            val updatedPage = applyBackgroundConfigUpdate(page, newBg, _uiState.value.editOriginalBackground)
            _uiState.update {
                it.copy(
                    document = doc.withUpdatedPage(updatedPage),
                    hasUnsavedChanges = true
                )
            }
        }
    }

    fun acceptAiPreview() {
        _uiState.update { it.copy(pendingAiPreviewTitle = null, statusMessage = "AI changes accepted.") }
    }

    fun rejectAiPreview() {
        undo()
        _uiState.update { it.copy(pendingAiPreviewTitle = null, statusMessage = "AI changes reverted.") }
    }

    fun handleMagicPointTap(pageIndex: Int, pdfX: Float, pdfY: Float) {
        val doc = _uiState.value.document ?: return
        val page = doc.getPage(pageIndex) ?: return
        val source = currentRasterBackground(page) ?: run {
            _uiState.update { it.copy(statusMessage = "Tap target has no raster background layer.") }
            return
        }
        val mode = _uiState.value.magicToolMode
        if (mode == MagicToolMode.NONE || mode == MagicToolMode.MEASURE_RULER) return

        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            val result = when (mode) {
                MagicToolMode.MAGIC_SELECT -> aiOrchestrator.runMagicGrab(
                    page = page,
                    sourceBitmap = source,
                    pointPdf = pdfX to pdfY,
                    inpaintBackground = false
                )
                MagicToolMode.MAGIC_GRAB -> aiOrchestrator.runMagicGrab(
                    page = page,
                    sourceBitmap = source,
                    pointPdf = pdfX to pdfY,
                    inpaintBackground = true
                )
                MagicToolMode.MAGIC_ERASER -> {
                    val box = PdfRect.fromLtwh(
                        (pdfX - 28f).coerceAtLeast(0f),
                        (pdfY - 20f).coerceAtLeast(0f),
                        56f.coerceAtMost(page.widthPt),
                        40f.coerceAtMost(page.heightPt)
                    )
                    aiOrchestrator.runMagicEraser(page = page, sourceBitmap = source, boxPdf = box)
                }
                else -> return@launch
            }
            if (result.cancelled) return@launch
            val label = when (mode) {
                MagicToolMode.MAGIC_SELECT -> "Magic Select"
                MagicToolMode.MAGIC_GRAB -> "Magic Grab"
                MagicToolMode.MAGIC_ERASER -> "Magic Eraser"
                else -> "Magic Tool"
            }
            applyOrchestrationResult(page, result, label)
        }
    }

    fun handleMaskBrushStroke(pageIndex: Int, pdfX: Float, pdfY: Float) {
        val doc = _uiState.value.document ?: return
        val page = doc.getPage(pageIndex) ?: return
        val selected = _uiState.value.singleSelectedElement as? PdfImageElement ?: return
        val bmp = selected.bitmap ?: return
        if (page.isEffectivelyLocked(selected)) return

        val relX = ((pdfX - selected.bounds.left) / selected.bounds.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val relY = ((pdfY - selected.bounds.top) / selected.bounds.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val maskBase = selected.alphaMaskBitmap ?: android.graphics.Bitmap.createBitmap(
            bmp.width,
            bmp.height,
            android.graphics.Bitmap.Config.ARGB_8888
        ).also { empty ->
            android.graphics.Canvas(empty).drawColor(android.graphics.Color.WHITE)
        }
        val radiusPx = (minOf(bmp.width, bmp.height) * 0.08f).coerceIn(4f, 40f)
        val refinedMask = ObjectSegmentationEngine.applyMaskBrushStroke(
            existingMask = maskBase,
            centerX = relX * bmp.width,
            centerY = relY * bmp.height,
            radiusPx = radiusPx,
            addToMask = false
        )
        val updated = selected.copy(
            alphaMaskBitmap = refinedMask,
            isModified = true,
            editingStatus = EditingStatus.AI_RECONSTRUCTED
        )
        updateElementInCurrentPage(updated, pushToUndo = false)
    }

    private suspend fun applyOrchestrationResult(
        page: PdfPageModel,
        result: com.example.ai.OrchestrationResult,
        actionLabel: String
    ) {
        val isolateBg = _uiState.value.isolateLayersOnExtract
        val alsoOrig = _uiState.value.editOriginalBackground
        val mappedElements = mutableListOf<PdfElement>()
        var nextZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        for (obj in result.unifiedObjects) {
            mapReconstructedObjectToElement(obj, page.pageIndex, nextZ++)?.let { mappedElements.add(it) }
        }

        // If pipeline didn't already synthesize a clean background, isolate extracted elements out of raster background
        var cleanedBg = result.reconstructedBackground
        var autoIsolatedBg = false
        val srcBg = currentRasterBackground(page)
        if (cleanedBg == null && isolateBg && srcBg != null && mappedElements.isNotEmpty()) {
            val mask = JsonSceneReconstructor.buildEraseMaskForElements(
                elements = mappedElements,
                pageWidthPt = page.widthPt,
                pageHeightPt = page.heightPt,
                bitmapWidthPx = srcBg.width,
                bitmapHeightPx = srcBg.height
            )
            if (mask != null) {
                cleanedBg = BackgroundInpaintingEngine.inpaintWithMask(srcBg, mask, dilatePx = 3).cleanedBitmap
                mask.recycle()
                autoIsolatedBg = true
            }
        }

        val combinedElements = page.activeElements + mappedElements
        val sceneJson = JsonSceneReconstructor.serializeToJson(
            JsonSceneReconstructor.fromPageElements(
                page = page,
                elements = combinedElements,
                sourceBitmap = cleanedBg ?: srcBg
            ),
            pretty = true
        )

        withContext(Dispatchers.Main) {
            val doc = _uiState.value.document ?: return@withContext
            val latestPage = doc.getPage(page.pageIndex) ?: page
            pushUndo()

            var updatedPage = latestPage.copy(sceneJson = sceneJson, isScannedPage = false)
            cleanedBg?.let { bgBmp ->
                val newBg = updatedPage.backgroundConfig.copy(
                    imageBitmap = bgBmp,
                    isRemoved = false,
                    isCustomBackground = !alsoOrig,
                    label = if (alsoOrig) "Isolated Original Background" else "AI Reconstructed Background"
                )
                updatedPage = applyBackgroundConfigUpdate(updatedPage, newBg, alsoOrig)
            }

            for (mapped in mappedElements) {
                updatedPage = updatedPage.withAddedElement(mapped)
            }
            val createdIds = mappedElements.map { it.id }

            val status = buildString {
                append("$actionLabel: ")
                if (createdIds.isNotEmpty()) append("${createdIds.size} object(s)")
                if (cleanedBg != null) {
                    if (createdIds.isNotEmpty()) append(" + ")
                    append(if (autoIsolatedBg) "isolated from background" else "background restored")
                }
                if (createdIds.isEmpty() && cleanedBg == null) {
                    append(result.warnings.firstOrNull() ?: "No distinct objects found")
                }
            }

            _uiState.update {
                it.copy(
                    document = doc.withUpdatedPage(updatedPage),
                    currentPageIndex = latestPage.pageIndex,
                    isScannedPage = false,
                    selectedElementIds = if (createdIds.isNotEmpty()) setOf(createdIds.first()) else it.selectedElementIds,
                    selectedTableCell = if (mappedElements.firstOrNull() is PdfTableElement) (0 to 0) else null,
                    lastQaReport = result.qaReport ?: it.lastQaReport,
                    lastVisualDiffReport = result.qaReport?.visualDiffReport ?: it.lastVisualDiffReport,
                    backgroundComplexityWarning = result.warnings.firstOrNull(),
                    statusMessage = status
                )
            }
        }
    }

    private fun mapReconstructedObjectToElement(
        obj: ReconstructedObject,
        pageIndex: Int,
        zIndex: Int
    ): PdfElement? {
        return when {
            obj.tableElement != null -> obj.tableElement.copy(
                id = obj.id,
                pageIndex = pageIndex,
                bounds = obj.reconstructedCoords,
                zIndex = zIndex,
                isModified = true,
                name = obj.label.ifBlank { obj.tableElement.name },
                confidenceScore = obj.confidenceScore,
                sourceRef = obj.originalSourceRef,
                categoryOverride = obj.category,
                editingStatus = obj.editingStatus
            )
            obj.textContent != null -> PdfTextElement(
                id = obj.id,
                pageIndex = pageIndex,
                bounds = obj.reconstructedCoords,
                zIndex = zIndex,
                isModified = true,
                name = obj.label.ifBlank { "OCR Text" },
                origin = obj.origin,
                confidenceScore = obj.confidenceScore,
                ocrConfidence = obj.confidenceScore,
                sourceRef = obj.originalSourceRef,
                originalRecoveryRef = obj.recoveryInfo.recoverableOriginalElementId,
                categoryOverride = obj.category,
                editingStatus = obj.editingStatus,
                text = obj.textContent,
                originalText = obj.textContent,
                fontFamily = obj.estimatedFontFamily ?: "Sans-Serif",
                fontSizePt = obj.estimatedFontSizePt ?: (obj.reconstructedCoords.height * 0.72f).coerceIn(7f, 48f),
                isBold = obj.isBold ?: false,
                isItalic = obj.isItalic ?: false,
                colorArgb = obj.textColorArgb ?: 0xFF0F172AL,
                alignment = obj.textAlignment ?: TextAlignment.LEFT
            )
            obj.shapeElement != null -> obj.shapeElement.copy(
                id = obj.id,
                pageIndex = pageIndex,
                bounds = obj.reconstructedCoords,
                zIndex = zIndex,
                isModified = true,
                name = obj.label.ifBlank { "Vector Shape" },
                origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                confidenceScore = obj.confidenceScore,
                sourceRef = obj.originalSourceRef,
                categoryOverride = obj.category,
                editingStatus = obj.editingStatus
            )
            obj.extractedBitmap != null -> PdfImageElement(
                id = obj.id,
                pageIndex = pageIndex,
                bounds = obj.reconstructedCoords,
                zIndex = zIndex,
                isModified = true,
                name = obj.label.ifBlank { "Segmented Object" },
                origin = obj.origin,
                originalResourceName = obj.label.ifBlank { "Segmented Object" },
                bitmap = obj.extractedBitmap,
                alphaMaskBitmap = obj.alphaMask,
                confidenceScore = obj.confidenceScore,
                sourceRef = obj.originalSourceRef,
                originalRecoveryRef = obj.recoveryInfo.recoverableOriginalElementId,
                categoryOverride = obj.category,
                editingStatus = obj.editingStatus,
                fitMode = ImageFitMode.FIT_CENTER
            )
            else -> null
        }
    }

    fun reclassifySelectedElement(category: LayerCategory) {
        val single = _uiState.value.singleSelectedElement ?: return
        pushUndo()
        val updated = single.copyWith(categoryOverride = category, isModified = true)
        updateElementInCurrentPage(updated, pushToUndo = false)
        _uiState.update { it.copy(statusMessage = "Reclassified as ${category.displayName}") }
    }

    fun restoreDeletedElement(elementId: String) {
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        pushUndo()
        val updatedPage = page.withRestoredElement(elementId)
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = setOf(elementId),
                statusMessage = "Restored deleted object"
            )
        }
    }

    fun restoreLatestDeletedOrOriginal() {
        val page = _uiState.value.currentPage ?: return
        val deleted = page.deletedElements.firstOrNull()
        if (deleted != null) {
            restoreDeletedElement(deleted.id)
        } else {
            restoreOriginalBackground(applyToAllPages = false)
        }
    }

    fun exportSelectedAsTransparentPng() {
        val img = _uiState.value.singleSelectedElement as? PdfImageElement ?: return
        val bmp = img.bitmap ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val outDir = File(context.cacheDir, "extracted_pngs").apply { mkdirs() }
                val safeName = img.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outFile = File(outDir, "${safeName}_${System.currentTimeMillis()}.png")
                val bytes = ObjectSegmentationEngine.encodeTransparentPng(bmp, img.alphaMaskBitmap)
                FileOutputStream(outFile).use { it.write(bytes) }
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Saved transparent PNG: ${outFile.name}") }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "PNG export failed: ${e.message}") }
                }
            }
        }
    }

    fun saveSelectedToAssetLibrary(kind: String) {
        val img = _uiState.value.singleSelectedElement as? PdfImageElement ?: return
        val bmp = img.bitmap ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val finalBmp = if (img.alphaMaskBitmap != null &&
                    img.alphaMaskBitmap.width == bmp.width &&
                    img.alphaMaskBitmap.height == bmp.height
                ) {
                    ObjectSegmentationEngine.applyAlphaMask(bmp, img.alphaMaskBitmap)
                } else bmp
                val entry = PdfToolsEngine.saveReusableAsset(context, img.displayName, kind, finalBmp)
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Added '${entry.name}' to $kind library") }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Library save failed: ${e.message}") }
                }
            }
        }
    }

    // --- Export Options & Validation ---

    fun showExportOptionsDialog(show: Boolean) {
        _uiState.update { it.copy(showExportOptionsDialog = show) }
    }

    fun exportDocumentWithOptions(mode: PdfExportMode, jpegQuality: Float, flattenDpi: Float) {
        val doc = _uiState.value.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val cleanTitle = doc.title.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outFile = File(exportDir, "${cleanTitle}_${mode.name.lowercase()}_${System.currentTimeMillis()}.pdf")
                val options = ExportOptions(
                    mode = mode,
                    jpegQuality = jpegQuality,
                    flattenDpi = flattenDpi,
                    preserveOriginalStreams = mode != PdfExportMode.FLATTENED_FINAL,
                    preserveMetadata = true,
                    customFontsDir = File(context.filesDir, "custom_fonts")
                )
                PdfExporter.exportWithOptions(context, doc, outFile, options).getOrThrow()
                val validation = PdfExporter.validateExport(doc, outFile, mode)
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            lastExportValidation = validation,
                            exportSuccessFile = outFile,
                            showExportOptionsDialog = false,
                            showExportDialog = true,
                            statusMessage = "Exported (${mode.displayName}) — ${validation.warnings.size} warning(s)"
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Export failed: ${e.message}") }
                }
            }
        }
    }

    // --- Search & Find/Replace ---

    fun showSearchDialog(show: Boolean) {
        _uiState.update { it.copy(showSearchDialog = show, searchHits = if (!show) emptyList() else it.searchHits) }
    }

    fun searchDocument(query: String, caseSensitive: Boolean) {
        val doc = _uiState.value.document ?: return
        val hits = PdfToolsEngine.search(doc, query, caseSensitive)
        _uiState.update { it.copy(searchHits = hits) }
    }

    fun replaceAllMatches(find: String, replaceWith: String, caseSensitive: Boolean) {
        val doc = _uiState.value.document ?: return
        pushUndo()
        val (updatedDoc, count) = PdfToolsEngine.findAndReplace(doc, find, replaceWith, caseSensitive)
        _uiState.update {
            it.copy(
                document = updatedDoc,
                searchHits = PdfToolsEngine.search(updatedDoc, find, caseSensitive),
                statusMessage = if (count > 0) "Replaced $count occurrence(s)" else "No matches found"
            )
        }
    }

    fun jumpToSearchHit(hit: PdfSearchHit) {
        selectPage(hit.pageIndex, requestScroll = true)
        _uiState.update {
            it.copy(
                showSearchDialog = false,
                isReaderMode = false,
                selectedElementIds = setOf(hit.elementId)
            )
        }
    }

    // --- Optional Local-Network AI Providers & ONNX Status ---

    fun showAiProvidersDialog(show: Boolean) {
        _uiState.update {
            it.copy(
                showAiProvidersDialog = show,
                onnxModelStatuses = OnnxModelManager.getAllModelStatuses(),
                localAiProviders = localAiProviderManager.getAllConfigs()
            )
        }
    }

    fun saveAiProviderConfig(config: LocalAiProviderConfig) {
        localAiProviderManager.saveConfig(config)
        _uiState.update { it.copy(localAiProviders = localAiProviderManager.getAllConfigs()) }
    }

    fun probeAiProvider(config: LocalAiProviderConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            val probe = localAiProviderManager.probeProvider(config)
            val updated = config.copy(lastStatus = probe.statusMessage)
            localAiProviderManager.saveConfig(updated)
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        localAiProviders = localAiProviderManager.getAllConfigs(),
                        statusMessage = probe.statusMessage
                    )
                }
            }
        }
    }

    private fun refreshOnnxStatuses(
        downloadingSlots: Set<OnnxModelSlot> = _uiState.value.onnxDownloadProgress.keys,
        statusMessage: String? = null
    ) {
        val hasManifest = _uiState.value.remoteManifestUrl.isNotBlank() || _uiState.value.pendingRemoteManifest != null
        _uiState.update {
            it.copy(
                onnxModelStatuses = OnnxModelManager.getAllModelStatuses(
                    downloadingSlots = downloadingSlots,
                    downloadAvailable = hasManifest
                ),
                statusMessage = statusMessage ?: it.statusMessage
            )
        }
    }

    fun importOnnxModel(slot: OnnxModelSlot, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = OnnxModelManager.importModelFromUri(getApplication(), slot, uri)
            val msg = result.fold(
                onSuccess = { "Imported ${slot.displayName} (${it.length() / (1024 * 1024)} MB) — tap Validate & Test before use" },
                onFailure = { "Import failed: ${it.message ?: "Invalid file"}" }
            )
            withContext(Dispatchers.Main) { refreshOnnxStatuses(statusMessage = msg) }
        }
    }

    fun importModelConfig(slot: OnnxModelSlot, uri: Uri, suggestedName: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = AiModelPackageManager.importConfigFromUri(getApplication(), slot, uri, suggestedName)
            val msg = result.fold(
                onSuccess = { "Imported config ${it.name} for ${slot.displayName}" },
                onFailure = { "Config import failed: ${it.message ?: "Invalid file"}" }
            )
            withContext(Dispatchers.Main) { refreshOnnxStatuses(statusMessage = msg) }
        }
    }

    fun deleteModelConfig(slot: OnnxModelSlot) {
        val deleted = AiModelPackageManager.deleteConfig(slot)
        refreshOnnxStatuses(statusMessage = if (deleted) "Removed config for ${slot.displayName}" else "No config file installed")
    }

    fun importPaddleOcrDictionary(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = OnnxModelManager.importPaddleOcrDictionaryFromUri(getApplication(), uri)
            val msg = result.fold(
                onSuccess = {
                    val check = OnnxModelManager.validatePaddleOcrDictionary()
                    "Imported ${it.name} (${check.entryCount} tokens) — tap Validate & Test on PaddleOCR Recognition"
                },
                onFailure = { "Dictionary import failed: ${it.message ?: "Invalid file"}" }
            )
            withContext(Dispatchers.Main) { refreshOnnxStatuses(statusMessage = msg) }
        }
    }

    fun deletePaddleOcrDictionary() {
        val deleted = AiModelPackageManager.deletePaddleDictionary()
        refreshOnnxStatuses(statusMessage = if (deleted) "Removed PaddleOCR dictionary (keys.txt)" else "Dictionary not found")
    }

    fun validateOnnxModel(slot: OnnxModelSlot) {
        if (validationJob?.isActive == true) {
            _uiState.update { it.copy(statusMessage = "Another model validation is already running — please wait.") }
            return
        }
        validationJob = viewModelScope.launch(Dispatchers.IO) {
            val check = try {
                OnnxModelManager.validateAndSmokeTestModel(slot)
            } catch (oom: OutOfMemoryError) {
                System.gc()
                OnnxModelManager.recordInferenceFailure(slot, "Out of memory during validation")
                com.example.ai.ModelContractInfo(
                    slot = slot,
                    valid = false,
                    smokeTestPassed = false,
                    failureKind = com.example.ai.ModelLifecycleStatus.INFERENCE_FAILED,
                    error = "Out of memory during validation"
                )
            }
            val msg = if (check.valid && check.smokeTestPassed) {
                "${slot.displayName} passed validation & smoke test — Ready"
            } else {
                "${slot.displayName}: ${check.error ?: "Validation failed"}"
            }
            withContext(Dispatchers.Main) { refreshOnnxStatuses(statusMessage = msg) }
        }
    }

    fun importMobileSamZip(uri: Uri) {
        if (packageJob?.isActive == true) {
            _uiState.update { it.copy(statusMessage = "Another package operation is already running.") }
            return
        }
        packageJob = viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { _uiState.update { it.copy(isPackageBusy = true) } }
            val result = OnnxModelManager.importMobileSamZipPackage(getApplication(), uri)
            val msg = result.fold(
                onSuccess = { "Imported MobileSAM package — run Validate & Test on encoder and decoder" },
                onFailure = { "ZIP import failed: ${it.message ?: "Invalid archive"}" }
            )
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(isPackageBusy = false) }
                refreshOnnxStatuses(statusMessage = msg)
            }
        }
    }

    fun importCompletePackageZip(uri: Uri) {
        if (packageJob?.isActive == true) {
            _uiState.update { it.copy(statusMessage = "Another package operation is already running.") }
            return
        }
        packageJob = viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(isPackageBusy = true, packageInstallReport = null) }
            }
            val report = AiModelPackageManager.installCompletePackageZip(getApplication(), uri)
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(isPackageBusy = false, packageInstallReport = report) }
                refreshOnnxStatuses(statusMessage = report.summary)
            }
        }
    }

    fun saveAndFetchRemoteManifest(rawUrl: String) {
        if (packageJob?.isActive == true) {
            _uiState.update { it.copy(statusMessage = "Another package operation is already running.") }
            return
        }
        val clean = rawUrl.trim()
        if (clean.isNotEmpty()) {
            val urlErr = AiModelPackageManager.validateSecureRemoteUrl(clean)
            if (urlErr != null) {
                _uiState.update { it.copy(statusMessage = urlErr) }
                return
            }
            AiModelPackageManager.saveConfiguredManifestUrl(getApplication(), clean)
        }
        packageJob = viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(remoteManifestUrl = clean, isPackageBusy = true, pendingRemoteManifest = null) }
            }
            val res = AiModelPackageManager.fetchRemotePackageManifest(clean)
            withContext(Dispatchers.Main) {
                res.fold(
                    onSuccess = { manifest ->
                        _uiState.update {
                            it.copy(
                                isPackageBusy = false,
                                pendingRemoteManifest = manifest,
                                statusMessage = "Loaded package manifest v${manifest.packageVersion} (${manifest.files.size} files) — confirm to download"
                            )
                        }
                        refreshOnnxStatuses()
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                isPackageBusy = false,
                                statusMessage = "Manifest fetch failed: ${err.message ?: "Network error"}"
                            )
                        }
                    }
                )
            }
        }
    }

    fun confirmAndDownloadRecommendedPackage() {
        val manifest = _uiState.value.pendingRemoteManifest ?: return
        if (packageJob?.isActive == true || AiModelPackageManager.isPackageDownloadRunning()) {
            _uiState.update { it.copy(statusMessage = "Package download is already running.") }
            return
        }
        packageJob = viewModelScope.launch(Dispatchers.IO) {
            val activeSlots = manifest.files.mapNotNull { AiModelPackageManager.resolveSlotById(it.slotId) }.toSet()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        isPackageBusy = true,
                        pendingRemoteManifest = null,
                        packageInstallReport = null,
                        packageDownloadProgress = RemotePackageDownloadProgress(
                            fileName = "Starting…",
                            fileIndex = 0,
                            totalFiles = manifest.files.size,
                            fileBytesRead = 0L,
                            fileTotalBytes = 0L,
                            overallBytesRead = 0L,
                            overallTotalBytes = manifest.totalSizeBytes,
                            statusText = "Preparing resumable HTTPS download…"
                        )
                    )
                }
                refreshOnnxStatuses(downloadingSlots = activeSlots)
            }
            try {
                val report = AiModelPackageManager.downloadRecommendedPackage(
                    context = getApplication(),
                    manifest = manifest,
                    onProgress = { progress ->
                        _uiState.update { it.copy(packageDownloadProgress = progress) }
                    }
                )
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isPackageBusy = false,
                            packageDownloadProgress = null,
                            packageInstallReport = report
                        )
                    }
                    refreshOnnxStatuses(downloadingSlots = emptySet(), statusMessage = report.summary)
                }
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            isPackageBusy = false,
                            packageDownloadProgress = null,
                            pendingRemoteManifest = manifest,
                            statusMessage = "Package download cancelled — partial progress saved for resume."
                        )
                    }
                    refreshOnnxStatuses(downloadingSlots = emptySet())
                }
            }
        }
    }

    fun cancelPackageDownload() {
        packageJob?.cancel(CancellationException("User cancelled package download"))
    }

    fun dismissRemoteManifestConfirmation() {
        _uiState.update { it.copy(pendingRemoteManifest = null) }
    }

    fun dismissPackageReport() {
        _uiState.update { it.copy(packageInstallReport = null) }
    }

    fun downloadOnnxModel(slot: OnnxModelSlot, url: String) {
        if (_uiState.value.onnxDownloadProgress.containsKey(slot)) return
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                val next = _uiState.value.onnxDownloadProgress + (slot to -1f)
                _uiState.update { it.copy(onnxDownloadProgress = next) }
                refreshOnnxStatuses(downloadingSlots = next.keys)
            }
            val result = OnnxModelManager.downloadModelFromUrl(
                context = getApplication(),
                slot = slot,
                rawUrl = url,
                onProgress = { progress ->
                    viewModelScope.launch(Dispatchers.Main) {
                        _uiState.update { it.copy(onnxDownloadProgress = it.onnxDownloadProgress + (slot to progress)) }
                    }
                }
            )
            val msg = result.fold(
                onSuccess = { "Downloaded ${slot.displayName} — run Validate & Test before use" },
                onFailure = { "Download failed: ${it.message ?: "Network error"}" }
            )
            withContext(Dispatchers.Main) {
                val remaining = _uiState.value.onnxDownloadProgress - slot
                _uiState.update { it.copy(onnxDownloadProgress = remaining) }
                refreshOnnxStatuses(downloadingSlots = remaining.keys, statusMessage = msg)
            }
        }
    }

    fun downloadPaddleOcrDictionary(url: String) {
        val slot = OnnxModelSlot.PADDLE_OCR_REC
        if (_uiState.value.onnxDownloadProgress.containsKey(slot)) return
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                val next = _uiState.value.onnxDownloadProgress + (slot to -1f)
                _uiState.update { it.copy(onnxDownloadProgress = next) }
                refreshOnnxStatuses(downloadingSlots = next.keys)
            }
            val result = OnnxModelManager.downloadPaddleOcrDictionaryFromUrl(
                rawUrl = url,
                onProgress = { progress ->
                    viewModelScope.launch(Dispatchers.Main) {
                        _uiState.update { it.copy(onnxDownloadProgress = it.onnxDownloadProgress + (slot to progress)) }
                    }
                }
            )
            val msg = result.fold(
                onSuccess = { "Downloaded PaddleOCR dictionary keys.txt successfully" },
                onFailure = { "Dictionary download failed: ${it.message ?: "Network error"}" }
            )
            withContext(Dispatchers.Main) {
                val remaining = _uiState.value.onnxDownloadProgress - slot
                _uiState.update { it.copy(onnxDownloadProgress = remaining) }
                refreshOnnxStatuses(downloadingSlots = remaining.keys, statusMessage = msg)
            }
        }
    }

    fun deleteOnnxModel(slot: OnnxModelSlot) {
        val deleted = OnnxModelManager.deleteModel(slot)
        refreshOnnxStatuses(statusMessage = if (deleted) "Removed ${slot.displayName}" else "${slot.displayName} not found")
    }

    companion object {
        private const val MAX_UNDO_STEPS = 12
        private const val MAX_UNDO_BYTES = 48L * 1024L * 1024L
    }

    // --- Page & Studio Utilities ---

    fun showPageToolsDialog(show: Boolean) {
        val doc = _uiState.value.document
        val snaps = if (show && doc != null) {
            PdfToolsEngine.listVersionSnapshots(getApplication(), doc.title)
        } else _uiState.value.versionSnapshots
        _uiState.update { it.copy(showPageToolsDialog = show, versionSnapshots = snaps) }
    }

    fun rotateCurrentPage(deltaDegrees: Int) {
        val doc = _uiState.value.document ?: return
        pushUndo()
        val updated = PdfToolsEngine.rotatePage(doc, _uiState.value.currentPageIndex, deltaDegrees)
        _uiState.update { it.copy(document = updated, statusMessage = "Rotated page by ${deltaDegrees}°") }
    }

    fun cropCurrentPage(insetFraction: Float) {
        val doc = _uiState.value.document ?: return
        pushUndo()
        val updated = PdfToolsEngine.cropPage(doc, _uiState.value.currentPageIndex, insetFraction)
        _uiState.update { it.copy(document = updated, statusMessage = "Applied ${(insetFraction * 100).roundToInt()}% page crop box") }
    }

    fun duplicateCurrentPage() {
        val doc = _uiState.value.document ?: return
        pushUndo()
        val updated = PdfToolsEngine.duplicatePage(doc, _uiState.value.currentPageIndex)
        _uiState.update { it.copy(document = updated, statusMessage = "Duplicated page ${it.currentPageIndex + 1}") }
    }

    fun deleteCurrentPage() {
        val doc = _uiState.value.document ?: return
        if (doc.pageCount <= 1) return
        pushUndo()
        val updated = PdfToolsEngine.deletePage(doc, _uiState.value.currentPageIndex)
        val safeIdx = _uiState.value.currentPageIndex.coerceIn(0, updated.pageCount - 1)
        _uiState.update {
            it.copy(
                document = updated,
                currentPageIndex = safeIdx,
                selectedElementIds = emptySet(),
                statusMessage = "Deleted page"
            )
        }
    }

    fun extractAllImages() {
        val doc = _uiState.value.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val outDir = File(getApplication<Application>().cacheDir, "extracted_images")
            val files = PdfToolsEngine.extractAllImages(doc, outDir)
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(statusMessage = "Extracted ${files.size} image(s) to cache") }
            }
        }
    }

    fun compareWithOriginal() {
        val orig = _uiState.value.originalDocument ?: return
        val curr = _uiState.value.document ?: return
        val comp = PdfToolsEngine.compareDocuments(orig, curr)
        _uiState.update { it.copy(comparisonResult = comp, statusMessage = comp.summary) }
    }

    fun saveVersionSnapshot() {
        val doc = _uiState.value.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val result = PdfToolsEngine.saveVersionSnapshot(context, doc, "Manual")
            val snaps = PdfToolsEngine.listVersionSnapshots(context, doc.title)
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        versionSnapshots = snaps,
                        statusMessage = result.fold(
                            onSuccess = { f -> "Saved snapshot: ${f.name}" },
                            onFailure = { e -> "Snapshot failed: ${e.message}" }
                        )
                    )
                }
            }
        }
    }

    fun restoreVersionSnapshot(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val doc = PdfParser.parse(context, file)
                withContext(Dispatchers.Main) {
                    applyLoadedDocument(doc, "Restored version snapshot: ${file.name}")
                    _uiState.update { it.copy(showPageToolsDialog = false) }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Restore failed: ${e.message}") }
                }
            }
        }
    }

    fun importCustomFont(uri: Uri, displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = PdfToolsEngine.importCustomFont(getApplication(), uri, displayName)
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        statusMessage = result.fold(
                            onSuccess = { f -> "Imported custom font: ${f.nameWithoutExtension}" },
                            onFailure = { e -> "Font import failed: ${e.message}" }
                        )
                    )
                }
            }
        }
    }

    // --- Universal Image Import, Composition & Unified Controls ---

    fun requestImageImport(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val firstMeta = UniversalImageImporter.inspectAndPreserveSource(context, uris.first()).getOrNull()
            withContext(Dispatchers.Main) {
                if (firstMeta == null) {
                    _uiState.update { it.copy(statusMessage = "Unsupported or unreadable image format.") }
                } else {
                    _uiState.update {
                        it.copy(
                            pendingImageImportUris = uris,
                            pendingImageMetadata = firstMeta,
                            showImageImportDialog = true
                        )
                    }
                }
            }
        }
    }

    fun dismissImageImportDialog() {
        _uiState.update {
            it.copy(
                showImageImportDialog = false,
                pendingImageImportUris = emptyList(),
                pendingImageMetadata = null
            )
        }
    }

    fun confirmImageImport(sizingMode: ImageCanvasSizingMode, customW: Float = 612f, customH: Float = 792f) {
        val uris = _uiState.value.pendingImageImportUris
        val meta = _uiState.value.pendingImageMetadata
        if (uris.isEmpty()) {
            dismissImageImportDialog()
            return
        }
        dismissImageImportDialog()
        _uiState.update { it.copy(statusMessage = "Importing image workspace...") }
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val result = if (uris.size == 1 && meta != null) {
                runCatching {
                    UniversalImageImporter.buildDocumentFromMetadata(
                        meta = meta,
                        sizingMode = sizingMode,
                        customWidthPt = customW,
                        customHeightPt = customH,
                        sourceUri = uris.firstOrNull()
                    )
                }
            } else {
                UniversalImageImporter.importMultipleImagesAsDocument(
                    context = context,
                    uris = uris,
                    title = if (uris.size > 1) "Image Composition (${uris.size})" else meta?.displayName ?: "Image",
                    sizingMode = sizingMode
                )
            }
            withContext(Dispatchers.Main) {
                result.fold(
                    onSuccess = { doc ->
                        applyLoadedDocument(doc, "Opened ${doc.title} (${doc.sourceType.displayName})")
                        _uiState.update {
                            it.copy(
                                isReaderMode = false,
                                activePanelTab = StudioPanelTab.NONE
                            )
                        }
                    },
                    onFailure = { e ->
                        _uiState.update { it.copy(statusMessage = "Image import failed: ${e.message}") }
                    }
                )
            }
        }
    }

    fun importImageIntoCurrentPage(uri: Uri) {
        insertNewImageElement(uri)
    }

    fun runSmartDocumentReconstruct() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster imagery on this page for smart reconstruction.") }
            return
        }
        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            val result = aiOrchestrator.runSmartDocumentReconstruct(page, source)
            if (result.cancelled) return@launch
            applyOrchestrationResult(page, result, "Smart Reconstruct")
        }
    }

    fun toggleIsolateLayersOnExtract() {
        _uiState.update {
            val next = !it.isolateLayersOnExtract
            it.copy(
                isolateLayersOnExtract = next,
                statusMessage = if (next) {
                    "Layer isolation ON — extracted text/objects will be erased from background"
                } else {
                    "Layer isolation OFF — background bitmap kept untouched"
                }
            )
        }
    }

    fun showSceneJsonDialog(show: Boolean) {
        _uiState.update { it.copy(showSceneJsonDialog = show) }
    }

    fun getCurrentPageSceneJson(): String {
        val page = _uiState.value.currentPage ?: return "{}"
        return page.sceneJson ?: JsonSceneReconstructor.serializeToJson(
            JsonSceneReconstructor.fromPageElements(page),
            pretty = true
        )
    }

    fun runGeminiJsonPosterRebuild() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster poster/image on this page to analyze.") }
            return
        }
        // Respect strict offline-first privacy default: never send user document pixels to Cloud Gemini
        // unless explicit user consent was granted.
        if (!_uiState.value.allowCloudGeminiVision) {
            _uiState.update { it.copy(showCloudConsentDialog = true) }
            return
        }
        executeCloudGeminiPosterRebuild()
    }

    fun dismissCloudConsentDialog() {
        _uiState.update { it.copy(showCloudConsentDialog = false) }
    }

    fun confirmCloudGeminiVisionRebuild(allowCloud: Boolean) {
        _uiState.update {
            it.copy(
                allowCloudGeminiVision = if (allowCloud) true else it.allowCloudGeminiVision,
                showCloudConsentDialog = false
            )
        }
        if (allowCloud) {
            executeCloudGeminiPosterRebuild()
        } else {
            runLocalVisualPosterRebuild()
        }
    }

    fun runLocalVisualPosterRebuild() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster poster/image on this page to analyze.") }
            return
        }
        val isolateBg = _uiState.value.isolateLayersOnExtract
        val alsoOrig = _uiState.value.editOriginalBackground

        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            _uiState.update {
                it.copy(
                    orchestratorState = OrchestratorState(
                        isRunning = true,
                        currentStage = "On-device Visual Intelligence decomposing layers (Offline)...",
                        progress = 0.25f
                    )
                )
            }

            val scene = VisualUnderstandingEngine.analyzeDocumentScene(page, source)

            _uiState.update {
                it.copy(
                    orchestratorState = it.orchestratorState.copy(
                        currentStage = "Extracting verbatim marks, tables & stroke-masked BG...",
                        progress = 0.65f
                    )
                )
            }

            val rebuild = VisualUnderstandingEngine.buildEditablePosterLayers(
                page = page,
                sourceBitmap = source,
                scene = scene,
                isolateFromBackground = isolateBg
            )

            _uiState.update {
                it.copy(
                    orchestratorState = it.orchestratorState.copy(
                        currentStage = "Running Visual Diff comparison against original...",
                        progress = 0.88f
                    )
                )
            }
            val diffReport = VisualReconstructionValidator.compareAndValidate(
                sourceBitmap = source,
                page = page,
                candidates = scene.objects
            )

            withContext(Dispatchers.Main) {
                val doc = _uiState.value.document ?: return@withContext
                val latestPage = doc.getPage(page.pageIndex) ?: page
                pushUndo()

                val retained = latestPage.elements.filterNot {
                    it.origin == ElementOrigin.RECONSTRUCTED_OCR ||
                        it.origin == ElementOrigin.AI_SEGMENTED ||
                        it.origin == ElementOrigin.VECTOR_RECONSTRUCTED
                }
                var updatedPage = latestPage.copy(
                    elements = retained,
                    isScannedPage = false,
                    sceneJson = rebuild.sceneJsonString
                )
                rebuild.cleanedBackgroundBitmap?.let { cleanBmp ->
                    val newBg = updatedPage.backgroundConfig.copy(
                        imageBitmap = cleanBmp,
                        isRemoved = false,
                        isCustomBackground = !alsoOrig,
                        label = if (alsoOrig) "Isolated Original Background" else "Offline Visual Rebuilt BG"
                    )
                    updatedPage = applyBackgroundConfigUpdate(updatedPage, newBg, alsoOrig)
                }
                for (el in rebuild.elements) {
                    updatedPage = updatedPage.withAddedElement(el)
                }
                val simPct = (diffReport.visualSimilarityScore * 100f).roundToInt()

                _uiState.update {
                    it.copy(
                        document = doc.withUpdatedPage(updatedPage),
                        currentPageIndex = latestPage.pageIndex,
                        isScannedPage = false,
                        selectedElementIds = rebuild.elements.firstOrNull()?.let { first -> setOf(first.id) } ?: emptySet(),
                        selectedTableCell = if (rebuild.elements.firstOrNull() is PdfTableElement) (0 to 0) else null,
                        lastVisualDiffReport = diffReport,
                        orchestratorState = it.orchestratorState.copy(
                            isRunning = false,
                            currentStage = "Complete",
                            progress = 1f,
                            lastBackendSummary = "Offline Visual Intelligence (Sim $simPct%)"
                        ),
                        statusMessage = "Offline Visual Rebuild: ${rebuild.isolatedLayerCount} layers • Visual similarity $simPct%"
                    )
                }
            }
        }
    }

    private fun executeCloudGeminiPosterRebuild() {
        val page = _uiState.value.currentPage ?: return
        val source = currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "No raster poster/image on this page to analyze.") }
            return
        }
        val isolateBg = _uiState.value.isolateLayersOnExtract
        val alsoOrig = _uiState.value.editOriginalBackground

        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch(Dispatchers.Default) {
            _uiState.update {
                it.copy(
                    orchestratorState = OrchestratorState(
                        isRunning = true,
                        currentStage = "Gemini Vision analyzing poster layers to JSON...",
                        progress = 0.25f
                    )
                )
            }

            val geminiRes = GeminiPosterSceneAnalyzer.analyzePosterToSceneJson(
                bitmap = source,
                pageWidthPt = page.widthPt,
                pageHeightPt = page.heightPt
            )
            var usedGemini = false
            val sceneDoc = geminiRes.getOrNull()?.takeIf { it.layers.isNotEmpty() }?.also {
                usedGemini = true
            } ?: run {
                _uiState.update {
                    it.copy(
                        orchestratorState = it.orchestratorState.copy(
                            currentStage = "Using on-device Visual Intelligence fallback...",
                            progress = 0.55f
                        )
                    )
                }
                val scene = VisualUnderstandingEngine.analyzeDocumentScene(page, source)
                val fallbackRebuild = VisualUnderstandingEngine.buildEditablePosterLayers(
                    page = page,
                    sourceBitmap = source,
                    scene = scene,
                    isolateFromBackground = isolateBg
                )
                JsonSceneReconstructor.fromPageElements(
                    page = page,
                    elements = fallbackRebuild.elements,
                    sourceBitmap = source
                )
            }

            _uiState.update {
                it.copy(
                    orchestratorState = it.orchestratorState.copy(
                        currentStage = "Rebuilding isolated layers & cleaning background...",
                        progress = 0.8f
                    )
                )
            }

            val rebuild = JsonSceneReconstructor.rebuildPageFromScene(
                page = page,
                sourceBitmap = source,
                scene = sceneDoc,
                isolateAndCleanBackground = isolateBg
            )

            withContext(Dispatchers.Main) {
                val doc = _uiState.value.document ?: return@withContext
                val latestPage = doc.getPage(page.pageIndex) ?: page
                pushUndo()

                val retained = latestPage.elements.filterNot {
                    it.origin == ElementOrigin.RECONSTRUCTED_OCR ||
                        it.origin == ElementOrigin.AI_SEGMENTED ||
                        it.origin == ElementOrigin.VECTOR_RECONSTRUCTED
                }
                var updatedPage = latestPage.copy(
                    elements = retained,
                    isScannedPage = false,
                    sceneJson = rebuild.sceneJsonString
                )
                rebuild.cleanedBackgroundBitmap?.let { cleanBmp ->
                    val newBg = updatedPage.backgroundConfig.copy(
                        imageBitmap = cleanBmp,
                        isRemoved = false,
                        isCustomBackground = !alsoOrig,
                        label = if (alsoOrig) "Isolated Poster Original BG" else "Isolated Poster Background"
                    )
                    updatedPage = applyBackgroundConfigUpdate(updatedPage, newBg, alsoOrig)
                }
                for (el in rebuild.elements) {
                    updatedPage = updatedPage.withAddedElement(el)
                }

                val engineName = if (usedGemini) "Cloud Gemini Vision JSON" else "Offline Visual JSON Fallback"
                _uiState.update {
                    it.copy(
                        document = doc.withUpdatedPage(updatedPage),
                        currentPageIndex = latestPage.pageIndex,
                        isScannedPage = false,
                        selectedElementIds = rebuild.elements.firstOrNull()?.let { first -> setOf(first.id) } ?: emptySet(),
                        selectedTableCell = if (rebuild.elements.firstOrNull() is PdfTableElement) (0 to 0) else null,
                        orchestratorState = it.orchestratorState.copy(
                            isRunning = false,
                            currentStage = "Complete",
                            progress = 1f,
                            lastBackendSummary = engineName
                        ),
                        statusMessage = "$engineName: rebuilt ${rebuild.isolatedLayerCount} isolated layer(s)" +
                            if (rebuild.backgroundErased) " & cleaned background" else ""
                    )
                }
            }
        }
    }

    fun rebuildPageFromJsonText(
        rawJson: String,
        isolateBg: Boolean = _uiState.value.isolateLayersOnExtract,
        replaceExistingReconstructed: Boolean = true
    ) {
        val page = _uiState.value.currentPage ?: return
        val parsed = JsonSceneReconstructor.parseFromJson(rawJson, page.widthPt, page.heightPt)
        if (parsed == null) {
            _uiState.update { it.copy(statusMessage = "Invalid JSON scene syntax — please check braces and fields.") }
            return
        }
        val alsoOrig = _uiState.value.editOriginalBackground
        val source = currentRasterBackground(page)

        viewModelScope.launch(Dispatchers.Default) {
            val rebuild = JsonSceneReconstructor.rebuildPageFromScene(
                page = page,
                sourceBitmap = source,
                scene = parsed,
                isolateAndCleanBackground = isolateBg
            )
            withContext(Dispatchers.Main) {
                val doc = _uiState.value.document ?: return@withContext
                val latestPage = doc.getPage(page.pageIndex) ?: page
                pushUndo()

                val layerIds = parsed.layers.map { it.id }.toSet()
                val retained = if (replaceExistingReconstructed) {
                    latestPage.elements.filterNot { el ->
                        el.id in layerIds ||
                            el.origin == ElementOrigin.RECONSTRUCTED_OCR ||
                            el.origin == ElementOrigin.AI_SEGMENTED
                    }
                } else {
                    latestPage.elements
                }

                var updatedPage = latestPage.copy(
                    elements = retained,
                    isScannedPage = false,
                    sceneJson = rebuild.sceneJsonString
                )
                rebuild.cleanedBackgroundBitmap?.let { cleanBmp ->
                    val newBg = updatedPage.backgroundConfig.copy(
                        imageBitmap = cleanBmp,
                        isRemoved = false,
                        isCustomBackground = !alsoOrig,
                        label = if (alsoOrig) "JSON Rebuilt Original BG" else "JSON Rebuilt Background"
                    )
                    updatedPage = applyBackgroundConfigUpdate(updatedPage, newBg, alsoOrig)
                }
                for (el in rebuild.elements) {
                    updatedPage = updatedPage.withAddedElement(el)
                }

                _uiState.update {
                    it.copy(
                        document = doc.withUpdatedPage(updatedPage),
                        isScannedPage = false,
                        showSceneJsonDialog = false,
                        selectedElementIds = rebuild.elements.firstOrNull()?.let { first -> setOf(first.id) } ?: emptySet(),
                        statusMessage = "Rebuilt ${rebuild.isolatedLayerCount} layer(s) from Scene JSON"
                    )
                }
            }
        }
    }

    fun flipSelectedHorizontal() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        pushUndo()
        var updatedPage = page
        for (id in selectedIds) {
            val el = updatedPage.findElementById(id) ?: continue
            if (updatedPage.isEffectivelyLocked(el)) continue
            updatedPage = updatedPage.withUpdatedElement(el.copyWith(isFlippedH = !el.isFlippedH, isModified = true))
        }
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage), hasUnsavedChanges = true, statusMessage = "Flipped horizontally") }
    }

    fun flipSelectedVertical() {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        pushUndo()
        var updatedPage = page
        for (id in selectedIds) {
            val el = updatedPage.findElementById(id) ?: continue
            if (updatedPage.isEffectivelyLocked(el)) continue
            updatedPage = updatedPage.withUpdatedElement(el.copyWith(isFlippedV = !el.isFlippedV, isModified = true))
        }
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage), hasUnsavedChanges = true, statusMessage = "Flipped vertically") }
    }

    fun setSelectedBlendMode(blendMode: BlendModeType) {
        val selectedIds = _uiState.value.selectedElementIds
        if (selectedIds.isEmpty()) return
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        pushUndo()
        var updatedPage = page
        for (id in selectedIds) {
            val el = updatedPage.findElementById(id) ?: continue
            if (updatedPage.isEffectivelyLocked(el)) continue
            updatedPage = updatedPage.withUpdatedElement(el.copyWith(blendMode = blendMode, isModified = true))
        }
        _uiState.update { it.copy(document = doc.withUpdatedPage(updatedPage), hasUnsavedChanges = true, statusMessage = "Blend mode: ${blendMode.displayName}") }
    }

    fun selectAllElements() {
        val page = _uiState.value.currentPage ?: return
        val ids = page.visibleActiveElements.filter { !page.isEffectivelyLocked(it) }.map { it.id }.toSet()
        _uiState.update {
            it.copy(
                selectedElementIds = ids,
                isReaderMode = false,
                statusMessage = "Selected ${ids.size} object(s)"
            )
        }
    }

    fun invertSelection() {
        val page = _uiState.value.currentPage ?: return
        val current = _uiState.value.selectedElementIds
        val inverted = page.visibleActiveElements
            .filter { !page.isEffectivelyLocked(it) && it.id !in current }
            .map { it.id }
            .toSet()
        _uiState.update {
            it.copy(
                selectedElementIds = inverted,
                isReaderMode = false,
                statusMessage = "Selected ${inverted.size} inverted object(s)"
            )
        }
    }

    fun selectByCategory(category: LayerCategory) {
        val page = _uiState.value.currentPage ?: return
        val ids = page.visibleActiveElements.filter { it.layerCategory == category }.map { it.id }.toSet()
        _uiState.update {
            it.copy(
                selectedElementIds = ids,
                isReaderMode = false,
                statusMessage = "Selected ${ids.size} ${category.displayName} object(s)"
            )
        }
    }

    fun mergeSelectedImageLayers() {
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        val selectedImgs = _uiState.value.selectedElementIds
            .mapNotNull { page.findElementById(it) as? PdfImageElement }
            .filter { it.bitmap != null && !page.isEffectivelyLocked(it) }
            .sortedBy { it.zIndex }
        if (selectedImgs.size < 2) {
            _uiState.update { it.copy(statusMessage = "Select 2 or more image layers to merge.") }
            return
        }
        val minL = selectedImgs.minOf { it.bounds.left }
        val minT = selectedImgs.minOf { it.bounds.top }
        val maxR = selectedImgs.maxOf { it.bounds.right }
        val maxB = selectedImgs.maxOf { it.bounds.bottom }
        val unionRect = PdfRect(minL, minT, maxR, maxB)

        val scale = 2.0f
        val bmpW = (unionRect.width * scale).roundToInt().coerceIn(16, 2048)
        val bmpH = (unionRect.height * scale).roundToInt().coerceIn(16, 2048)
        val mergedBmp = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
        mergedBmp.eraseColor(android.graphics.Color.TRANSPARENT)
        val canvas = android.graphics.Canvas(mergedBmp)
        for (img in selectedImgs) {
            val b = img.bitmap ?: continue
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (img.opacity.coerceIn(0f, 1f) * 255).roundToInt()
            }
            val dst = android.graphics.RectF(
                (img.bounds.left - minL) * scale,
                (img.bounds.top - minT) * scale,
                (img.bounds.right - minL) * scale,
                (img.bounds.bottom - minT) * scale
            )
            canvas.save()
            canvas.rotate(img.rotation, dst.centerX(), dst.centerY())
            if (img.isFlippedH || img.isFlippedV) {
                canvas.scale(if (img.isFlippedH) -1f else 1f, if (img.isFlippedV) -1f else 1f, dst.centerX(), dst.centerY())
            }
            canvas.drawBitmap(b, null, dst, paint)
            canvas.restore()
        }

        pushUndo()
        var updatedPage = page
        val topZ = selectedImgs.maxOf { it.zIndex }
        for (img in selectedImgs) {
            updatedPage = updatedPage.withDeletedElement(img.id)
        }
        val mergedElement = PdfImageElement(
            pageIndex = page.pageIndex,
            bounds = unionRect,
            zIndex = topZ,
            isModified = true,
            name = "Merged Layer (${selectedImgs.size})",
            origin = ElementOrigin.IMPORTED,
            originalResourceName = "Merged Layer",
            bitmap = mergedBmp,
            fitMode = ImageFitMode.STRETCH,
            editingStatus = EditingStatus.USER_MODIFIED
        )
        updatedPage = updatedPage.withAddedElement(mergedElement)
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                selectedElementIds = setOf(mergedElement.id),
                hasUnsavedChanges = true,
                statusMessage = "Merged ${selectedImgs.size} image layers"
            )
        }
    }

    fun setBackgroundBlur(radiusPx: Float) {
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        val alsoOrig = _uiState.value.editOriginalBackground
        val clamped = radiusPx.coerceIn(0f, 24f)
        val newBg = page.backgroundConfig.copy(backgroundBlurRadiusPx = clamped)
        val updatedPage = applyBackgroundConfigUpdate(page, newBg, alsoOrig)
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                hasUnsavedChanges = true
            )
        }
    }

    fun setTransparentBackground(transparent: Boolean) {
        val page = _uiState.value.currentPage ?: return
        val doc = _uiState.value.document ?: return
        val alsoOrig = _uiState.value.editOriginalBackground
        pushUndo()
        val newBg = page.backgroundConfig.copy(
            isTransparent = transparent,
            colorArgb = if (transparent) null else (page.backgroundConfig.colorArgb ?: 0xFFFFFFFFL)
        )
        val updatedPage = applyBackgroundConfigUpdate(page, newBg, alsoOrig)
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                hasUnsavedChanges = true,
                statusMessage = buildString {
                    append(if (transparent) "Transparent background enabled" else "Opaque background restored")
                    if (alsoOrig) append(" (+ original)")
                }
            )
        }
    }

    fun handleRectSelect(pageIndex: Int, rectPdf: PdfRect) {
        val page = _uiState.value.document?.getPage(pageIndex) ?: return
        val hits = page.visibleActiveElements.filter { el ->
            !page.isEffectivelyLocked(el) &&
                el.bounds.right >= rectPdf.left && el.bounds.left <= rectPdf.right &&
                el.bounds.bottom >= rectPdf.top && el.bounds.top <= rectPdf.bottom
        }.map { it.id }.toSet()
        _uiState.update {
            it.copy(
                currentPageIndex = pageIndex,
                selectedElementIds = hits,
                isReaderMode = false,
                statusMessage = if (hits.isNotEmpty()) "Selected ${hits.size} object(s) in region" else "No objects inside selection box"
            )
        }
    }

    fun handleLassoSelect(pageIndex: Int, pointsPdf: List<PointF>) {
        if (pointsPdf.size < 3) return
        val page = _uiState.value.document?.getPage(pageIndex) ?: return
        val hits = page.visibleActiveElements.filter { el ->
            !page.isEffectivelyLocked(el) && isPointInPolygon(el.bounds.centerX, el.bounds.centerY, pointsPdf)
        }.map { it.id }.toSet()
        _uiState.update {
            it.copy(
                currentPageIndex = pageIndex,
                selectedElementIds = hits,
                isReaderMode = false,
                statusMessage = if (hits.isNotEmpty()) "Lasso selected ${hits.size} object(s)" else "No objects inside lasso"
            )
        }
    }

    fun handleFreehandDrawComplete(pageIndex: Int, pointsPdf: List<PointF>, isSignature: Boolean) {
        if (pointsPdf.size < 2) return
        val doc = _uiState.value.document ?: return
        val page = doc.getPage(pageIndex) ?: return
        val minX = pointsPdf.minOf { it.x }
        val minY = pointsPdf.minOf { it.y }
        val maxX = pointsPdf.maxOf { it.x }
        val maxY = pointsPdf.maxOf { it.y }
        val bounds = PdfRect(minX, minY, maxX.coerceAtLeast(minX + 4f), maxY.coerceAtLeast(minY + 4f))
        val anchors = pointsPdf.map { VectorAnchorPoint(it.x, it.y) }
        val nextZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val shape = PdfShapeElement(
            pageIndex = pageIndex,
            bounds = bounds,
            zIndex = nextZ,
            isModified = true,
            name = if (isSignature) "Signature Stroke" else "Freehand Path",
            origin = ElementOrigin.VIRTUAL_OVERLAY,
            categoryOverride = if (isSignature) LayerCategory.SIGNATURE else LayerCategory.VECTOR_GRAPHICS,
            editingStatus = EditingStatus.USER_MODIFIED,
            shapeType = ShapeType.LINE,
            fillColorArgb = null,
            strokeColorArgb = if (isSignature) 0xFF0F172AL else 0xFF0284C7L,
            strokeWidthPt = if (isSignature) 2.2f else 2.5f,
            isVectorPath = true,
            anchorPoints = anchors,
            isClosedPath = false
        )
        pushUndo()
        val updatedPage = page.withAddedElement(shape)
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                currentPageIndex = pageIndex,
                selectedElementIds = setOf(shape.id),
                hasUnsavedChanges = true,
                statusMessage = if (isSignature) "Added signature stroke" else "Added freehand vector stroke"
            )
        }
    }

    private fun isPointInPolygon(x: Float, y: Float, poly: List<PointF>): Boolean {
        var inside = false
        var j = poly.lastIndex
        for (i in poly.indices) {
            val xi = poly[i].x; val yi = poly[i].y
            val xj = poly[j].x; val yj = poly[j].y
            val intersect = ((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { it != 0f } ?: 1e-6f) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    fun showUniversalExportDialog(show: Boolean) {
        _uiState.update { it.copy(showUniversalExportDialog = show) }
    }

    fun exportUniversal(
        format: ImageExportFormat,
        quality: Int = 92,
        customMaxEdgePx: Int? = null,
        pdfMode: PdfExportMode = PdfExportMode.ORIGINAL_FIDELITY,
        flattenDpi: Float = 180f
    ) {
        val doc = _uiState.value.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val cleanTitle = doc.title.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "document" }
                val outFile = File(exportDir, "${cleanTitle}_${System.currentTimeMillis()}.${format.extension}")
                val pdfOpts = ExportOptions(
                    mode = pdfMode,
                    jpegQuality = quality / 100f,
                    flattenDpi = flattenDpi,
                    preserveOriginalStreams = pdfMode != PdfExportMode.FLATTENED_FINAL,
                    preserveMetadata = true,
                    customFontsDir = File(context.filesDir, "custom_fonts")
                )
                UniversalExporter.export(
                    context = context,
                    document = doc,
                    outputFile = outFile,
                    format = format,
                    pageIndex = _uiState.value.currentPageIndex,
                    quality = quality,
                    targetMaxEdgePx = customMaxEdgePx,
                    pdfOptions = pdfOpts
                ).getOrThrow()

                val validation = if (format == ImageExportFormat.PDF) {
                    PdfExporter.validateExport(doc, outFile, pdfMode)
                } else null

                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            lastExportedFile = outFile,
                            exportSuccessFile = outFile,
                            lastExportValidation = validation ?: it.lastExportValidation,
                            showUniversalExportDialog = false,
                            showExportDialog = true,
                            statusMessage = "Exported ${format.displayName}: ${outFile.name}"
                        )
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Export failed: ${e.message}") }
                }
            }
        }
    }

    private fun updateElementInCurrentPage(updated: PdfElement, pushToUndo: Boolean = true) {
        if (pushToUndo) pushUndo()
        val page = _uiState.value.currentPage ?: return
        val updatedPage = page.withUpdatedElement(updated)
        val doc = _uiState.value.document ?: return
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                hasUnsavedChanges = true
            )
        }
    }

    // -------------------------------------------------------------------------
    // Interactive Table Creation & Cell/Row/Column/Merge/Split Editing
    // -------------------------------------------------------------------------

    fun selectTableCell(row: Int, col: Int) {
        _uiState.update { it.copy(selectedTableCell = row to col) }
    }

    fun insertNewTableElement(rows: Int = 3, cols: Int = 3) {
        val doc = _uiState.value.document ?: return
        val page = _uiState.value.currentPage ?: return
        val nextZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val tableW = (page.widthPt * 0.76f).coerceAtLeast(180f)
        val tableH = (rows * 28f).coerceIn(72f, page.heightPt * 0.65f)
        val left = ((page.widthPt - tableW) * 0.5f).coerceAtLeast(16f)
        val top = ((page.heightPt - tableH) * 0.35f).coerceAtLeast(16f)

        val cells = buildList {
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    add(
                        PdfTableCell(
                            row = r,
                            col = c,
                            text = if (r == 0) "Header ${c + 1}" else "",
                            isBold = r == 0,
                            fillColorArgb = if (r == 0) 0xFFE2E8F0L else 0xFFFFFFFFL
                        )
                    )
                }
            }
        }
        val table = PdfTableElement(
            pageIndex = page.pageIndex,
            bounds = PdfRect.fromLtwh(left, top, tableW, tableH),
            zIndex = nextZ,
            isModified = true,
            name = "Table (${rows}x${cols})",
            origin = ElementOrigin.VIRTUAL_OVERLAY,
            editingStatus = EditingStatus.USER_MODIFIED,
            rows = rows,
            cols = cols,
            colWidthsRatio = List(cols) { 1f / cols.toFloat() },
            rowHeightsPt = List(rows) { tableH / rows.toFloat() },
            cells = cells,
            headerRowCount = 1
        )
        pushUndo()
        val updatedPage = page.withAddedElement(table)
        _uiState.update {
            it.copy(
                document = doc.withUpdatedPage(updatedPage),
                isReaderMode = false,
                selectedElementIds = setOf(table.id),
                selectedTableCell = 0 to 0,
                activePanelTab = StudioPanelTab.PROPERTIES,
                hasUnsavedChanges = true,
                statusMessage = "Inserted editable ${rows}×${cols} table"
            )
        }
    }

    private inline fun mutateSelectedTable(actionLabel: String, crossinline transform: (PdfTableElement, Int, Int) -> PdfTableElement) {
        val page = _uiState.value.currentPage ?: return
        val table = _uiState.value.singleSelectedElement as? PdfTableElement ?: return
        if (page.isEffectivelyLocked(table)) {
            _uiState.update { it.copy(statusMessage = "Table is locked. Unlock to edit.") }
            return
        }
        val (r, c) = _uiState.value.selectedTableCell ?: (0 to 0)
        val safeR = r.coerceIn(0, (table.rows - 1).coerceAtLeast(0))
        val safeC = c.coerceIn(0, (table.cols - 1).coerceAtLeast(0))
        val updated = transform(table, safeR, safeC)
        updateElementInCurrentPage(updated, pushToUndo = true)
        _uiState.update {
            it.copy(
                selectedTableCell = safeR.coerceIn(0, (updated.rows - 1).coerceAtLeast(0)) to safeC.coerceIn(0, (updated.cols - 1).coerceAtLeast(0)),
                statusMessage = actionLabel
            )
        }
    }

    fun updateSelectedTableCellText(row: Int, col: Int, text: String) {
        mutateSelectedTable("Updated table cell ($row, $col)") { table, _, _ ->
            table.updateCellText(row, col, text)
        }
    }

    fun updateSelectedTableCellFill(row: Int, col: Int, fillColorArgb: Long?) {
        mutateSelectedTable("Updated cell background") { table, _, _ ->
            table.updateCellFill(row, col, fillColorArgb)
        }
    }

    fun toggleSelectedTableCellBold(row: Int, col: Int) {
        mutateSelectedTable("Toggled cell bold") { table, _, _ ->
            val currentBold = table.coveringCellAt(row, col)?.isBold ?: false
            table.updateCellBold(row, col, !currentBold)
        }
    }

    fun insertSelectedTableRow() {
        mutateSelectedTable("Added row") { table, r, _ -> table.insertRow(r + 1) }
    }

    fun deleteSelectedTableRow() {
        mutateSelectedTable("Removed row") { table, r, _ -> table.deleteRow(r) }
    }

    fun insertSelectedTableColumn() {
        mutateSelectedTable("Added column") { table, _, c -> table.insertColumn(c + 1) }
    }

    fun deleteSelectedTableColumn() {
        mutateSelectedTable("Removed column") { table, _, c -> table.deleteColumn(c) }
    }

    fun mergeSelectedTableCellRight() {
        mutateSelectedTable("Merged cell right") { table, r, c -> table.mergeCellRight(r, c) }
    }

    fun mergeSelectedTableCellDown() {
        mutateSelectedTable("Merged cell down") { table, r, c -> table.mergeCellDown(r, c) }
    }

    fun splitSelectedTableCell() {
        mutateSelectedTable("Split merged cell") { table, r, c -> table.splitCell(r, c) }
    }

    fun toggleSelectedTableCropFallback() {
        mutateSelectedTable("Toggled original table crop snapshot") { table, _, _ ->
            table.copy(useOriginalCropFallback = !table.useOriginalCropFallback, isModified = true)
        }
    }

    fun updateSelectedTableBorderColor(colorArgb: Long) {
        mutateSelectedTable("Updated table border color") { table, _, _ ->
            table.copy(borderColorArgb = colorArgb, isModified = true)
        }
    }

    // -------------------------------------------------------------------------
    // Visual Diff Comparison & 2nd-Pass Zoomed Region Re-Analysis
    // -------------------------------------------------------------------------

    fun runVisualDiffValidation() {
        val page = _uiState.value.currentPage ?: return
        val source = _uiState.value.originalDocument?.getPage(page.pageIndex)?.let { origPage ->
            origPage.backgroundConfig.imageBitmap ?: origPage.pageBackgroundBitmap
        } ?: currentRasterBackground(page)
        if (source == null) {
            _uiState.update { it.copy(statusMessage = "Visual diff requires a raster or scanned page image.") }
            return
        }

        viewModelScope.launch(Dispatchers.Default) {
            val renderedReconstructed = UniversalExporter.renderPageToBitmap(
                page = page,
                transparentBackground = false,
                maxEdgePx = maxOf(source.width, source.height).coerceIn(320, 960),
                forceOpaqueWhiteIfNeeded = false
            )
            val diffReport = VisualReconstructionValidator.compareAndValidate(
                sourceBitmap = source,
                page = page,
                candidates = emptyList(),
                renderedOverrideBitmap = renderedReconstructed
            )
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        lastVisualDiffReport = diffReport,
                        lastVisualComparisonBitmaps = source to renderedReconstructed,
                        showVisualDiffDialog = true,
                        statusMessage = diffReport.summary
                    )
                }
            }
        }
    }

    fun reanalyzeMissingRegion(regionPdf: PdfRect) {
        val page = _uiState.value.currentPage ?: return
        val source = _uiState.value.originalDocument?.getPage(page.pageIndex)?.let { origPage ->
            origPage.backgroundConfig.imageBitmap ?: origPage.pageBackgroundBitmap
        } ?: currentRasterBackground(page) ?: return

        viewModelScope.launch(Dispatchers.Default) {
            val nextZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
            val recovered = VisualReconstructionValidator.reanalyzeRegion(
                page = page,
                sourceBitmap = source,
                regionPdf = regionPdf,
                existingObjects = emptyList()
            )
            if (recovered.isEmpty()) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "2nd pass checked region: no additional distinct object found.") }
                }
                return@launch
            }
            val newElements = recovered.mapIndexedNotNull { idx, obj ->
                mapReconstructedObjectToElement(obj, page.pageIndex, nextZ + idx)
            }
            withContext(Dispatchers.Main) {
                val doc = _uiState.value.document ?: return@withContext
                val latestPage = doc.getPage(page.pageIndex) ?: page
                pushUndo()
                var updatedPage = latestPage
                for (el in newElements) {
                    updatedPage = updatedPage.withAddedElement(el)
                }
                _uiState.update {
                    it.copy(
                        document = doc.withUpdatedPage(updatedPage),
                        selectedElementIds = newElements.firstOrNull()?.let { f -> setOf(f.id) } ?: it.selectedElementIds,
                        hasUnsavedChanges = true,
                        statusMessage = "2nd Pass recovered ${newElements.size} missing object(s)"
                    )
                }
                runVisualDiffValidation()
            }
        }
    }

    fun dismissVisualDiffDialog() {
        _uiState.update { it.copy(showVisualDiffDialog = false) }
    }

    // =========================================================================
    // Conversational AI Chat Editor & Native AI Skill Registry Integration
    // =========================================================================

    fun showSkillManagementDialog(show: Boolean) {
        if (show) {
            refreshSkillsSnapshot()
        }
        _uiState.update { it.copy(showSkillManagementDialog = show) }
    }

    fun setSkillEnabled(skillId: String, enabled: Boolean) {
        skillRegistry.setSkillEnabled(skillId, enabled)
        refreshSkillsSnapshot()
        _uiState.update {
            it.copy(statusMessage = "${if (enabled) "Enabled" else "Disabled"} skill '$skillId'")
        }
    }

    fun refreshSkillsSnapshot() {
        val skills = skillRegistry.getAllSkills()
        val reports = skills.associate { s ->
            s.manifest.id to skillRegistry.evaluateDependencies(s.manifest.id, toolRegistry)
        }
        val rejected = skillRegistry.getRejectedReports()
        _uiState.update {
            it.copy(
                registeredSkills = skills,
                skillDependencyReports = reports,
                skillRejectedReports = rejected
            )
        }
    }

    fun clearSkillRejectedReports() {
        skillRegistry.clearRejectedReports()
        refreshSkillsSnapshot()
    }

    fun importSkillPackageZip(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = try {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                    skillRegistry.importSkillPackageZip(stream)
                } ?: Result.failure(IllegalStateException("Could not open selected skill ZIP file."))
            } catch (t: Throwable) {
                Result.failure(t)
            }
            refreshSkillsSnapshot()
            _uiState.update {
                if (result.isSuccess) {
                    val s = result.getOrThrow().manifest
                    it.copy(
                        skillOperationMessage = "Imported skill '${s.name}' v${s.version}.",
                        statusMessage = "Imported AI skill '${s.name}' v${s.version}"
                    )
                } else {
                    val msg = result.exceptionOrNull()?.message ?: "Skill ZIP import failed."
                    it.copy(
                        skillOperationMessage = "Import failed: $msg",
                        statusMessage = "Skill import failed: $msg"
                    )
                }
            }
        }
    }

    fun deleteLocalSkill(skillId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = skillRegistry.deleteLocalSkill(skillId)
            refreshSkillsSnapshot()
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(
                        skillOperationMessage = "Removed local skill '$skillId'.",
                        statusMessage = "Removed local skill '$skillId'"
                    )
                } else {
                    val msg = result.exceptionOrNull()?.message ?: "Could not remove skill."
                    it.copy(
                        skillOperationMessage = "Remove failed: $msg",
                        statusMessage = msg
                    )
                }
            }
        }
    }

    fun setAttachedChatImage(uri: Uri?) {
        _uiState.update { it.copy(attachedChatImageUri = uri) }
    }

    fun clearAiChatConversation() {
        aiChatJob?.cancel()
        val sessionId = _uiState.value.activeChatSessionId
        _uiState.update {
            it.copy(
                chatMessages = emptyList(),
                chatOperationHistory = emptyList(),
                pendingAgentConfirmation = null,
                isAiChatBusy = false,
                aiChatProgressText = "",
                attachedChatImageUri = null,
                statusMessage = "Cleared chat history (document changes kept)"
            )
        }
        if (sessionId.isNotBlank()) {
            persistCurrentChatSession(titleOverride = "New Chat")
        }
    }

    // --- Persistent Conversation History, Preferences, Routing & Integrated OCR ---

    fun showChatHistoryDialog(show: Boolean) {
        _uiState.update {
            it.copy(
                showChatHistoryDialog = show,
                chatSessions = if (show) conversationMemory.listSessions() else it.chatSessions,
                adminAuditLog = if (show) capabilityAdminManager.getAuditLog() else it.adminAuditLog
            )
        }
    }

    fun startNewChatSession() {
        aiChatJob?.cancel()
        val doc = _uiState.value.document
        val session = com.example.ai.agent.ConversationSession(
            title = if (doc != null) "Chat: ${doc.title.take(28)}" else "New Chat",
            linkedDocumentKey = doc?.let { documentMemoryKey(it) },
            linkedDocumentTitle = doc?.title
        )
        conversationMemory.upsertSession(session)
        _uiState.update {
            it.copy(
                activeChatSessionId = session.id,
                chatSessions = conversationMemory.listSessions(),
                chatMessages = emptyList(),
                chatOperationHistory = emptyList(),
                pendingAgentConfirmation = null,
                isAiChatBusy = false,
                aiChatProgressText = "",
                attachedChatImageUri = null,
                lastChatUserPrompt = null,
                showChatHistoryDialog = false,
                statusMessage = "Started new conversation"
            )
        }
    }

    fun openChatSession(sessionId: String) {
        val target = conversationMemory.getSession(sessionId) ?: return
        val ops = conversationMemory.getOperationsForSession(sessionId)
        _uiState.update {
            it.copy(
                activeChatSessionId = target.id,
                chatMessages = target.messages,
                chatOperationHistory = ops,
                activeChatMode = com.example.ai.agent.AiChatMode.fromNameOrDefault(target.activeMode),
                lastActiveProviderLabel = target.lastProviderUsed ?: it.lastActiveProviderLabel,
                pendingAgentConfirmation = null,
                isAiChatBusy = false,
                aiChatProgressText = "",
                showChatHistoryDialog = false,
                statusMessage = "Loaded conversation: ${target.title}"
            )
        }
    }

    // --- Multi-Mode Chat, Expanded Chat & AI Provider Settings ---

    fun setActiveChatMode(mode: com.example.ai.agent.AiChatMode) {
        // Switching modes strictly preserves the existing conversation history
        _uiState.update {
            it.copy(
                activeChatMode = mode,
                statusMessage = "Switched AI mode to ${mode.displayName}"
            )
        }
        persistCurrentChatSession()
    }

    fun showFullScreenChat(show: Boolean) {
        _uiState.update { it.copy(showFullScreenChat = show) }
    }

    fun showAiProvidersSettingsDialog(show: Boolean) {
        if (show) refreshProviderSnapshot()
        _uiState.update {
            it.copy(
                showAiProvidersSettingsDialog = show,
                providerStatusMessage = if (show) it.providerStatusMessage else null
            )
        }
    }

    fun refreshProviderSnapshot(statusMsg: String? = null) {
        val configs = aiProviderConfigManager.getAllConfigs()
        val healths = aiProviderRouter.getHealthSnapshot()
        val masked = com.example.ai.providers.AiProviderId.entries.associateWith { id ->
            if (id.requiresApiKey) aiKeyStore.getMaskedKey(id) else null
        }
        val preferred = aiProviderConfigManager.getPreferredChatProvider()
        val activeLabel = aiProviderRouter.lastActiveProvider?.displayName
            ?: preferred?.displayName
            ?: com.example.ai.providers.AiProviderId.GEMINI.displayName
        _uiState.update {
            it.copy(
                providerConfigs = configs,
                providerHealths = healths,
                preferredChatProvider = preferred,
                providerMaskedKeys = masked,
                providerStatusMessage = statusMsg ?: it.providerStatusMessage,
                lastActiveProviderLabel = activeLabel
            )
        }
    }

    fun setPreferredChatProvider(providerId: com.example.ai.providers.AiProviderId?) {
        aiProviderConfigManager.setPreferredChatProvider(providerId)
        val label = providerId?.displayName ?: "Auto (Gemini → Groq)"
        refreshProviderSnapshot("Routing set to $label.")
    }

    fun setProviderEnabled(providerId: com.example.ai.providers.AiProviderId, enabled: Boolean) {
        val cfg = aiProviderConfigManager.getConfig(providerId)
        aiProviderConfigManager.updateConfig(cfg.copy(enabled = enabled))
        refreshProviderSnapshot("${providerId.displayName} ${if (enabled) "enabled" else "disabled"}.")
    }

    fun setBgNinjaConsent(granted: Boolean) {
        val cfg = aiProviderConfigManager.getConfig(com.example.ai.providers.AiProviderId.BGNINJA)
        aiProviderConfigManager.updateConfig(cfg.copy(userConsentGranted = granted))
        refreshProviderSnapshot(
            if (granted) "BGNinja upload consent granted." else "BGNinja upload consent revoked — you'll be asked before uploading."
        )
    }

    fun saveProviderApiKey(providerId: com.example.ai.providers.AiProviderId, apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return
        aiKeyStore.saveKey(providerId, clean)
        if (providerId == com.example.ai.providers.AiProviderId.GROQ) {
            val cfg = aiProviderConfigManager.getConfig(providerId)
            if (!cfg.enabled) aiProviderConfigManager.updateConfig(cfg.copy(enabled = true))
        }
        refreshProviderSnapshot("Encrypted key saved securely for ${providerId.displayName}.")
    }

    fun removeProviderApiKey(providerId: com.example.ai.providers.AiProviderId) {
        aiKeyStore.removeKey(providerId)
        refreshProviderSnapshot("Removed stored key for ${providerId.displayName}.")
    }

    fun selectProviderModel(providerId: com.example.ai.providers.AiProviderId, model: String) {
        val cfg = aiProviderConfigManager.getConfig(providerId)
        aiProviderConfigManager.updateConfig(cfg.copy(selectedModel = model))
        refreshProviderSnapshot("Selected model '$model' for ${providerId.displayName}.")
    }

    fun resetProviderCooldown(providerId: com.example.ai.providers.AiProviderId) {
        aiProviderRouter.resetProviderCooldown(providerId)
        refreshProviderSnapshot("Cooldown cleared for ${providerId.displayName}.")
    }

    fun refreshProviderModels(providerId: com.example.ai.providers.AiProviderId) {
        _uiState.update { it.copy(isProviderBusy = true, providerStatusMessage = "Fetching models from ${providerId.displayName}…") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = aiProviderRouter.refreshModels(providerId)
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(isProviderBusy = false) }
                refreshProviderSnapshot(
                    res.fold(
                        onSuccess = { "Loaded ${it.size} model(s) from ${providerId.displayName}." },
                        onFailure = { "Model fetch failed: ${it.message}" }
                    )
                )
            }
        }
    }

    fun testProviderConnection(providerId: com.example.ai.providers.AiProviderId) {
        _uiState.update { it.copy(isProviderBusy = true, providerStatusMessage = "Testing ${providerId.displayName}…") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = aiProviderRouter.testProvider(providerId)
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(isProviderBusy = false) }
                refreshProviderSnapshot(
                    res.fold(
                        onSuccess = { it },
                        onFailure = { "Test failed: ${it.message}" }
                    )
                )
            }
        }
    }

    fun openOrShareGeneratedFile(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            _uiState.update { it.copy(statusMessage = "Generated file not found: ${file.name}") }
            return
        }
        val ctx = getApplication<Application>()
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val mime = when (file.extension.lowercase()) {
                "pdf" -> "application/pdf"
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                "csv" -> "text/csv"
                "json" -> "application/json"
                "xml" -> "application/xml"
                "html" -> "text/html"
                "svg" -> "image/svg+xml"
                "zip" -> "application/zip"
                else -> "text/plain"
            }
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mime
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = android.content.Intent.createChooser(intent, "Share ${file.name}").apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
        }.onFailure { err ->
            _uiState.update { it.copy(statusMessage = "Could not share ${file.name}: ${err.message}") }
        }
    }

    fun deleteChatSession(sessionId: String) {
        conversationMemory.deleteSession(sessionId)
        val remaining = conversationMemory.listSessions()
        if (sessionId == _uiState.value.activeChatSessionId) {
            val next = remaining.firstOrNull() ?: com.example.ai.agent.ConversationSession(title = "New Chat").also {
                conversationMemory.upsertSession(it)
            }
            val nextOps = conversationMemory.getOperationsForSession(next.id)
            _uiState.update {
                it.copy(
                    activeChatSessionId = next.id,
                    chatSessions = conversationMemory.listSessions(),
                    chatMessages = next.messages,
                    chatOperationHistory = nextOps,
                    pendingAgentConfirmation = null,
                    statusMessage = "Deleted conversation"
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    chatSessions = remaining,
                    statusMessage = "Deleted conversation"
                )
            }
        }
    }

    fun updateAiUserPreferences(prefs: com.example.ai.agent.AiUserPreferences) {
        conversationMemory.savePreferences(prefs)
        _uiState.update {
            it.copy(
                aiUserPreferences = prefs,
                statusMessage = "Saved AI preferences"
            )
        }
    }

    fun clearAdminAuditLog() {
        capabilityAdminManager.clearAuditLog()
        _uiState.update {
            it.copy(
                adminAuditLog = emptyList(),
                statusMessage = "Cleared admin audit log"
            )
        }
    }

    fun regenerateLastAiChatMessage() {
        val lastPrompt = _uiState.value.lastChatUserPrompt ?: return
        if (_uiState.value.isAiChatBusy) return
        _uiState.update { state ->
            val trimmed = if (state.chatMessages.lastOrNull()?.role == com.example.ai.agent.ChatRole.ASSISTANT) {
                state.chatMessages.dropLast(1)
            } else {
                state.chatMessages
            }
            state.copy(chatMessages = trimmed)
        }
        persistCurrentChatSession()
        sendAiChatMessage(lastPrompt, allowDuplicate = true)
    }

    fun routeUploadedFileFromChat(uri: Uri) {
        val context = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            when (val decision = com.example.ai.agent.ChatFileRouter.route(context, uri)) {
                is com.example.ai.agent.FileRouteDecision.OpenInPdfEditor -> {
                    withContext(Dispatchers.Main) {
                        appendChatSystemOrAssistant(
                            role = com.example.ai.agent.ChatRole.ASSISTANT,
                            text = "Opening **${decision.displayName}** in the PDF Editor (original preserved unmodified; no automatic AI edits applied)."
                        )
                        loadFromUri(uri)
                    }
                }
                is com.example.ai.agent.FileRouteDecision.OpenInImageEditor -> {
                    val metaResult = UniversalImageImporter.inspectAndPreserveSource(context, uri, decision.displayName)
                    metaResult.fold(
                        onSuccess = { meta ->
                            val doc = UniversalImageImporter.buildDocumentFromMetadata(
                                meta = meta,
                                sizingMode = ImageCanvasSizingMode.ORIGINAL_DIMENSIONS,
                                sourceUri = uri
                            )
                            withContext(Dispatchers.Main) {
                                applyLoadedDocument(doc, "Opened ${doc.title} (${doc.sourceType.displayName})")
                                _uiState.update {
                                    it.copy(
                                        isReaderMode = false,
                                        activePanelTab = StudioPanelTab.CHAT,
                                        attachedChatImageUri = uri
                                    )
                                }
                                appendChatSystemOrAssistant(
                                    role = com.example.ai.agent.ChatRole.ASSISTANT,
                                    text = "Opened **${decision.displayName}** (${meta.widthPx}×${meta.heightPx} px) in the Image Editor and attached it for visual inspection. Original image is preserved unmodified — ask me to describe objects/people, extract text, or edit it.",
                                    attachmentLabel = decision.displayName
                                )
                            }
                        },
                        onFailure = { err ->
                            withContext(Dispatchers.Main) {
                                appendChatSystemOrAssistant(
                                    role = com.example.ai.agent.ChatRole.ASSISTANT,
                                    text = capabilityAdminManager.buildFailureExplanation(
                                        userRequest = "Open ${decision.displayName}",
                                        understoodIntent = "Route image into the LibreDraw Image Editor",
                                        attemptedAction = "Inspect and decode image source",
                                        succeededParts = listOf("Detected format ${decision.kind.label}"),
                                        failedPart = "Decoding image file",
                                        rootCause = err.message ?: "Unreadable or corrupted image stream",
                                        missingDependency = null,
                                        requiredSteps = listOf("Verify the file is a valid PNG/JPG/WEBP/GIF/BMP/HEIC image"),
                                        alternativeWorkflow = "Convert the image to PNG or JPG and retry.",
                                        nextStepForUser = "Select a valid image file using the attachment or file button."
                                    ),
                                    isError = true
                                )
                            }
                        }
                    )
                }
                is com.example.ai.agent.FileRouteDecision.UnsupportedWorkspace -> {
                    // Safely route ZIP archives & code/text/markup files into the isolated AI workspace
                    val ext = decision.displayName.substringAfterLast('.', "").lowercase()
                    val isZip = ext == "zip"
                    val copied = runCatching {
                        val safeName = decision.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "upload.bin" }
                        val dest = File(aiWorkspaceRoot, "${System.currentTimeMillis()}_$safeName")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Cannot read file stream")
                        dest
                    }.getOrNull()

                    if (copied != null && isZip) {
                        val listRes = com.example.ai.workspace.SafeZipManager.listContents(copied)
                        val msgText = listRes.fold(
                            onSuccess = { entries ->
                                val wsDir = File(aiWorkspaceRoot, "ws_${copied.nameWithoutExtension}")
                                val extractRes = copied.inputStream().use { stream ->
                                    com.example.ai.workspace.SafeZipManager.extractSafely(stream, wsDir)
                                }
                                extractRes.fold(
                                    onSuccess = { ex ->
                                        _uiState.update {
                                            it.copy(
                                                activeWorkspaceDir = wsDir.absolutePath,
                                                activeWorkspaceLabel = decision.displayName,
                                                activeChatMode = com.example.ai.agent.AiChatMode.CODING_AGENT
                                            )
                                        }
                                        val proj = com.example.ai.workspace.CodingProjectAnalyzer.analyzeWorkspace(wsDir)
                                        buildString {
                                            appendLine("Extracted **${decision.displayName}** safely (${ex.extractedCount} file(s), ZIP Slip protected; original untouched).")
                                            if (ex.skippedUnsafeEntries.isNotEmpty()) {
                                                appendLine("🛡️ Blocked unsafe traversal entries: ${ex.skippedUnsafeEntries.take(8).joinToString(", ")}")
                                            }
                                            if (ex.flaggedExecutableEntries.isNotEmpty()) {
                                                appendLine("⚠️ Flagged script/binary files (never executed): ${ex.flaggedExecutableEntries.take(8).joinToString(", ")}")
                                            }
                                            appendLine()
                                            appendLine(proj.toMarkdownSummary())
                                            appendLine()
                                            appendLine("Workspace path: `${wsDir.absolutePath}` — ask me to review bugs, explain files, or create a summary PDF/DOCX/XLSX.")
                                        }
                                    },
                                    onFailure = { exErr ->
                                        "Inspected **${decision.displayName}** (${entries.size} entries) but extraction was blocked safely: ${exErr.message}"
                                    }
                                )
                            },
                            onFailure = { err -> "Could not inspect ZIP '${decision.displayName}': ${err.message}" }
                        )
                        withContext(Dispatchers.Main) {
                            appendChatSystemOrAssistant(
                                role = com.example.ai.agent.ChatRole.ASSISTANT,
                                text = msgText,
                                attachmentLabel = decision.displayName
                            )
                        }
                    } else if (copied != null) {
                        val fileReport = com.example.ai.workspace.UniversalFileInspector.inspect(copied)
                        withContext(Dispatchers.Main) {
                            _uiState.update {
                                it.copy(
                                    activeWorkspaceDir = copied.parentFile?.absolutePath,
                                    activeWorkspaceLabel = decision.displayName
                                )
                            }
                            appendChatSystemOrAssistant(
                                role = com.example.ai.agent.ChatRole.ASSISTANT,
                                text = buildString {
                                    appendLine("Imported **${decision.displayName}** (${fileReport.category}, ${fileReport.sizeBytes} bytes) safely into the workspace.")
                                    appendLine(fileReport.summary)
                                    if (fileReport.previewExcerpt.isNotBlank()) {
                                        appendLine()
                                        appendLine("```")
                                        appendLine(fileReport.previewExcerpt.take(1200))
                                        appendLine("```")
                                    }
                                    fileReport.limitationNote?.let { appendLine("\nNote: $it") }
                                },
                                attachmentLabel = decision.displayName
                            )
                        }
                    } else {
                        val guidance = capabilityAdminManager.buildFailureExplanation(
                            userRequest = "Open ${decision.displayName}",
                            understoodIntent = "Open ${decision.kind.label} inside a dedicated LibreDraw editor",
                            attemptedAction = "Check LibreDraw supported workspaces via ChatFileRouter",
                            succeededParts = listOf("Identified file type: ${decision.kind.label}"),
                            failedPart = "Could not copy file into workspace",
                            rootCause = decision.reason,
                            missingDependency = decision.requiredCapability,
                            requiredSteps = listOf("Re-select the file or convert to PDF/PNG"),
                            alternativeWorkflow = "Ask me to create a new editable DOCX, XLSX, PPTX, or PDF instead.",
                            nextStepForUser = "Select a readable file using the attachment button."
                        )
                        withContext(Dispatchers.Main) {
                            appendChatSystemOrAssistant(
                                role = com.example.ai.agent.ChatRole.ASSISTANT,
                                text = guidance,
                                isError = true
                            )
                        }
                    }
                }
            }
        }
    }

    fun extractTextIntoChat() {
        val page = _uiState.value.currentPage
        if (page == null) {
            appendChatSystemOrAssistant(
                role = com.example.ai.agent.ChatRole.ASSISTANT,
                text = "Open a PDF or scanned image first to extract text.",
                isError = true
            )
            return
        }
        val beforeIds = page.activeElements.filterIsInstance<PdfTextElement>().map { it.id }.toSet()
        runOcrOnScannedPage()
        viewModelScope.launch {
            ocrJob?.join()
            val updatedPage = _uiState.value.currentPage
            val extractedLines = updatedPage?.activeElements
                ?.filterIsInstance<PdfTextElement>()
                ?.filter { it.id !in beforeIds }
                ?.map { it.text.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
                .ifEmpty {
                    updatedPage?.activeElements
                        ?.filterIsInstance<PdfTextElement>()
                        ?.map { it.text.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
                }
            val combinedText = extractedLines.joinToString("\n").take(3000)
            _uiState.update { it.copy(lastExtractedOcrText = combinedText.ifBlank { null }) }
            val doc = _uiState.value.document
            if (doc != null) {
                persistActiveDocumentMemory(doc, _uiState.value.currentPageIndex, extractedTextSummary = combinedText)
            }
            val reply = if (combinedText.isNotBlank()) {
                buildString {
                    appendLine("**Text extraction complete** (${extractedLines.size} editable text layer(s) on page ${_uiState.value.currentPageIndex + 1}):")
                    appendLine()
                    appendLine(combinedText.take(1200))
                    if (combinedText.length > 1200) appendLine("\n…*(truncated in chat; full text kept as context)*")
                    appendLine()
                    appendLine("You can now ask me to summarize, translate, edit, or format any of these text layers.")
                }.trim()
            } else {
                "Text extraction finished, but no readable text was detected on this page. Original content remains unchanged."
            }
            appendChatSystemOrAssistant(
                role = com.example.ai.agent.ChatRole.ASSISTANT,
                text = reply
            )
        }
    }

    private fun appendChatSystemOrAssistant(
        role: com.example.ai.agent.ChatRole,
        text: String,
        isError: Boolean = false,
        attachmentLabel: String? = null
    ) {
        val msg = com.example.ai.agent.AiChatMessage(
            role = role,
            text = text,
            hasAttachment = attachmentLabel != null,
            attachmentLabel = attachmentLabel,
            isError = isError
        )
        _uiState.update { it.copy(chatMessages = it.chatMessages + msg) }
        persistCurrentChatSession()
    }

    private fun documentMemoryKey(doc: PdfDocumentModel): String =
        "${doc.sourceUri?.toString() ?: doc.title}|p${doc.pageCount}"

    private fun persistActiveDocumentMemory(
        doc: PdfDocumentModel,
        pageIndex: Int,
        extractedTextSummary: String? = null
    ) {
        val key = documentMemoryKey(doc)
        val existing = conversationMemory.getDocumentMemory(key)
        val page = doc.getPage(pageIndex)
        val snapshot = com.example.ai.agent.DocumentMemorySnapshot(
            documentKey = key,
            title = doc.title,
            uriString = doc.sourceUri?.toString(),
            sourceType = if (doc.isImageDocument) doc.sourceType.displayName else "PDF",
            pageCount = doc.pageCount,
            widthPt = page?.widthPt ?: 612f,
            heightPt = page?.heightPt ?: 792f,
            lastPageIndex = pageIndex,
            editingStateLabel = if (_uiState.value.hasUnsavedChanges) "Modified working copy" else "Original unmodified",
            extractedTextSummary = extractedTextSummary ?: existing?.extractedTextSummary.orEmpty(),
            detectedObjectsSummary = existing?.detectedObjectsSummary.orEmpty()
        )
        viewModelScope.launch(Dispatchers.IO) {
            conversationMemory.saveDocumentMemory(snapshot)
        }
    }

    private fun persistCurrentChatSession(titleOverride: String? = null) {
        val st = _uiState.value
        val sessionId = st.activeChatSessionId.ifBlank { UUID.randomUUID().toString() }
        val existing = conversationMemory.getSession(sessionId)
        val firstUserPrompt = st.chatMessages.firstOrNull { it.role == com.example.ai.agent.ChatRole.USER }?.text
        val resolvedTitle = titleOverride ?: existing?.title?.takeIf { it != "New Chat" }
            ?: firstUserPrompt?.take(36)?.trim()?.ifBlank { null }
            ?: "New Chat"
        val doc = st.document
        val session = com.example.ai.agent.ConversationSession(
            id = sessionId,
            title = resolvedTitle,
            createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            linkedDocumentKey = doc?.let { documentMemoryKey(it) } ?: existing?.linkedDocumentKey,
            linkedDocumentTitle = doc?.title ?: existing?.linkedDocumentTitle,
            taskContinuityNote = existing?.taskContinuityNote.orEmpty(),
            activeMode = st.activeChatMode.name,
            lastProviderUsed = st.lastActiveProviderLabel,
            messages = st.chatMessages
        )
        val opsSnapshot = st.chatOperationHistory
        if (st.activeChatSessionId != sessionId) {
            _uiState.update { it.copy(activeChatSessionId = sessionId) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            conversationMemory.upsertSession(session)
            conversationMemory.saveOperationsForSession(sessionId, opsSnapshot)
            val refreshed = conversationMemory.listSessions()
            _uiState.update { it.copy(chatSessions = refreshed) }
        }
    }

    private fun recordAdminAudit(
        operation: String,
        reason: String,
        level: com.example.ai.agent.AdminPermissionLevel,
        resources: String,
        approvalStatus: String,
        result: String,
        rollbackAvailable: Boolean
    ) {
        val entry = com.example.ai.agent.AdminAuditEntry(
            operation = operation,
            reason = reason,
            permissionLevel = level,
            resourcesAffected = resources,
            approvalStatus = approvalStatus,
            executionResult = result,
            rollbackAvailable = rollbackAvailable
        )
        capabilityAdminManager.recordAuditEntry(entry)
        _uiState.update { it.copy(adminAuditLog = capabilityAdminManager.getAuditLog()) }
    }

    fun cancelAiChatOperation() {
        aiChatJob?.cancel()
        ocrJob?.cancel()
        cancelAiProcessing()
        _uiState.update {
            it.copy(
                isAiChatBusy = false,
                aiChatProgressText = "",
                chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                    role = com.example.ai.agent.ChatRole.SYSTEM,
                    text = "Operation cancelled."
                )
            )
        }
    }

    fun dismissPendingAgentAction() {
        _uiState.update {
            it.copy(
                pendingAgentConfirmation = null,
                chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                    role = com.example.ai.agent.ChatRole.SYSTEM,
                    text = "Skipped pending action — no changes applied."
                )
            )
        }
    }

    fun confirmPendingAgentAction() {
        val pending = _uiState.value.pendingAgentConfirmation ?: return
        _uiState.update { it.copy(pendingAgentConfirmation = null, isAiChatBusy = true, aiChatProgressText = "Executing approved steps…") }
        aiChatJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val exec = withContext(Dispatchers.Main) {
                    aiAgent.executeSteps(
                        steps = pending.steps,
                        currentPageIndex = _uiState.value.currentPageIndex,
                        onStepProgress = { i, total, toolId ->
                            _uiState.update { it.copy(aiChatProgressText = "Running $toolId ($i/$total)…") }
                        }
                    )
                }
                val summaryMsg = buildExecutionFeedbackText(
                    baseMessage = pending.summary,
                    exec = exec
                )
                pending.steps.filter { it.toolId in setOf("validate_model_slot", "delete_page", "delete_element", "restore_original_background") }.forEach { step ->
                    val matchingRes = exec.stepResults.firstOrNull { it.toolId == step.toolId }
                    recordAdminAudit(
                        operation = step.toolId,
                        reason = step.rationale.ifBlank { "User-requested action" },
                        level = if (step.toolId == "validate_model_slot") {
                            com.example.ai.agent.AdminPermissionLevel.LEVEL_3_REPAIR_WITH_APPROVAL
                        } else {
                            com.example.ai.agent.AdminPermissionLevel.LEVEL_2_SAFE_OPERATION
                        },
                        resources = step.args.toString(),
                        approvalStatus = "APPROVED",
                        result = matchingRes?.summary ?: "Executed",
                        rollbackAvailable = step.toolId != "delete_page"
                    )
                }
                _uiState.update {
                    it.copy(
                        isAiChatBusy = false,
                        aiChatProgressText = "",
                        chatOperationHistory = (it.chatOperationHistory + exec.operationRecords).takeLast(40),
                        chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                            role = com.example.ai.agent.ChatRole.ASSISTANT,
                            text = summaryMsg,
                            loadedSkillIds = pending.loadedSkillIds,
                            executedSteps = exec.stepResults,
                            isError = exec.stoppedOnError
                        )
                    )
                }
                persistCurrentChatSession()
                refreshSkillsSnapshot()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAiChatBusy = false,
                        aiChatProgressText = "",
                        chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                            role = com.example.ai.agent.ChatRole.ASSISTANT,
                            text = "Execution failed: ${t.message ?: t.javaClass.simpleName}",
                            isError = true
                        )
                    )
                }
            }
        }
    }

    fun retryLastAiChatMessage() {
        val last = _uiState.value.lastChatUserPrompt ?: return
        sendAiChatMessage(last, allowDuplicate = true)
    }

    fun sendAiChatMessage(rawText: String, allowDuplicate: Boolean = false) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        if (_uiState.value.isAiChatBusy) {
            _uiState.update { it.copy(statusMessage = "AI assistant is already working on the previous request.") }
            return
        }
        val now = System.currentTimeMillis()
        val dedupKey = "${_uiState.value.currentPageIndex}:$text"
        if (!allowDuplicate && dedupKey == lastChatSentPromptKey && (now - lastChatSentTimeMs) < 3500L) {
            _uiState.update { it.copy(statusMessage = "Ignored duplicate message.") }
            return
        }
        lastChatSentPromptKey = dedupKey
        lastChatSentTimeMs = now

        val attachUri = _uiState.value.attachedChatImageUri
        val attachLabel = attachUri?.lastPathSegment
        val userMsg = com.example.ai.agent.AiChatMessage(
            role = com.example.ai.agent.ChatRole.USER,
            text = text,
            hasAttachment = attachUri != null,
            attachmentLabel = attachLabel
        )
        _uiState.update {
            it.copy(
                chatMessages = it.chatMessages + userMsg,
                lastChatUserPrompt = text,
                attachedChatImageUri = null,
                pendingAgentConfirmation = null,
                isAiChatBusy = true,
                aiChatProgressText = "Discovering relevant skills…"
            )
        }
        persistCurrentChatSession()

        aiChatJob = viewModelScope.launch(Dispatchers.IO) {
            var attachedBitmap: Bitmap? = null
            try {
                if (attachUri != null) {
                    attachedBitmap = decodeSampledAttachment(attachUri, maxEdgePx = 1280)
                }
                if (!skillRegistry.isDiscovered()) {
                    skillRegistry.discoverAllSkills()
                }
                val docSummary = buildDocumentContextSummary()
                val activeDocKey = _uiState.value.document?.let { documentMemoryKey(it) }
                val memorySummary = conversationMemory.buildPromptMemorySummary(
                    sessionId = _uiState.value.activeChatSessionId,
                    activeDocumentKey = activeDocKey
                )
                val capabilityInventory = capabilityAdminManager.buildLiveCapabilityInventory(
                    toolRegistry = toolRegistry,
                    skillRegistry = skillRegistry,
                    onnxManager = OnnxModelManager
                )
                val planResult = aiAgent.planTurn(
                    userMessage = text,
                    documentContextSummary = docSummary,
                    recentHistory = _uiState.value.chatMessages.dropLast(1),
                    recentOperations = _uiState.value.chatOperationHistory,
                    attachedImage = attachedBitmap,
                    memorySummary = memorySummary,
                    capabilityInventory = capabilityInventory,
                    activeMode = _uiState.value.activeChatMode,
                    overrideProvider = aiProviderConfigManager.getPreferredChatProvider(),
                    onSkillsLoaded = { loaded ->
                        val names = loaded.joinToString(", ") { it.manifest.name }
                        _uiState.update {
                            it.copy(aiChatProgressText = if (names.isNotBlank()) "Loaded skills: $names — planning…" else "Thinking with ${_uiState.value.activeChatMode.shortLabel} agent…")
                        }
                    }
                )

                val planPair = planResult.getOrElse { err ->
                    _uiState.update {
                        it.copy(
                            isAiChatBusy = false,
                            aiChatProgressText = "",
                            chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                                role = com.example.ai.agent.ChatRole.ASSISTANT,
                                text = err.message ?: "Could not reach Gemini AI.",
                                isError = true
                            )
                        )
                    }
                    return@launch
                }

                val (plan, loadedSkills) = planPair
                val loadedIds = loadedSkills.map { it.manifest.id }

                if (plan.needsClarification || plan.steps.isEmpty()) {
                    val replyText = if (plan.needsClarification && plan.clarificationQuestion.isNotBlank()) {
                        plan.clarificationQuestion
                    } else {
                        plan.assistantMessage
                    }
                    _uiState.update {
                        it.copy(
                            isAiChatBusy = false,
                            aiChatProgressText = "",
                            lastActiveProviderLabel = plan.providerUsed ?: it.lastActiveProviderLabel,
                            chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                                role = com.example.ai.agent.ChatRole.ASSISTANT,
                                text = replyText,
                                loadedSkillIds = loadedIds,
                                providerUsed = plan.providerUsed,
                                usedFallback = plan.usedFallback
                            )
                        )
                    }
                    persistCurrentChatSession()
                    refreshSkillsSnapshot()
                    return@launch
                }

                // Check destructive confirmation gate
                if (aiAgent.planRequiresConfirmation(plan)) {
                    val stepDesc = plan.steps.joinToString(", ") { it.toolId }
                    _uiState.update {
                        it.copy(
                            isAiChatBusy = false,
                            aiChatProgressText = "",
                            pendingAgentConfirmation = com.example.ai.agent.PendingAgentConfirmation(
                                summary = "${plan.assistantMessage}\nPlanned actions: $stepDesc",
                                steps = plan.steps,
                                loadedSkillIds = loadedIds,
                                originalUserPrompt = text
                            ),
                            chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                                role = com.example.ai.agent.ChatRole.ASSISTANT,
                                text = "${plan.assistantMessage} Please confirm before applying: $stepDesc.",
                                loadedSkillIds = loadedIds,
                                awaitingConfirmation = true
                            )
                        )
                    }
                    refreshSkillsSnapshot()
                    return@launch
                }

                val exec = withContext(Dispatchers.Main) {
                    aiAgent.executeSteps(
                        steps = plan.steps,
                        currentPageIndex = _uiState.value.currentPageIndex,
                        onStepProgress = { i, total, toolId ->
                            _uiState.update { it.copy(aiChatProgressText = "Running $toolId ($i/$total)…") }
                        }
                    )
                }

                val genPaths = exec.stepResults
                    .filter { it.success && it.toolId in setOf("create_document_file", "create_zip_archive") }
                    .mapNotNull { res -> runCatching { org.json.JSONObject(res.dataJson).optString("filePath").takeIf(String::isNotBlank) }.getOrNull() }
                val replyText = buildExecutionFeedbackText(plan.assistantMessage, exec)
                _uiState.update {
                    it.copy(
                        isAiChatBusy = false,
                        aiChatProgressText = "",
                        lastActiveProviderLabel = plan.providerUsed ?: it.lastActiveProviderLabel,
                        chatOperationHistory = (it.chatOperationHistory + exec.operationRecords).takeLast(40),
                        chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                            role = com.example.ai.agent.ChatRole.ASSISTANT,
                            text = replyText,
                            loadedSkillIds = loadedIds,
                            executedSteps = exec.stepResults,
                            isError = exec.stoppedOnError,
                            providerUsed = plan.providerUsed,
                            usedFallback = plan.usedFallback,
                            generatedFiles = genPaths
                        )
                    )
                }
                persistCurrentChatSession()
                refreshSkillsSnapshot()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAiChatBusy = false,
                        aiChatProgressText = "",
                        chatMessages = it.chatMessages + com.example.ai.agent.AiChatMessage(
                            role = com.example.ai.agent.ChatRole.ASSISTANT,
                            text = "AI Chat error: ${t.message ?: t.javaClass.simpleName}",
                            isError = true
                        )
                    )
                }
            } finally {
                attachedBitmap?.recycle()
            }
        }
    }

    private fun buildExecutionFeedbackText(
        baseMessage: String,
        exec: com.example.ai.agent.AgentExecutionSummary
    ): String {
        val sb = StringBuilder(baseMessage.trim())
        val richData = exec.stepResults.filter {
            it.toolId in setOf(
                "search_github", "inspect_github_repo", "search_huggingface",
                "search_web", "search_pinterest", "inspect_app_capabilities",
                "diagnose_ai_models", "inspect_pdf_rendering", "get_admin_audit_log"
            ) && it.dataJson.isNotBlank()
        }
        richData.forEach { step ->
            sb.append("\n\n").append(step.dataJson.take(3500))
        }
        if (exec.stoppedOnError) {
            val failed = exec.stepResults.lastOrNull { !it.success }
            if (failed != null) {
                sb.append("\n\nStopped at **`${failed.toolId}`**: ${failed.summary}")
            }
        } else if (exec.requiresPreviewApproval) {
            sb.append("\n\nPreview started — review and **Accept** or **Reject** when ready.")
        }
        return sb.toString()
    }

    private fun buildDocumentContextSummary(): String {
        val st = _uiState.value
        val doc = st.document ?: return "No document open."
        val page = st.currentPage
        return buildString {
            appendLine("Document: '${doc.title}' (${doc.pageCount} page(s), imageDoc=${doc.isImageDocument})")
            appendLine("Active Page: ${st.currentPageIndex + 1}/${doc.pageCount}, scanned=${st.isScannedPage}, canUndo=${st.canUndo}, canRedo=${st.canRedo}, pendingPreview=${st.pendingAiPreviewTitle ?: "none"}")
            if (page != null) {
                val hasRaster = (page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap) != null
                appendLine("Page Size: ${page.widthPt}x${page.heightPt} pt, activeElements=${page.activeElements.size}, hasRasterBackground=$hasRaster")
                if (st.selectedElementIds.isNotEmpty()) {
                    appendLine("Selected IDs: ${st.selectedElementIds.joinToString(", ")}")
                }
                page.activeElements.take(35).forEach { el ->
                    val extra = when (el) {
                        is PdfTextElement -> " text=\"${el.text.take(60)}\" size=${el.fontSizePt}pt"
                        is PdfImageElement -> " img(fit=${el.fitMode.name})"
                        is PdfTableElement -> " table(${el.rows}x${el.cols})"
                        is PdfShapeElement -> " shape(${el.shapeType.name})"
                    }
                    appendLine("  - id=${el.id} type=${el.layerCategory.name} bounds=(${el.bounds.left.toInt()},${el.bounds.top.toInt()},${el.bounds.width.toInt()}x${el.bounds.height.toInt()})$extra")
                }
            }
            st.lastExtractedOcrText?.takeIf { it.isNotBlank() }?.let { ocr ->
                appendLine("Extracted OCR text on current page:\n${ocr.take(800)}")
            }
        }.trim()
    }

    private fun parseHexColorArgb(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim()
        return runCatching { android.graphics.Color.parseColor(clean).toLong() and 0xFFFFFFFFL }.getOrNull()
    }

    private fun applyColorMatrixToBitmap(
        src: Bitmap,
        brightness: Float,
        contrast: Float,
        saturation: Float
    ): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val cm = android.graphics.ColorMatrix()
        cm.setSaturation(saturation.coerceIn(0f, 2f))
        val c = contrast.coerceIn(0.2f, 2.5f)
        val b = (brightness.coerceIn(-1f, 1f) * 255f)
        val translate = (-0.5f * c + 0.5f) * 255f + b
        val bcMatrix = android.graphics.ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(bcMatrix)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun decodeSampledAttachment(uri: Uri, maxEdgePx: Int): Bitmap? = runCatching {
        val cr = getApplication<Application>().contentResolver
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > maxEdgePx * 2) {
            sample *= 2
        }
        val opts = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        cr.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, opts)
        }
    }.getOrNull()

    private fun applySharpenKernelToBitmap(src: Bitmap, strength: Float): Bitmap {
        val maxEdge = 1600
        val scale = if (maxOf(src.width, src.height) > maxEdge) {
            maxEdge.toFloat() / maxOf(src.width, src.height).toFloat()
        } else 1f
        val work = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                src,
                (src.width * scale).toInt().coerceAtLeast(3),
                (src.height * scale).toInt().coerceAtLeast(3),
                true
            )
        } else src
        val w = work.width
        val h = work.height
        val inPx = IntArray(w * h)
        val outPx = IntArray(w * h)
        work.getPixels(inPx, 0, w, 0, 0, w, h)
        val k = strength.coerceIn(0.2f, 3.0f)
        val centerWeight = 1f + 4f * k
        for (y in 0 until h) {
            val rowOff = y * w
            if (y == 0 || y == h - 1) {
                System.arraycopy(inPx, rowOff, outPx, rowOff, w)
                continue
            }
            for (x in 0 until w) {
                val idx = rowOff + x
                if (x == 0 || x == w - 1) {
                    outPx[idx] = inPx[idx]
                    continue
                }
                val c = inPx[idx]
                val n = inPx[idx - w]
                val s = inPx[idx + w]
                val l = inPx[idx - 1]
                val r = inPx[idx + 1]
                val a = (c ushr 24) and 0xFF
                val red = (centerWeight * ((c ushr 16) and 0xFF) - k * (((n ushr 16) and 0xFF) + ((s ushr 16) and 0xFF) + ((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF))).toInt().coerceIn(0, 255)
                val grn = (centerWeight * ((c ushr 8) and 0xFF) - k * (((n ushr 8) and 0xFF) + ((s ushr 8) and 0xFF) + ((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF))).toInt().coerceIn(0, 255)
                val blu = (centerWeight * (c and 0xFF) - k * ((n and 0xFF) + (s and 0xFF) + (l and 0xFF) + (r and 0xFF))).toInt().coerceIn(0, 255)
                outPx[idx] = (a shl 24) or (red shl 16) or (grn shl 8) or blu
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPx, 0, w, 0, 0, w, h)
        if (work !== src) work.recycle()
        return out
    }

    private fun applyAutoEnhanceToBitmap(src: Bitmap): Bitmap {
        val colorBalanced = applyColorMatrixToBitmap(
            src = src,
            brightness = 0.03f,
            contrast = 1.12f,
            saturation = 1.10f
        )
        val sharpened = applySharpenKernelToBitmap(colorBalanced, strength = 0.35f)
        if (sharpened !== colorBalanced) colorBalanced.recycle()
        return sharpened
    }

    private fun buildToolHost(): com.example.ai.tools.LibreDrawToolHost = object : com.example.ai.tools.LibreDrawToolHost {
        override fun currentDocument(): PdfDocumentModel? = _uiState.value.document
        override fun currentPageIndex(): Int = _uiState.value.currentPageIndex
        override fun currentPage(): PdfPageModel? = _uiState.value.currentPage
        override fun selectedElementIds(): Set<String> = _uiState.value.selectedElementIds
        override fun isScannedPage(): Boolean = _uiState.value.isScannedPage
        override fun hasPendingPreview(): Boolean = _uiState.value.pendingAiPreviewTitle != null
        override fun lastStatusMessage(): String? = _uiState.value.statusMessage
        override fun lastVisualDiffSummary(): String? = _uiState.value.lastVisualDiffReport?.summary
        override fun canUndo(): Boolean = _uiState.value.canUndo
        override fun canRedo(): Boolean = _uiState.value.canRedo

        override fun navigatePage(pageIndex: Int): Boolean {
            val count = _uiState.value.document?.pageCount ?: return false
            if (pageIndex !in 0 until count) return false
            selectPage(pageIndex, requestScroll = true)
            return true
        }

        override fun searchDocument(query: String, caseSensitive: Boolean): List<String> {
            val doc = _uiState.value.document ?: return emptyList()
            val hits = PdfToolsEngine.search(doc, query, caseSensitive)
            _uiState.update { it.copy(searchHits = hits) }
            return hits.map { "p${it.pageIndex + 1} id=${it.elementId}: ${it.previewSnippet}" }
        }

        override fun extractText(allPages: Boolean): String {
            val doc = _uiState.value.document ?: return ""
            val pages = if (allPages) doc.pages else listOfNotNull(_uiState.value.currentPage)
            return buildString {
                pages.forEach { p ->
                    val texts = p.activeElements.filterIsInstance<PdfTextElement>().map { it.text.trim() }.filter { it.isNotEmpty() }
                    if (texts.isNotEmpty()) {
                        if (allPages) appendLine("--- Page ${p.pageIndex + 1} ---")
                        texts.forEach { appendLine(it) }
                    }
                }
            }.trim()
        }

        override fun compareWithOriginal(): String {
            this@PdfEditorViewModel.compareWithOriginal()
            return _uiState.value.comparisonResult?.summary ?: (_uiState.value.statusMessage ?: "Compared with original document.")
        }

        override fun selectElement(elementId: String?): Boolean {
            if (elementId == null) {
                selectObject(null)
                return true
            }
            val exists = _uiState.value.currentPage?.findElementById(elementId) != null
            if (!exists) return false
            selectObject(elementId, isToggle = false)
            return true
        }

        override fun selectAllElements() = this@PdfEditorViewModel.selectAllElements()
        override fun invertSelection() = this@PdfEditorViewModel.invertSelection()
        override fun selectByCategory(category: LayerCategory) = this@PdfEditorViewModel.selectByCategory(category)

        override fun insertText(
            text: String,
            xPt: Float?,
            yPt: Float?,
            fontSizePt: Float?,
            colorHex: String?,
            fontFamily: String?,
            bold: Boolean?,
            italic: Boolean?,
            alignment: TextAlignment?
        ): String? {
            val page = _uiState.value.currentPage ?: return null
            val doc = _uiState.value.document ?: return null
            pushUndo()
            val maxZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
            val cx = (xPt ?: (page.widthPt * 0.2f)).coerceIn(8f, (page.widthPt - 40f).coerceAtLeast(8f))
            val cy = (yPt ?: (page.heightPt * 0.25f)).coerceIn(8f, (page.heightPt - 40f).coerceAtLeast(8f))
            val fSize = (fontSizePt ?: 14f).coerceIn(6f, 144f)
            val color = parseHexColorArgb(colorHex) ?: 0xFF0F172AL
            val newText = PdfTextElement(
                pageIndex = page.pageIndex,
                bounds = PdfRect.fromLtwh(cx, cy, (page.widthPt * 0.5f).coerceAtLeast(160f), (fSize * 2.2f).coerceAtLeast(28f)),
                zIndex = maxZ,
                isModified = true,
                name = "AI Text",
                origin = ElementOrigin.VIRTUAL_OVERLAY,
                text = text,
                fontFamily = fontFamily ?: "Arial",
                fontSizePt = fSize,
                isBold = bold ?: false,
                isItalic = italic ?: false,
                alignment = alignment ?: TextAlignment.LEFT,
                colorArgb = color
            )
            _uiState.update {
                it.copy(
                    isReaderMode = false,
                    document = doc.withUpdatedPage(page.withAddedElement(newText)),
                    selectedElementIds = setOf(newText.id),
                    hasUnsavedChanges = true,
                    statusMessage = "Inserted text '$text'"
                )
            }
            return newText.id
        }

        override fun replaceText(elementId: String, newText: String): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) as? PdfTextElement ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            val doc = _uiState.value.document ?: return false
            pushUndo()
            val updated = elem.copy(text = newText, isModified = true)
            _uiState.update {
                it.copy(
                    isReaderMode = false,
                    document = doc.withUpdatedPage(page.withUpdatedElement(updated)),
                    selectedElementIds = setOf(elementId),
                    hasUnsavedChanges = true,
                    statusMessage = "Updated text"
                )
            }
            return true
        }

        override fun formatText(
            elementId: String,
            fontSizePt: Float?,
            colorHex: String?,
            bold: Boolean?,
            italic: Boolean?,
            alignment: TextAlignment?,
            fontFamily: String?,
            underline: Boolean?,
            lineSpacingMultiplier: Float?
        ): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) as? PdfTextElement ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            selectObject(elementId, isToggle = false)
            updateTextFormatting(
                fontFamily = fontFamily,
                fontSizePt = fontSizePt,
                isBold = bold,
                isItalic = italic,
                isUnderline = underline,
                colorArgb = parseHexColorArgb(colorHex),
                alignment = alignment,
                lineSpacingMultiplier = lineSpacingMultiplier
            )
            return true
        }

        override fun cleanTextBackground(elementId: String?): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val hasRaster = (page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap) != null
            if (!hasRaster) return false
            if (elementId != null) {
                val target = page.findElementById(elementId) as? PdfTextElement ?: return false
                if (page.isEffectivelyLocked(target)) return false
                selectObject(elementId, isToggle = false)
            } else if (_uiState.value.singleSelectedElement !is PdfTextElement) {
                return false
            }
            cleanBackgroundBehindSelectedText()
            return true
        }

        override fun moveResizeElement(
            elementId: String,
            xPt: Float?,
            yPt: Float?,
            widthPt: Float?,
            heightPt: Float?,
            rotationDeg: Float?
        ): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            selectObject(elementId, isToggle = false)
            updateElementGeometry(left = xPt, top = yPt, width = widthPt, height = heightPt, rotation = rotationDeg)
            return true
        }

        override fun flipElement(elementId: String, horizontal: Boolean): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            selectObject(elementId, isToggle = false)
            if (horizontal) flipSelectedHorizontal() else flipSelectedVertical()
            return true
        }

        override fun updateShape(
            elementId: String,
            shapeType: ShapeType?,
            fillColorHex: String?,
            strokeColorHex: String?,
            strokeWidthPt: Float?,
            clearFill: Boolean
        ): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) as? PdfShapeElement ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            selectObject(elementId, isToggle = false)
            updateShapeProperties(
                shapeType = shapeType,
                fillColorArgb = parseHexColorArgb(fillColorHex),
                strokeColorArgb = parseHexColorArgb(strokeColorHex),
                strokeWidthPt = strokeWidthPt,
                clearFill = clearFill
            )
            return true
        }

        override fun duplicateElement(elementId: String): String? {
            val page = _uiState.value.currentPage ?: return null
            if (page.findElementById(elementId) == null) return null
            val beforeIds = page.activeElements.map { it.id }.toSet()
            duplicateElementById(elementId)
            val afterIds = _uiState.value.currentPage?.activeElements?.map { it.id }?.toSet().orEmpty()
            return (afterIds - beforeIds).firstOrNull()
        }

        override fun deleteElement(elementId: String): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            deleteElementById(elementId)
            return true
        }

        override fun restoreDeletedElement(elementId: String?): String? {
            val page = _uiState.value.currentPage ?: return null
            val target = if (elementId != null) {
                page.deletedElements.firstOrNull { it.id == elementId }
            } else {
                page.deletedElements.firstOrNull()
            } ?: return null
            this@PdfEditorViewModel.restoreDeletedElement(target.id)
            return target.id
        }

        override fun changeOpacity(elementId: String, opacity: Float): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            selectObject(elementId, isToggle = false)
            updateElementOpacity(opacity)
            return true
        }

        override fun reorderLayer(elementId: String, direction: String): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            selectObject(elementId, isToggle = false)
            when (direction.uppercase()) {
                "FRONT" -> bringToFront()
                "BACK" -> sendToBack()
                "FORWARD" -> bringForward()
                "BACKWARD" -> sendBackward()
                else -> return false
            }
            return true
        }

        override fun adjustImage(elementId: String, brightness: Float?, contrast: Float?, saturation: Float?): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) as? PdfImageElement ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            val src = elem.bitmap ?: return false
            val adjusted = applyColorMatrixToBitmap(
                src = src,
                brightness = brightness ?: 0f,
                contrast = contrast ?: 1f,
                saturation = saturation ?: 1f
            )
            pushUndo()
            val updated = elem.copy(bitmap = adjusted, isModified = true, isReplaced = true)
            updateElementInCurrentPage(updated, pushToUndo = false)
            return true
        }

        override fun sharpenImage(elementId: String, strength: Float): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) as? PdfImageElement ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            val src = elem.bitmap ?: return false
            val sharpened = applySharpenKernelToBitmap(src, strength)
            pushUndo()
            val updated = elem.copy(bitmap = sharpened, isModified = true, isReplaced = true)
            updateElementInCurrentPage(updated, pushToUndo = false)
            return true
        }

        override fun enhanceImage(elementId: String): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val elem = page.findElementById(elementId) as? PdfImageElement ?: return false
            if (page.isEffectivelyLocked(elem)) return false
            val src = elem.bitmap ?: return false
            val enhanced = applyAutoEnhanceToBitmap(src)
            pushUndo()
            val updated = elem.copy(bitmap = enhanced, isModified = true, isReplaced = true)
            updateElementInCurrentPage(updated, pushToUndo = false)
            return true
        }

        override fun exportTransparentPng(elementId: String?): String? {
            val page = _uiState.value.currentPage ?: return null
            val img = if (elementId != null) {
                page.findElementById(elementId) as? PdfImageElement
            } else {
                _uiState.value.singleSelectedElement as? PdfImageElement
            } ?: return null
            val bmp = img.bitmap ?: return null
            return runCatching {
                val context = getApplication<Application>()
                val outDir = File(context.cacheDir, "extracted_pngs").apply { mkdirs() }
                val safeName = img.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outFile = File(outDir, "${safeName}_${System.currentTimeMillis()}.png")
                val bytes = ObjectSegmentationEngine.encodeTransparentPng(bmp, img.alphaMaskBitmap)
                FileOutputStream(outFile).use { it.write(bytes) }
                _uiState.update { it.copy(statusMessage = "Saved transparent PNG: ${outFile.name}") }
                outFile.name
            }.getOrNull()
        }

        override fun editTableCell(elementId: String, row: Int, col: Int, text: String): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val table = page.findElementById(elementId) as? PdfTableElement ?: return false
            if (page.isEffectivelyLocked(table)) return false
            if (row !in 0 until table.rows || col !in 0 until table.cols) return false
            selectObject(elementId, isToggle = false)
            selectTableCell(row, col)
            updateSelectedTableCellText(row, col, text)
            return true
        }

        override fun modifyTableStructure(elementId: String, operation: String, row: Int?, col: Int?): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val table = page.findElementById(elementId) as? PdfTableElement ?: return false
            if (page.isEffectivelyLocked(table)) return false
            selectObject(elementId, isToggle = false)
            val r = (row ?: 0).coerceIn(0, (table.rows - 1).coerceAtLeast(0))
            val c = (col ?: 0).coerceIn(0, (table.cols - 1).coerceAtLeast(0))
            selectTableCell(r, c)
            when (operation.uppercase()) {
                "INSERT_ROW" -> insertSelectedTableRow()
                "DELETE_ROW" -> deleteSelectedTableRow()
                "INSERT_COL" -> insertSelectedTableColumn()
                "DELETE_COL" -> deleteSelectedTableColumn()
                "MERGE_RIGHT" -> mergeSelectedTableCellRight()
                "MERGE_DOWN" -> mergeSelectedTableCellDown()
                "SPLIT" -> splitSelectedTableCell()
                else -> return false
            }
            return true
        }

        override fun alignSelected(mode: AlignMode) = this@PdfEditorViewModel.alignSelected(mode)
        override fun groupSelected() = this@PdfEditorViewModel.groupSelected()
        override fun ungroupSelected() = this@PdfEditorViewModel.ungroupSelected()
        override fun toggleLockSelected() = this@PdfEditorViewModel.toggleLockSelected()

        override fun setPageBackgroundColor(colorHex: String?, applyToAllPages: Boolean) {
            this@PdfEditorViewModel.setPageBackgroundColor(parseHexColorArgb(colorHex), applyToAllPages)
        }

        override fun setBackgroundBlur(radiusPx: Float) = this@PdfEditorViewModel.setBackgroundBlur(radiusPx)
        override fun setTransparentBackground(transparent: Boolean) = this@PdfEditorViewModel.setTransparentBackground(transparent)
        override fun restoreOriginalBackground(applyToAllPages: Boolean) = this@PdfEditorViewModel.restoreOriginalBackground(applyToAllPages)

        override fun removeBackground(targetColorHex: String?): Boolean {
            val page = _uiState.value.currentPage ?: return false
            val hasImg = _uiState.value.singleSelectedElement is PdfImageElement ||
                (page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap) != null
            if (!hasImg) return false
            runRemoveBackgroundOnSelectedOrPage(parseHexColorArgb(targetColorHex))
            return true
        }

        override fun changeRemovedBgColor(colorHex: String?) {
            changeRemovedBackgroundColor(parseHexColorArgb(colorHex))
        }

        override fun rotatePage(deltaDegrees: Int) = rotateCurrentPage(deltaDegrees)
        override fun cropPage(insetFraction: Float) = cropCurrentPage(insetFraction)
        override fun duplicatePage() = duplicateCurrentPage()

        override fun deletePage(): Boolean {
            val count = _uiState.value.document?.pageCount ?: return false
            if (count <= 1) return false
            deleteCurrentPage()
            return true
        }

        override fun saveDocument() = this@PdfEditorViewModel.saveDocument()
        override fun exportPdf() = exportDocument()

        override suspend fun runOcr(): com.example.ai.tools.ToolExecutionResult {
            val avail = toolRegistry.checkAvailability("run_ocr")
            val page = _uiState.value.currentPage
                ?: return com.example.ai.tools.ToolExecutionResult("run_ocr", false, "No active page.", errorCode = "NO_PAGE")
            val hasRaster = currentRasterBackground(page) != null
            if (!hasRaster) {
                return com.example.ai.tools.ToolExecutionResult("run_ocr", false, "No raster image on this page to OCR.", errorCode = "NO_RASTER")
            }
            val beforeCount = page.activeElements.count { it is PdfTextElement }
            runOcrOnScannedPage()
            ocrJob?.join()
            val afterCount = _uiState.value.currentPage?.activeElements?.count { it is PdfTextElement } ?: beforeCount
            val added = (afterCount - beforeCount).coerceAtLeast(0)
            val status = _uiState.value.statusMessage ?: "OCR completed"
            return com.example.ai.tools.ToolExecutionResult(
                toolId = "run_ocr",
                success = true,
                summary = "$status ($added new text layer(s) added).",
                backendUsed = avail.activeBackend
            )
        }

        private suspend fun awaitActiveAiTool(
            toolId: String,
            fallbackLabel: String,
            launch: () -> Unit
        ): com.example.ai.tools.ToolExecutionResult {
            val avail = toolRegistry.checkAvailability(toolId)
            val page = _uiState.value.currentPage
                ?: return com.example.ai.tools.ToolExecutionResult(toolId, false, "No active page.", errorCode = "NO_PAGE")
            if (currentRasterBackground(page) == null && toolId != "run_smart_reconstruct") {
                return com.example.ai.tools.ToolExecutionResult(toolId, false, "No raster imagery on this page.", errorCode = "NO_RASTER")
            }
            val prevJob = activeAiJob
            launch()
            val launchedJob = activeAiJob
            if (launchedJob != null && launchedJob !== prevJob) {
                launchedJob.join()
            }
            val orchState = _uiState.value.orchestratorState
            val msg = _uiState.value.statusMessage ?: "$fallbackLabel completed."
            val failed = orchState.lastError != null
            return com.example.ai.tools.ToolExecutionResult(
                toolId = toolId,
                success = !failed,
                summary = orchState.lastError ?: msg,
                backendUsed = orchState.lastBackendSummary.ifBlank { avail.activeBackend },
                requiresUserPreview = !failed && _uiState.value.pendingAiPreviewTitle != null,
                errorCode = if (failed) "AI_ENGINE_ERROR" else null
            )
        }

        override suspend fun runMagicDetect() = awaitActiveAiTool("run_magic_detect", "Object detection") {
            this@PdfEditorViewModel.runMagicDetect()
        }

        override suspend fun runMagicText() = awaitActiveAiTool("run_magic_text", "Magic text extraction") {
            this@PdfEditorViewModel.runMagicText()
        }

        override suspend fun runMagicSeparation() = awaitActiveAiTool("run_magic_separation", "Foreground separation") {
            this@PdfEditorViewModel.runMagicSeparation()
        }

        override suspend fun runMagicBackground() = awaitActiveAiTool("run_magic_background", "Background reconstruction") {
            this@PdfEditorViewModel.runMagicBackground()
        }

        override suspend fun runSmartReconstruct() = awaitActiveAiTool("run_smart_reconstruct", "Smart reconstruction") {
            runSmartDocumentReconstruct()
        }

        override suspend fun runGeminiPosterRebuild() = awaitActiveAiTool("run_gemini_poster_rebuild", "Gemini poster rebuild") {
            runGeminiJsonPosterRebuild()
        }

        override suspend fun runOfflineVisualRebuild() = awaitActiveAiTool("run_offline_visual_rebuild", "Offline visual rebuild") {
            runLocalVisualPosterRebuild()
        }

        override fun runVisualDiffQa(): String {
            runVisualDiffValidation()
            return "Ran visual diff validation"
        }

        override fun setMagicToolMode(mode: MagicToolMode) = this@PdfEditorViewModel.setMagicToolMode(mode)

        override fun undo(): Boolean {
            if (!_uiState.value.canUndo) return false
            this@PdfEditorViewModel.undo()
            return true
        }

        override fun redo(): Boolean {
            if (!_uiState.value.canRedo) return false
            this@PdfEditorViewModel.redo()
            return true
        }

        override fun acceptPreview(): Boolean {
            if (_uiState.value.pendingAiPreviewTitle == null) return false
            acceptAiPreview()
            return true
        }

        override fun rejectPreview(): Boolean {
            if (_uiState.value.pendingAiPreviewTitle == null) return false
            rejectAiPreview()
            return true
        }

        // --- Self-awareness, Admin (Levels 1-4), Navigation, Preferences & Online Research ---

        override fun inspectAppCapabilities(): String {
            val inv = capabilityAdminManager.buildLiveCapabilityInventory(
                toolRegistry = toolRegistry,
                skillRegistry = skillRegistry,
                onnxManager = OnnxModelManager
            )
            recordAdminAudit(
                operation = "inspect_app_capabilities",
                reason = "Read live app capability inventory",
                level = com.example.ai.agent.AdminPermissionLevel.LEVEL_1_READ_EXPLAIN,
                resources = "Screens, tools, skills, ONNX slots",
                approvalStatus = "AUTO_ALLOWED",
                result = "OK",
                rollbackAvailable = false
            )
            return inv
        }

        override fun diagnoseAiModels(): String {
            val report = buildString {
                appendLine("**AI Engines & ONNX Slot Diagnostics**")
                appendLine("- ONNX Runtime available: ${OnnxModelManager.isOrtRuntimeAvailable()}")
                OnnxModelSlot.entries.forEach { slot ->
                    val installed = OnnxModelManager.isModelInstalled(slot)
                    val ready = OnnxModelManager.isModelReady(slot)
                    val dictInfo = if (slot == OnnxModelSlot.PADDLE_OCR_REC) {
                        " | Dictionary: ${if (OnnxModelManager.hasPaddleOcrDictionary()) "OK" else "MISSING"}"
                    } else ""
                    appendLine("- **${slot.displayName}**: ${when { ready -> "READY"; installed -> "INSTALLED (unvalidated)"; else -> "MISSING" }}$dictInfo")
                }
                appendLine("- Fallback engines: ML Kit Text Recognition (OCR), OpenCV GrabCut/Telea (segmentation & inpainting).")
            }.trim()
            recordAdminAudit(
                operation = "diagnose_ai_models",
                reason = "Inspect ONNX & fallback AI engines",
                level = com.example.ai.agent.AdminPermissionLevel.LEVEL_1_READ_EXPLAIN,
                resources = "ONNX model slots",
                approvalStatus = "AUTO_ALLOWED",
                result = "OK",
                rollbackAvailable = false
            )
            return report
        }

        override fun inspectPdfRendering(): String {
            val page = _uiState.value.currentPage ?: return "No active page open."
            val textElems = page.activeElements.filterIsInstance<PdfTextElement>()
            val invisibleCount = textElems.count { it.isInvisibleOcrLayer }
            val semiTransCount = textElems.count { it.opacity < 0.99f }
            val colorSet = textElems.map { "#%06X".format(0xFFFFFF and it.colorArgb.toInt()) }.distinct().take(10)
            val rotatedImgs = page.activeElements.filterIsInstance<PdfImageElement>().count { kotlin.math.abs(it.rotation) > 0.1f }
            val tables = page.activeElements.filterIsInstance<PdfTableElement>().size
            return buildString {
                appendLine("**Page ${_uiState.value.currentPageIndex + 1} Rendering Diagnostics**")
                appendLine("- Dimensions: ${page.widthPt.toInt()}×${page.heightPt.toInt()} pt | Scanned: ${page.isScannedPage}")
                appendLine("- Text layers: ${textElems.size} (invisible OCR: $invisibleCount, semi-transparent: $semiTransCount)")
                appendLine("- Distinct text colors: ${if (colorSet.isEmpty()) "none" else colorSet.joinToString(", ")}")
                appendLine("- Rotated images: $rotatedImgs | Tables: $tables")
                appendLine("- Working copy modified: ${_uiState.value.hasUnsavedChanges}")
            }.trim()
        }

        override fun getAdminAuditLog(): String {
            val log = capabilityAdminManager.getAuditLog(12)
            if (log.isEmpty()) return "Admin audit log is currently empty."
            return buildString {
                appendLine("**Recent Admin Audit Log (${log.size} entries)**")
                log.forEach { e ->
                    appendLine("- [${e.permissionLevel.level}] **${e.operation}** (${e.approvalStatus}) — ${e.executionResult}")
                }
            }.trim()
        }

        override fun refreshServices(): String {
            val context = getApplication<Application>()
            val savedManifestUrl = AiModelPackageManager.getConfiguredManifestUrl(context)
            refreshDashboardLists()
            _uiState.update {
                it.copy(
                    onnxModelStatuses = OnnxModelManager.getAllModelStatuses(downloadAvailable = savedManifestUrl.isNotBlank()),
                    localAiProviders = localAiProviderManager.getAllConfigs()
                )
            }
            viewModelScope.launch(Dispatchers.IO) {
                skillRegistry.discoverAllSkills()
                refreshSkillsSnapshot()
            }
            recordAdminAudit(
                operation = "refresh_services",
                reason = "Reload skills, ONNX statuses, and dashboard lists",
                level = com.example.ai.agent.AdminPermissionLevel.LEVEL_2_SAFE_OPERATION,
                resources = "SkillRegistry, OnnxModelManager, Recents",
                approvalStatus = "AUTO_ALLOWED",
                result = "Refreshed cleanly",
                rollbackAvailable = true
            )
            return "Refreshed skills registry, ONNX model statuses, and recent files."
        }

        override fun clearTempCache(): String {
            val freedBytes = capabilityAdminManager.clearSafeTempCache(getApplication<Application>().cacheDir)
            val kb = freedBytes / 1024L
            val msg = "Cleared safe temporary cache (${kb} KB freed). Original documents, models, and memory kept intact."
            recordAdminAudit(
                operation = "clear_temp_cache",
                reason = "Free temporary cache safely",
                level = com.example.ai.agent.AdminPermissionLevel.LEVEL_2_SAFE_OPERATION,
                resources = "App temp cache files only",
                approvalStatus = "AUTO_ALLOWED",
                result = "${kb} KB freed",
                rollbackAvailable = false
            )
            return msg
        }

        override fun validateModelSlot(slotName: String): com.example.ai.tools.ToolExecutionResult {
            val slot = OnnxModelSlot.entries.firstOrNull { it.name.equals(slotName, ignoreCase = true) }
                ?: return com.example.ai.tools.ToolExecutionResult(
                    toolId = "validate_model_slot",
                    success = false,
                    summary = "Unknown ONNX slot '$slotName'.",
                    errorCode = "BAD_SLOT"
                )
            val info = OnnxModelManager.validateAndSmokeTestModel(slot)
            _uiState.update {
                it.copy(onnxModelStatuses = OnnxModelManager.getAllModelStatuses(downloadAvailable = it.remoteManifestUrl.isNotBlank()))
            }
            val msg = if (info.valid && info.smokeTestPassed) {
                "${slot.displayName} validated and passed smoke test."
            } else {
                "${slot.displayName} validation failed: ${info.error ?: "check weights/dictionary"}"
            }
            return com.example.ai.tools.ToolExecutionResult(
                toolId = "validate_model_slot",
                success = info.valid && info.smokeTestPassed,
                summary = msg,
                backendUsed = "OnnxModelManager"
            )
        }

        override fun openRecentDocument(query: String?): com.example.ai.tools.ToolExecutionResult {
            val recents = recentFilesManager.getRecentFiles()
            val match = if (query.isNullOrBlank()) {
                recents.firstOrNull()
            } else {
                recents.firstOrNull { it.displayName.contains(query, ignoreCase = true) }
            }
            return if (match != null) {
                loadFromUri(Uri.parse(match.uriString))
                com.example.ai.tools.ToolExecutionResult("open_recent_document", true, "Opening recent file '${match.displayName}'.")
            } else {
                com.example.ai.tools.ToolExecutionResult("open_recent_document", false, "No matching recent document found.", errorCode = "NOT_FOUND")
            }
        }

        override fun openAiModelsManager() = showAiProvidersDialog(true)
        override fun openSkillsManager() = showSkillManagementDialog(true)
        override fun openPageTools() = showPageToolsDialog(true)
        override fun openExportDialog() {
            _uiState.update { it.copy(showUniversalExportDialog = true) }
        }

        override fun updateUserPreferences(
            language: String?,
            detailLevel: String?,
            exportFormat: String?,
            designNotes: String?
        ): String {
            val cur = conversationMemory.getPreferences()
            val next = cur.copy(
                preferredLanguage = language ?: cur.preferredLanguage,
                responseDetail = detailLevel?.let { dl ->
                    com.example.ai.agent.ResponseDetailPreference.entries.firstOrNull { it.name.equals(dl, ignoreCase = true) }
                } ?: cur.responseDetail,
                preferredExportFormat = exportFormat ?: cur.preferredExportFormat,
                designNotes = designNotes ?: cur.designNotes
            )
            updateAiUserPreferences(next)
            return "Saved preferences: language=${next.preferredLanguage}, detail=${next.responseDetail.label}, export=${next.preferredExportFormat}."
        }

        override suspend fun searchGitHub(query: String): String =
            onlineResearchEngine.formatForAgent(onlineResearchEngine.searchGitHubRepositories(query))

        override suspend fun inspectGitHubRepo(owner: String, repo: String): String =
            onlineResearchEngine.formatForAgent(onlineResearchEngine.inspectGitHubReadme(owner, repo))

        override suspend fun searchHuggingFace(query: String): String =
            onlineResearchEngine.formatForAgent(onlineResearchEngine.searchHuggingFaceModels(query))

        override suspend fun searchWeb(query: String): String =
            onlineResearchEngine.formatForAgent(onlineResearchEngine.searchWebInfo(query))

        override fun searchPinterest(query: String): String =
            onlineResearchEngine.formatForAgent(onlineResearchEngine.buildPinterestInspirationLinks(query))

        override fun switchChatMode(modeName: String): com.example.ai.tools.ToolExecutionResult {
            val mode = com.example.ai.agent.AiChatMode.fromNameOrDefault(modeName)
            setActiveChatMode(mode)
            return com.example.ai.tools.ToolExecutionResult(
                toolId = "switch_chat_mode",
                success = true,
                summary = "Switched chat mode to ${mode.displayName} (conversation history preserved).",
                backendUsed = "LibreDraw Control"
            )
        }

        override fun checkProviderHealth(): String {
            val healths = aiProviderRouter.getHealthSnapshot()
            val preferred = aiProviderConfigManager.getPreferredChatProvider()?.displayName ?: "Auto (Gemini → Groq)"
            return buildString {
                appendLine("**AI Provider Health** (Routing: $preferred)")
                healths.forEach { h ->
                    val err = h.lastErrorMessage?.let { " — $it" }.orEmpty()
                    appendLine("- **${h.id.displayName}** [${h.id.supportTier.badge}]: ${h.state.label}$err")
                }
            }.trim()
        }

        override suspend fun removeBackgroundBgNinja(elementId: String?): com.example.ai.tools.ToolExecutionResult {
            val cfg = aiProviderConfigManager.getConfig(com.example.ai.providers.AiProviderId.BGNINJA)
            if (!cfg.userConsentGranted) {
                return com.example.ai.tools.ToolExecutionResult(
                    toolId = "remove_background_bgninja",
                    success = false,
                    summary = "User consent required before uploading an image to BGNinja (https://bgninja.com). Enable consent in Settings → AI Agents & Providers.",
                    errorCode = "CONSENT_REQUIRED"
                )
            }
            val page = _uiState.value.currentPage ?: return com.example.ai.tools.ToolExecutionResult(
                "remove_background_bgninja", false, "No active page open.", errorCode = "NO_PAGE"
            )
            val targetImg = (elementId?.let { page.findElementById(it) as? PdfImageElement })
                ?: (_uiState.value.singleSelectedElement as? PdfImageElement)
                ?: page.activeElements.filterIsInstance<PdfImageElement>().firstOrNull { it.bitmap != null }
            val sourceBitmap = targetImg?.bitmap ?: page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap
                ?: return com.example.ai.tools.ToolExecutionResult(
                    "remove_background_bgninja", false, "No bitmap image available on this page.", errorCode = "NO_BITMAP"
                )
            return when (val res = bgNinjaService.removeBackground(sourceBitmap, endpointUrl = cfg.endpointUrl)) {
                is com.example.ai.providers.BgNinjaResult.Success -> {
                    val outBmp = res.bitmap
                    if (outBmp != null && targetImg != null) {
                        val outFile = File(generatedDocsDir, "bgninja_cutout_${System.currentTimeMillis()}.png")
                        runCatching { outFile.writeBytes(res.transparentPngBytes) }
                        updateElementInCurrentPage(targetImg.copy(bitmap = outBmp), pushToUndo = true)
                        com.example.ai.tools.ToolExecutionResult(
                            toolId = "remove_background_bgninja",
                            success = true,
                            summary = "Background removed cleanly (original undoable). ${res.attributionText} (${res.attributionUrl})",
                            dataJson = org.json.JSONObject().put("filePath", outFile.absolutePath).put("attributionUrl", res.attributionUrl).toString(),
                            affectedElementIds = listOf(targetImg.id),
                            backendUsed = "BGNinja API"
                        )
                    } else {
                        com.example.ai.tools.ToolExecutionResult(
                            toolId = "remove_background_bgninja",
                            success = true,
                            summary = "Received transparent PNG from BGNinja. ${res.attributionText} (${res.attributionUrl})",
                            backendUsed = "BGNinja API"
                        )
                    }
                }
                is com.example.ai.providers.BgNinjaResult.Failure -> com.example.ai.tools.ToolExecutionResult(
                    toolId = "remove_background_bgninja",
                    success = false,
                    summary = res.reason,
                    errorCode = if (res.isQuotaOrRateLimit) "RATE_LIMIT_429" else "BGNINJA_ERROR",
                    backendUsed = "BGNinja API"
                )
            }
        }

        override fun inspectUploadedFile(filePath: String): com.example.ai.tools.ToolExecutionResult {
            val f = File(filePath)
            val report = com.example.ai.workspace.UniversalFileInspector.inspect(f)
            return com.example.ai.tools.ToolExecutionResult(
                toolId = "inspect_uploaded_file",
                success = f.exists(),
                summary = report.summary,
                dataJson = report.previewExcerpt.take(2500),
                backendUsed = "UniversalFileInspector"
            )
        }

        override fun inspectZipArchive(filePath: String): com.example.ai.tools.ToolExecutionResult {
            val zip = File(filePath)
            return com.example.ai.workspace.SafeZipManager.listContents(zip).fold(
                onSuccess = { entries ->
                    val totalBytes = entries.sumOf { it.uncompressedSize.coerceAtLeast(0L) }
                    val flagged = entries.filter { it.isPotentiallyExecutable }.map { it.path }
                    val summary = "ZIP '${zip.name}': ${entries.size} entries, ${totalBytes / 1024} KB uncompressed, flagged=${flagged.size}."
                    val detail = org.json.JSONObject().apply {
                        put("archiveName", zip.name)
                        put("entryCount", entries.size)
                        put("flagged", org.json.JSONArray(flagged))
                        put("entries", org.json.JSONArray(entries.take(80).map { it.path }))
                    }.toString()
                    com.example.ai.tools.ToolExecutionResult("inspect_zip_archive", true, summary, dataJson = detail, backendUsed = "SafeZipManager")
                },
                onFailure = { err ->
                    com.example.ai.tools.ToolExecutionResult("inspect_zip_archive", false, err.message ?: "ZIP inspection failed.", errorCode = "ZIP_ERROR")
                }
            )
        }

        override fun extractZipArchive(filePath: String): com.example.ai.tools.ToolExecutionResult {
            val zip = File(filePath)
            val dest = File(aiWorkspaceRoot, "extracted_${zip.nameWithoutExtension}_${System.currentTimeMillis()}")
            return runCatching {
                zip.inputStream().use { stream ->
                    com.example.ai.workspace.SafeZipManager.extractSafely(stream, dest).getOrThrow()
                }
            }.fold(
                onSuccess = { ex ->
                    _uiState.update { it.copy(activeWorkspaceDir = dest.absolutePath, activeWorkspaceLabel = zip.name) }
                    com.example.ai.tools.ToolExecutionResult(
                        toolId = "extract_zip_archive",
                        success = true,
                        summary = "Safely extracted ${ex.extractedCount} file(s) to isolated workspace.",
                        dataJson = org.json.JSONObject()
                            .put("workspaceDir", dest.absolutePath)
                            .put("flagged", org.json.JSONArray(ex.flaggedExecutableEntries))
                            .put("skippedUnsafe", org.json.JSONArray(ex.skippedUnsafeEntries))
                            .toString(),
                        backendUsed = "SafeZipManager"
                    )
                },
                onFailure = { err ->
                    com.example.ai.tools.ToolExecutionResult("extract_zip_archive", false, err.message ?: "ZIP extraction failed.", errorCode = "ZIP_SECURITY")
                }
            )
        }

        override fun createZipArchive(sourceDirPath: String, outputName: String): com.example.ai.tools.ToolExecutionResult {
            val src = File(sourceDirPath)
            val safeOutName = outputName.replace(Regex("[^A-Za-z0-9._-]"), "_").let {
                if (it.endsWith(".zip", true)) it else "$it.zip"
            }
            val outZip = File(generatedDocsDir, safeOutName)
            return com.example.ai.workspace.SafeZipManager.createZipFromDirectory(src, outZip).fold(
                onSuccess = { f ->
                    com.example.ai.tools.ToolExecutionResult(
                        toolId = "create_zip_archive",
                        success = true,
                        summary = "Created verified ZIP '${f.name}' (${f.length()} bytes).",
                        dataJson = org.json.JSONObject().put("filePath", f.absolutePath).toString(),
                        backendUsed = "SafeZipManager"
                    )
                },
                onFailure = { err ->
                    com.example.ai.tools.ToolExecutionResult("create_zip_archive", false, err.message ?: "ZIP creation failed.", errorCode = "ZIP_ERROR")
                }
            )
        }

        override fun analyzeCodingProject(zipOrDirPath: String): com.example.ai.tools.ToolExecutionResult {
            val target = File(zipOrDirPath)
            val dir = if (target.isDirectory) {
                target
            } else {
                val out = File(aiWorkspaceRoot, "code_${target.nameWithoutExtension}")
                val res = runCatching {
                    target.inputStream().use { stream ->
                        com.example.ai.workspace.SafeZipManager.extractSafely(stream, out).getOrThrow()
                    }
                }
                if (res.isFailure) {
                    return com.example.ai.tools.ToolExecutionResult("analyze_coding_project", false, res.exceptionOrNull()?.message ?: "Could not extract archive.", errorCode = "ZIP_ERROR")
                }
                out
            }
            val analysis = com.example.ai.workspace.CodingProjectAnalyzer.analyzeWorkspace(dir)
            val md = analysis.toMarkdownSummary()
            return com.example.ai.tools.ToolExecutionResult(
                toolId = "analyze_coding_project",
                success = true,
                summary = "Analyzed ${analysis.totalFiles} files (${analysis.projectType}).",
                dataJson = md,
                backendUsed = "CodingProjectAnalyzer"
            )
        }

        override fun createDocumentFile(
            title: String,
            format: String,
            subtitle: String,
            content: String,
            tableCsv: String?
        ): com.example.ai.tools.ToolExecutionResult {
            val fmt = com.example.ai.workspace.DocumentOutputFormat.entries.firstOrNull {
                it.name.equals(format.trim(), ignoreCase = true)
            } ?: return com.example.ai.tools.ToolExecutionResult(
                "create_document_file", false, "Unsupported format '$format'.", errorCode = "BAD_FORMAT"
            )
            val sections = mutableListOf<Pair<String, String>>()
            var curHeading = "Content"
            val buf = StringBuilder()
            for (line in content.lines()) {
                if (line.trimStart().startsWith("## ")) {
                    if (buf.isNotBlank()) sections.add(curHeading to buf.toString().trim())
                    curHeading = line.trimStart().removePrefix("## ").trim().ifBlank { "Section" }
                    buf.clear()
                } else {
                    buf.appendLine(line)
                }
            }
            if (buf.isNotBlank()) sections.add(curHeading to buf.toString().trim())

            val table = tableCsv?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }?.let { lines ->
                val headers = lines.first().split(',').map { it.trim() }
                val rows = lines.drop(1).map { r -> r.split(',').map { it.trim() } }
                com.example.ai.workspace.DocumentTableData(
                    headers = headers,
                    rows = rows,
                    includeNumericTotalRow = (fmt == com.example.ai.workspace.DocumentOutputFormat.XLSX)
                )
            }

            val spec = com.example.ai.workspace.StructuredDocumentSpec(
                title = title,
                subtitle = subtitle,
                sections = sections,
                table = table,
                format = fmt
            )
            return com.example.ai.workspace.UniversalDocumentBuilder.generate(generatedDocsDir, spec).fold(
                onSuccess = { res ->
                    com.example.ai.tools.ToolExecutionResult(
                        toolId = "create_document_file",
                        success = true,
                        summary = res.summary,
                        dataJson = org.json.JSONObject().put("filePath", res.file.absolutePath).put("format", fmt.name).toString(),
                        backendUsed = "UniversalDocumentBuilder"
                    )
                },
                onFailure = { err ->
                    com.example.ai.tools.ToolExecutionResult("create_document_file", false, "Generation failed: ${err.message}", errorCode = "BUILD_ERROR")
                }
            )
        }
    }
}
