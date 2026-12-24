package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.model.PageContentClassification
import com.example.model.PdfDocumentModel
import com.example.model.PdfImageElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.StudioScreen
import com.example.pdf.PdfPrintDocumentAdapter
import com.example.pdf.PdfThumbnailProvider
import com.example.ui.components.AiProvidersDialog
import com.example.ui.components.BackgroundPanel
import com.example.ui.components.CloudVisionConsentDialog
import com.example.ui.components.ContextualToolbar
import com.example.ui.components.ExportDialog
import com.example.ui.components.ExportOptionsDialog
import com.example.ui.components.ImageImportOptionsDialog
import com.example.ui.components.InlineTextEditor
import com.example.ui.components.LayersPanel
import com.example.ui.components.MagicReconstructionPanel
import com.example.ui.components.PageNavigationBar
import com.example.ui.components.PageToolsDialog
import com.example.ui.components.PdfCanvasView
import com.example.ui.components.PropertiesPanel
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Settings
import com.example.ui.components.AiChatEditorPanel
import com.example.ui.components.AiProvidersSettingsDialog
import com.example.ui.components.ChatHistoryAndMemoryDialog
import com.example.ui.components.FullScreenAiChatDialog
import com.example.ui.components.RecentFilesDialog
import com.example.ui.components.SceneJsonDialog
import com.example.ui.components.SearchReplaceDialog
import com.example.ui.components.SkillManagementDialog
import com.example.ui.components.UniversalExportDialog
import com.example.ui.components.VisualDiffDialog
import com.example.viewmodel.PdfEditorViewModel
import com.example.viewmodel.StudioPanelTab
import java.io.File

private enum class PendingImagePickMode {
    REPLACE_ELEMENT,
    INSERT_IMAGE,
    SET_PAGE_BACKGROUND,
    SET_ALL_PAGES_BACKGROUND
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfEditorScreen(
    viewModel: PdfEditorViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showMoreMenu by remember { mutableStateOf(false) }
    var pendingImageMode by remember { mutableStateOf(PendingImagePickMode.REPLACE_ELEMENT) }
    var chatPanelHeightStep by remember { mutableStateOf(1) }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            when (pendingImageMode) {
                PendingImagePickMode.REPLACE_ELEMENT -> viewModel.replaceSelectedImage(uri)
                PendingImagePickMode.INSERT_IMAGE -> viewModel.insertNewImageElement(uri)
                PendingImagePickMode.SET_PAGE_BACKGROUND -> viewModel.setPageBackgroundImage(uri, applyToAllPages = false)
                PendingImagePickMode.SET_ALL_PAGES_BACKGROUND -> viewModel.setPageBackgroundImage(uri, applyToAllPages = true)
            }
        }
    }

    val chatAttachImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        viewModel.setAttachedChatImage(uri)
    }

    val openUniversalChatFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.routeUploadedFileFromChat(uri)
        }
    }

    val importSkillZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importSkillPackageZip(uri)
        }
    }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.loadFromUri(uri)
        }
    }

    val openStandaloneImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.requestImageImport(listOf(uri))
        }
    }

    val openMultipleImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.requestImageImport(uris)
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.saveDocumentAs(uri)
        }
    }

    val openFontLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            val nameIdx = cursor?.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            val name = if (cursor != null && cursor.moveToFirst() && nameIdx != null && nameIdx >= 0) {
                cursor.getString(nameIdx)
            } else {
                uri.lastPathSegment ?: "CustomFont.ttf"
            }
            cursor?.close()
            viewModel.importCustomFont(uri, name)
        }
    }

    var pendingOnnxSlot by remember { mutableStateOf<com.example.ai.OnnxModelSlot?>(null) }
    val openOnnxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val slot = pendingOnnxSlot
        pendingOnnxSlot = null
        if (uri != null && slot != null) {
            viewModel.importOnnxModel(slot, uri)
        }
    }

    val openZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importMobileSamZip(uri)
        }
    }

    val openPaddleDictLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importPaddleOcrDictionary(uri)
        }
    }

    var pendingConfigSlot by remember { mutableStateOf<com.example.ai.OnnxModelSlot?>(null) }
    val openConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val slot = pendingConfigSlot
        pendingConfigSlot = null
        if (uri != null && slot != null) {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            val name = cursor?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            } ?: uri.lastPathSegment
            viewModel.importModelConfig(slot, uri, name)
        }
    }

    val openCompletePackageZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importCompletePackageZip(uri)
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    // Route 1: Real Studio Home Dashboard
    if (uiState.currentScreen == StudioScreen.HOME) {
        Box(modifier = modifier.fillMaxSize()) {
            HomeScreen(
                activeDocument = uiState.document,
                hasUnsavedChanges = uiState.hasUnsavedChanges,
                recentFiles = uiState.recentFiles,
                savedProjects = uiState.savedProjects,
                onResumeActiveDocument = { viewModel.resumeActiveDocument() },
                onOpenDevicePdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                onOpenRecent = { viewModel.openRecentEntry(it) },
                onOpenSavedProject = { viewModel.openSavedProject(it) },
                onDeleteSavedProject = { viewModel.deleteSavedProject(it) },
                onCreateNewPdf = { title, wPt, hPt, pages, bgColor ->
                    viewModel.createBlankDocument(title, wPt, hPt, pages, bgColor)
                },
                onLoadSample = { viewModel.loadSample(it) },
                onOpenImage = {
                    openStandaloneImageLauncher.launch(arrayOf("image/*"))
                },
                onOpenMultipleImages = {
                    openMultipleImagesLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onOpenAiProvidersSettings = { viewModel.showAiProvidersSettingsDialog(true) },
                onOpenAiChat = { viewModel.showFullScreenChat(true) }
            )
            if (uiState.showAiProvidersSettingsDialog) {
                AiProvidersSettingsDialog(
                    configs = uiState.providerConfigs,
                    healths = uiState.providerHealths,
                    preferredProvider = uiState.preferredChatProvider,
                    maskedKeys = uiState.providerMaskedKeys,
                    statusMessage = uiState.providerStatusMessage,
                    isBusy = uiState.isProviderBusy,
                    onSetPreferredProvider = { viewModel.setPreferredChatProvider(it) },
                    onToggleEnabled = { id, en -> viewModel.setProviderEnabled(id, en) },
                    onSaveApiKey = { id, key -> viewModel.saveProviderApiKey(id, key) },
                    onRemoveApiKey = { id -> viewModel.removeProviderApiKey(id) },
                    onSelectModel = { id, m -> viewModel.selectProviderModel(id, m) },
                    onRefreshModels = { id -> viewModel.refreshProviderModels(id) },
                    onTestProvider = { id -> viewModel.testProviderConnection(id) },
                    onResetCooldown = { id -> viewModel.resetProviderCooldown(id) },
                    onSetBgNinjaConsent = { viewModel.setBgNinjaConsent(it) },
                    onDismiss = { viewModel.showAiProvidersSettingsDialog(false) }
                )
            }
            if (uiState.showFullScreenChat) {
                FullScreenAiChatDialog(
                    messages = uiState.chatMessages,
                    activeMode = uiState.activeChatMode,
                    activeProviderLabel = uiState.lastActiveProviderLabel,
                    contextSummaryLabel = uiState.document?.title ?: "General AI Workspace",
                    isBusy = uiState.isAiChatBusy,
                    progressText = uiState.aiChatProgressText,
                    pendingConfirmation = uiState.pendingAgentConfirmation,
                    attachedImageUri = uiState.attachedChatImageUri,
                    activeWorkspaceLabel = uiState.activeWorkspaceLabel,
                    onSelectMode = { viewModel.setActiveChatMode(it) },
                    onSendMessage = { viewModel.sendAiChatMessage(it) },
                    onCancelOperation = { viewModel.cancelAiChatOperation() },
                    onConfirmPendingAction = { viewModel.confirmPendingAgentAction() },
                    onDismissPendingAction = { viewModel.dismissPendingAgentAction() },
                    onRetryLastMessage = { viewModel.retryLastAiChatMessage() },
                    onRegenerateLastMessage = { viewModel.regenerateLastAiChatMessage() },
                    onPickImageAttachment = {
                        chatAttachImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onPickUniversalFile = { openUniversalChatFileLauncher.launch(arrayOf("*/*")) },
                    onClearAttachment = { viewModel.setAttachedChatImage(null) },
                    onOpenGeneratedFile = { viewModel.openOrShareGeneratedFile(it) },
                    onNewChat = { viewModel.startNewChatSession() },
                    onOpenHistory = { viewModel.showChatHistoryDialog(true) },
                    onOpenProvidersSettings = { viewModel.showAiProvidersSettingsDialog(true) },
                    onCollapse = { viewModel.showFullScreenChat(false) }
                )
            }
            if (uiState.isOpeningDocument) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    tonalElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 24.dp)
                        .testTag("document_open_progress_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.inverseOnSurface
                        )
                        Text(
                            text = uiState.documentOpenStage.ifBlank { "Opening document..." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
            )
        }
        return
    }

    // Route 2: PDF Editing Studio Workspace
    BackHandler(enabled = true) {
        when {
            uiState.longPressedElementId != null -> viewModel.setLongPressedElement(null)
            uiState.editingTextElementId != null -> viewModel.cancelTextEditing()
            uiState.selectedElementIds.isNotEmpty() -> viewModel.selectObject(null)
            uiState.activePanelTab != StudioPanelTab.NONE -> viewModel.setActivePanelTab(StudioPanelTab.NONE)
            !uiState.isReaderMode -> viewModel.setReaderMode(true)
            else -> viewModel.navigateToHome()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                when {
                                    uiState.editingTextElementId != null -> viewModel.cancelTextEditing()
                                    !uiState.isReaderMode -> viewModel.setReaderMode(true)
                                    else -> viewModel.navigateToHome()
                                }
                            },
                            modifier = Modifier.testTag("btn_back_close")
                        ) {
                            Icon(
                                imageVector = if (uiState.editingTextElementId != null) {
                                    Icons.Default.Close
                                } else {
                                    Icons.AutoMirrored.Filled.ArrowBack
                                },
                                contentDescription = if (!uiState.isReaderMode) "Exit Edit Mode" else "Back to Home"
                            )
                        }
                    },
                    title = {
                        Column(verticalArrangement = Arrangement.Center) {
                            Text(
                                text = uiState.document?.title ?: "LibreDraw PDF",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    uiState.document?.sourceType?.displayName?.let {
                                        append(it)
                                        append(" • ")
                                    }
                                    append(if (uiState.isReaderMode) "Reader" else "Studio Edit")
                                    if (uiState.hasUnsavedChanges) append(" • Unsaved")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.isReaderMode) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.navigateToHome() },
                            modifier = Modifier.testTag("btn_nav_home")
                        ) {
                            Icon(Icons.Default.Home, contentDescription = "Home Dashboard", modifier = Modifier.size(20.dp))
                        }

                        IconButton(
                            onClick = { viewModel.undo() },
                            enabled = uiState.canUndo,
                            modifier = Modifier.testTag("btn_undo")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", modifier = Modifier.size(20.dp))
                        }

                        IconButton(
                            onClick = { viewModel.redo() },
                            enabled = uiState.canRedo,
                            modifier = Modifier.testTag("btn_redo")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", modifier = Modifier.size(20.dp))
                        }

                        IconButton(
                            onClick = { viewModel.setActivePanelTab(StudioPanelTab.LAYERS) },
                            modifier = Modifier.testTag("btn_toggle_layers")
                        ) {
                            Icon(
                                Icons.Default.Layers,
                                contentDescription = "Layers & Object Tree",
                                tint = if (uiState.activePanelTab == StudioPanelTab.LAYERS) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = { viewModel.toggleReaderMode() },
                            modifier = Modifier.testTag("btn_toggle_reader_mode")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (!uiState.isReaderMode) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = if (uiState.isReaderMode) "Enable Edit Mode" else "Exit Edit Mode",
                                    tint = if (!uiState.isReaderMode) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier.testTag("btn_more_options")
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More options")
                            }

                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Open / Recent Files") },
                                    leadingIcon = { Icon(Icons.Default.FileOpen, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showRecentFilesDialog(true)
                                    },
                                    modifier = Modifier.testTag("btn_import_recent_files")
                                )
                                DropdownMenuItem(
                                    text = { Text("Document Info") },
                                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                    enabled = uiState.document != null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showDocumentInfo(true)
                                    },
                                    modifier = Modifier.testTag("btn_doc_info")
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (uiState.isSaving) "Saving..." else "Save Working Copy") },
                                    leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                                    enabled = !uiState.isSaving,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.saveDocument()
                                    },
                                    modifier = Modifier.testTag("btn_save_pdf")
                                )
                                DropdownMenuItem(
                                    text = { Text("Overwrite Original File") },
                                    leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                                    enabled = !uiState.isSaving && uiState.document?.sourceUri != null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.requestOverwriteOriginalFile(true)
                                    },
                                    modifier = Modifier.testTag("btn_overwrite_original")
                                )
                                DropdownMenuItem(
                                    text = { Text("Save As...") },
                                    leadingIcon = { Icon(Icons.Default.SaveAs, contentDescription = null) },
                                    enabled = !uiState.isSaving && uiState.document != null,
                                    onClick = {
                                        showMoreMenu = false
                                        val baseTitle = (uiState.document?.title ?: "document")
                                            .removeSuffix(".pdf")
                                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                        saveAsLauncher.launch("${baseTitle}_edited.pdf")
                                    },
                                    modifier = Modifier.testTag("btn_save_as_pdf")
                                )
                                DropdownMenuItem(
                                    text = { Text("Export PDF...") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showExportOptionsDialog(true)
                                    },
                                    modifier = Modifier.testTag("btn_export_pdf")
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Image / Universal...") },
                                    leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showUniversalExportDialog(true)
                                    },
                                    modifier = Modifier.testTag("btn_export_universal")
                                )
                                DropdownMenuItem(
                                    text = { Text("Select All Objects") },
                                    leadingIcon = { Icon(Icons.Default.SelectAll, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.selectAllElements()
                                    },
                                    modifier = Modifier.testTag("btn_select_all_objects")
                                )
                                DropdownMenuItem(
                                    text = { Text("Invert Selection") },
                                    leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.invertSelection()
                                    },
                                    modifier = Modifier.testTag("btn_invert_selection")
                                )
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.prepareShareFile { file -> sharePdfFile(context, file) }
                                    },
                                    modifier = Modifier.testTag("btn_share_pdf")
                                )
                                DropdownMenuItem(
                                    text = { Text("Print") },
                                    leadingIcon = { Icon(Icons.Default.Print, contentDescription = null) },
                                    enabled = uiState.document != null,
                                    onClick = {
                                        showMoreMenu = false
                                        uiState.document?.let { doc -> printPdfDocument(context, doc) }
                                    },
                                    modifier = Modifier.testTag("btn_print_pdf")
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Fit Page") },
                                    leadingIcon = { Icon(Icons.Default.FitScreen, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.requestFitPageZoom()
                                    },
                                    modifier = Modifier.testTag("menu_fit_page")
                                )
                                DropdownMenuItem(
                                    text = { Text("Fit Width") },
                                    leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.requestFitWidthZoom()
                                    },
                                    modifier = Modifier.testTag("menu_fit_width")
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Multi-select") },
                                    leadingIcon = { Icon(Icons.Default.SelectAll, contentDescription = null) },
                                    trailingIcon = if (uiState.isMultiSelectMode) {
                                        { Icon(Icons.Default.Check, contentDescription = "Enabled") }
                                    } else null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.toggleMultiSelectMode()
                                    },
                                    modifier = Modifier.testTag("btn_multi_select")
                                )
                                DropdownMenuItem(
                                    text = { Text("Layers Panel") },
                                    leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null) },
                                    trailingIcon = if (uiState.activePanelTab == StudioPanelTab.LAYERS) {
                                        { Icon(Icons.Default.Check, contentDescription = "Visible") }
                                    } else null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.setActivePanelTab(StudioPanelTab.LAYERS)
                                    },
                                    modifier = Modifier.testTag("menu_layers_panel")
                                )
                                DropdownMenuItem(
                                    text = { Text("Background Panel") },
                                    leadingIcon = { Icon(Icons.Default.Wallpaper, contentDescription = null) },
                                    trailingIcon = if (uiState.activePanelTab == StudioPanelTab.BACKGROUND) {
                                        { Icon(Icons.Default.Check, contentDescription = "Visible") }
                                    } else null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.setActivePanelTab(StudioPanelTab.BACKGROUND)
                                    },
                                    modifier = Modifier.testTag("menu_background_panel")
                                )
                                DropdownMenuItem(
                                    text = { Text("Properties Panel") },
                                    leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                                    trailingIcon = if (uiState.activePanelTab == StudioPanelTab.PROPERTIES) {
                                        { Icon(Icons.Default.Check, contentDescription = "Visible") }
                                    } else null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.setActivePanelTab(StudioPanelTab.PROPERTIES)
                                    },
                                    modifier = Modifier.testTag("btn_toggle_properties")
                                )
                                DropdownMenuItem(
                                    text = { Text("Magic Studio") },
                                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                                    trailingIcon = if (uiState.activePanelTab == StudioPanelTab.MAGIC) {
                                        { Icon(Icons.Default.Check, contentDescription = "Visible") }
                                    } else null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.setActivePanelTab(StudioPanelTab.MAGIC)
                                    },
                                    modifier = Modifier.testTag("menu_magic_studio")
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Find & Replace") },
                                    leadingIcon = { Icon(Icons.Default.FindReplace, contentDescription = null) },
                                    enabled = uiState.document != null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showSearchDialog(true)
                                    },
                                    modifier = Modifier.testTag("menu_find_replace")
                                )
                                DropdownMenuItem(
                                    text = { Text("Page & Studio Tools") },
                                    leadingIcon = { Icon(Icons.Default.Build, contentDescription = null) },
                                    enabled = uiState.document != null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showPageToolsDialog(true)
                                    },
                                    modifier = Modifier.testTag("menu_page_tools")
                                )
                                DropdownMenuItem(
                                    text = { Text("Toggle Grid") },
                                    leadingIcon = { Icon(Icons.Default.GridOn, contentDescription = null) },
                                    trailingIcon = if (uiState.showGrid) {
                                        { Icon(Icons.Default.Check, contentDescription = "Enabled") }
                                    } else null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.toggleGrid()
                                    },
                                    modifier = Modifier.testTag("menu_toggle_grid")
                                )
                                DropdownMenuItem(
                                    text = { Text("Toggle Rulers") },
                                    leadingIcon = { Icon(Icons.Default.Straighten, contentDescription = null) },
                                    trailingIcon = if (uiState.showRulers) {
                                        { Icon(Icons.Default.Check, contentDescription = "Enabled") }
                                    } else null,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.toggleRulers()
                                    },
                                    modifier = Modifier.testTag("menu_toggle_rulers")
                                )
                                DropdownMenuItem(
                                    text = { Text("AI Chat Editor") },
                                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.setActivePanelTab(StudioPanelTab.CHAT)
                                    },
                                    modifier = Modifier.testTag("menu_ai_chat_editor")
                                )
                                DropdownMenuItem(
                                    text = { Text("AI Skills Registry") },
                                    leadingIcon = { Icon(Icons.Default.Extension, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showSkillManagementDialog(true)
                                    },
                                    modifier = Modifier.testTag("menu_ai_skills")
                                )
                                DropdownMenuItem(
                                    text = { Text("AI Engines & Models") },
                                    leadingIcon = { Icon(Icons.Default.Memory, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showAiProvidersDialog(true)
                                    },
                                    modifier = Modifier.testTag("menu_ai_engines")
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings → AI Agents & Providers") },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.showAiProvidersSettingsDialog(true)
                                    },
                                    modifier = Modifier.testTag("menu_ai_agents_providers")
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Restore Original Document") },
                                    leadingIcon = { Icon(Icons.Default.Restore, contentDescription = null) },
                                    enabled = uiState.originalDocument != null && uiState.hasUnsavedChanges,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.restoreOriginalDocument()
                                    },
                                    modifier = Modifier.testTag("btn_restore_original_doc")
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        },
        bottomBar = {
            PageNavigationBar(
                currentPage = uiState.currentPageIndex,
                totalPages = uiState.document?.pageCount ?: 1,
                canvasScale = uiState.canvasScale,
                fitMode = uiState.fitMode,
                isScannedPage = uiState.isScannedPage,
                ocrInProgress = uiState.ocrInProgress,
                onPreviousPage = { viewModel.selectPage(uiState.currentPageIndex - 1) },
                onNextPage = { viewModel.selectPage(uiState.currentPageIndex + 1) },
                onTogglePageDrawer = { viewModel.togglePageDrawer() },
                onFitPage = { viewModel.requestFitPageZoom() },
                onFitWidth = { viewModel.requestFitWidthZoom() },
                onRunOcr = { viewModel.runOcrOnScannedPage() }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isWideLayout = maxWidth >= 720.dp
            val showStudioPanel = uiState.activePanelTab != StudioPanelTab.NONE

            Row(modifier = Modifier.fillMaxSize()) {
                // Main PDF Canvas Workspace
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    PdfCanvasView(
                        document = uiState.document,
                        currentPageIndex = uiState.currentPageIndex,
                        documentLoadId = uiState.documentLoadId,
                        fitMode = uiState.fitMode,
                        resetFitZoomTrigger = uiState.resetFitZoomTrigger,
                        scrollToPageRequest = uiState.scrollToPageRequest,
                        selectedElementIds = uiState.selectedElementIds,
                        canvasScale = uiState.canvasScale,
                        canvasPanOffset = uiState.canvasPanOffset,
                        editingTextElementId = uiState.editingTextElementId,
                        isReaderMode = uiState.isReaderMode,
                        showGrid = uiState.showGrid,
                        showRulers = uiState.showRulers,
                        magicToolMode = uiState.magicToolMode,
                        onMagicPointTap = { pageIdx, x, y -> viewModel.handleMagicPointTap(pageIdx, x, y) },
                        onMaskBrushStroke = { pageIdx, x, y -> viewModel.handleMaskBrushStroke(pageIdx, x, y) },
                        onRectSelect = { pageIdx, rect -> viewModel.handleRectSelect(pageIdx, rect) },
                        onLassoSelect = { pageIdx, pts -> viewModel.handleLassoSelect(pageIdx, pts) },
                        onFreehandDrawComplete = { pageIdx, pts, isSig -> viewModel.handleFreehandDrawComplete(pageIdx, pts, isSig) },
                        cloneSourcePointPdf = uiState.cloneSourcePointPdf,
                        onEyedropperTap = { pageIdx, x, y -> viewModel.sampleColorAtPdfPoint(pageIdx, x, y) },
                        onCloneSourceTap = { x, y -> viewModel.setCloneSourcePoint(x, y) },
                        onClonePaintStroke = { pageIdx, x, y -> viewModel.handleCloneStampStroke(pageIdx, x, y) },
                        onSelectObject = { id, toggle ->
                            if (id != null && uiState.isReaderMode) {
                                viewModel.setReaderMode(false)
                            }
                            viewModel.selectObject(id, toggle)
                        },
                        onDoubleTapText = { id ->
                            viewModel.setReaderMode(false)
                            if (uiState.currentPage?.findElementById(id) is PdfTableElement) {
                                viewModel.selectObject(id, isToggle = false)
                                viewModel.setActivePanelTab(StudioPanelTab.PROPERTIES)
                            } else {
                                viewModel.startTextEditing(id)
                            }
                        },
                        onLongPressObject = { id ->
                            viewModel.setLongPressedElement(id)
                        },
                        onStartTransform = { handle, pt -> viewModel.startTransform(handle, pt) },
                        onUpdateTransform = { pt -> viewModel.updateTransform(pt) },
                        onEndTransform = { viewModel.endTransform() },
                        onViewportTransformChanged = { scale, pan, isUserGesture ->
                            viewModel.updateViewportTransform(scale, pan, isUserGesture)
                        },
                        onVisiblePageChanged = { idx -> viewModel.onVisiblePageChanged(idx) }
                    )

                    // Contextual Object / Insert Toolbar (appears in Edit Mode when not typing inline)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !uiState.isReaderMode && uiState.editingTextElementId == null,
                        enter = slideInVertically { -it } + fadeIn(),
                        exit = slideOutVertically { -it } + fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp)
                    ) {
                        val currentPage = uiState.currentPage
                        val hasRasterBg = (currentPage?.backgroundConfig?.imageBitmap ?: currentPage?.pageBackgroundBitmap) != null
                        ContextualToolbar(
                            selectedElement = uiState.singleSelectedElement,
                            selectedCount = uiState.selectedElementIds.size,
                            hasClipboard = uiState.clipboardElements.isNotEmpty(),
                            isMultiSelectMode = uiState.isMultiSelectMode,
                            hasRasterBackground = hasRasterBg,
                            onInsertText = { viewModel.insertNewTextElement() },
                            onInsertShape = { viewModel.insertNewShapeElement() },
                            onInsertImage = {
                                pendingImageMode = PendingImagePickMode.INSERT_IMAGE
                                pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onInsertTable = { viewModel.insertNewTableElement() },
                            onOpenLayers = { viewModel.setActivePanelTab(StudioPanelTab.LAYERS) },
                            onOpenBackground = { viewModel.setActivePanelTab(StudioPanelTab.BACKGROUND) },
                            onOpenProperties = { viewModel.setActivePanelTab(StudioPanelTab.PROPERTIES) },
                            onToggleMultiSelect = { viewModel.toggleMultiSelectMode() },
                            onEditText = {
                                uiState.singleSelectedElement?.let { viewModel.startTextEditing(it.id) }
                            },
                            onCleanTextBackground = { viewModel.cleanBackgroundBehindSelectedText() },
                            onReplaceImage = {
                                pendingImageMode = PendingImagePickMode.REPLACE_ELEMENT
                                pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onConsolidateText = { viewModel.consolidateSelectedText() },
                            onFitTextToBox = { viewModel.fitTextToBox() },
                            onCopy = { viewModel.copySelected() },
                            onCut = { viewModel.cutSelected() },
                            onPaste = { viewModel.paste() },
                            onDuplicate = { viewModel.duplicateSelected() },
                            onDelete = { viewModel.deleteSelected() },
                            onBringForward = { viewModel.bringForward() },
                            onSendBackward = { viewModel.sendBackward() },
                            onBringToFront = { viewModel.bringToFront() },
                            onSendToBack = { viewModel.sendToBack() },
                            onToggleLock = { viewModel.toggleLockSelected() },
                            onGroup = { viewModel.groupSelected() },
                            onUngroup = { viewModel.ungroupSelected() },
                            onAlign = { mode -> viewModel.alignSelected(mode) },
                            onDistributeHorizontal = { viewModel.distributeSelected(horizontal = true) },
                            onDeselect = { viewModel.selectObject(null) },
                            onRemoveBackground = { viewModel.runRemoveBackgroundOnSelectedOrPage() },
                            onExportTransparentPng = { viewModel.exportSelectedAsTransparentPng() },
                            onOpenMagicStudio = { viewModel.setActivePanelTab(StudioPanelTab.MAGIC) }
                        )
                    }

                    // Inline Text Editor
                    androidx.compose.animation.AnimatedVisibility(
                        visible = uiState.editingTextElementId != null,
                        enter = slideInVertically { -it } + fadeIn(),
                        exit = slideOutVertically { -it } + fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(10.dp)
                    ) {
                        InlineTextEditor(
                            textValue = uiState.editingTextValue,
                            showOverflowWarning = uiState.showTextOverflowWarning,
                            onTextChanged = { viewModel.updateEditingText(it) },
                            onDone = { viewModel.finishTextEditing() },
                            onCancel = { viewModel.cancelTextEditing() },
                            onFitTextToBox = { viewModel.fitTextToBox() },
                            onExpandBoxToText = { viewModel.expandBoxToText() }
                        )
                    }

                    // Portrait Mode: Collapsible Bottom Studio Panel (Layers / Properties / Background)
                    if (!isWideLayout) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showStudioPanel && uiState.editingTextElementId == null,
                            enter = slideInVertically { it } + fadeIn(),
                            exit = slideOutVertically { it } + fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            val chatMaxHeight = when (chatPanelHeightStep) {
                                0 -> 300.dp
                                2 -> 560.dp
                                else -> 420.dp
                            }
                            StudioInspectorSheet(
                                activeTab = uiState.activePanelTab,
                                uiState = uiState,
                                viewModel = viewModel,
                                onPickReplaceImage = {
                                    pendingImageMode = PendingImagePickMode.REPLACE_ELEMENT
                                    pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                onPickBgImage = { applyAll ->
                                    pendingImageMode = if (applyAll) PendingImagePickMode.SET_ALL_PAGES_BACKGROUND else PendingImagePickMode.SET_PAGE_BACKGROUND
                                    pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                onPickChatImage = {
                                    chatAttachImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                onPickUniversalChatFile = {
                                    openUniversalChatFileLauncher.launch(arrayOf("*/*"))
                                },
                                onCycleChatHeight = {
                                    chatPanelHeightStep = (chatPanelHeightStep + 1) % 3
                                },
                                modifier = Modifier.heightIn(max = if (uiState.activePanelTab == StudioPanelTab.CHAT) chatMaxHeight else 310.dp)
                            )
                        }
                    }
                }

                // Landscape / Tablet Mode: Collapsible Docked Side Studio Panel
                if (isWideLayout && showStudioPanel) {
                    VerticalDivider()
                    StudioInspectorSheet(
                        activeTab = uiState.activePanelTab,
                        uiState = uiState,
                        viewModel = viewModel,
                        onPickReplaceImage = {
                            pendingImageMode = PendingImagePickMode.REPLACE_ELEMENT
                            pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickBgImage = { applyAll ->
                            pendingImageMode = if (applyAll) PendingImagePickMode.SET_ALL_PAGES_BACKGROUND else PendingImagePickMode.SET_PAGE_BACKGROUND
                            pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickChatImage = {
                            chatAttachImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickUniversalChatFile = {
                            openUniversalChatFileLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.width(340.dp).fillMaxHeight()
                    )
                }
            }

            // Long-press Object Contextual Menu Sheet
            val longPressedElem = uiState.longPressedElementId?.let { id -> uiState.currentPage?.findElementById(id) }
            if (longPressedElem != null) {
                ModalBottomSheet(onDismissRequest = { viewModel.setLongPressedElement(null) }) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = longPressedElem.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        HorizontalDivider()
                        if (longPressedElem is PdfTextElement) {
                            ListItem(
                                headlineContent = { Text("Edit Text Content") },
                                leadingContent = { Icon(Icons.Default.Edit, contentDescription = null) },
                                modifier = Modifier.clickable { viewModel.startTextEditing(longPressedElem.id) }
                            )
                            val hasRasterBg = (uiState.currentPage?.backgroundConfig?.imageBitmap ?: uiState.currentPage?.pageBackgroundBitmap) != null
                            if (hasRasterBg) {
                                ListItem(
                                    headlineContent = { Text("Clean Background Behind Text") },
                                    leadingContent = { Icon(Icons.Default.CleaningServices, contentDescription = null) },
                                    modifier = Modifier.clickable {
                                        viewModel.setLongPressedElement(null)
                                        viewModel.cleanBackgroundBehindSelectedText()
                                    }
                                )
                            }
                        }
                        if (longPressedElem is PdfImageElement) {
                            ListItem(
                                headlineContent = { Text("Replace Image") },
                                leadingContent = { Icon(Icons.Default.Image, contentDescription = null) },
                                modifier = Modifier.clickable {
                                    viewModel.setLongPressedElement(null)
                                    pendingImageMode = PendingImagePickMode.REPLACE_ELEMENT
                                    pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            )
                        }
                        ListItem(
                            headlineContent = { Text("Inspect Properties") },
                            leadingContent = { Icon(Icons.Default.Tune, contentDescription = null) },
                            modifier = Modifier.clickable {
                                viewModel.setLongPressedElement(null)
                                viewModel.setActivePanelTab(StudioPanelTab.PROPERTIES)
                            }
                        )
                        ListItem(
                            headlineContent = { Text("Copy") },
                            leadingContent = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                            modifier = Modifier.clickable { viewModel.copySelected() }
                        )
                        ListItem(
                            headlineContent = { Text("Cut") },
                            leadingContent = { Icon(Icons.Default.ContentCut, contentDescription = null) },
                            modifier = Modifier.clickable { viewModel.cutSelected() }
                        )
                        ListItem(
                            headlineContent = { Text("Duplicate") },
                            leadingContent = { Icon(Icons.Default.LibraryAdd, contentDescription = null) },
                            modifier = Modifier.clickable { viewModel.duplicateSelected() }
                        )
                        ListItem(
                            headlineContent = { Text("Bring to Front") },
                            leadingContent = { Icon(Icons.Default.FlipToFront, contentDescription = null) },
                            modifier = Modifier.clickable {
                                viewModel.setLongPressedElement(null)
                                viewModel.bringToFront()
                            }
                        )
                        ListItem(
                            headlineContent = { Text("Send to Back") },
                            leadingContent = { Icon(Icons.Default.FlipToBack, contentDescription = null) },
                            modifier = Modifier.clickable {
                                viewModel.setLongPressedElement(null)
                                viewModel.sendToBack()
                            }
                        )
                        ListItem(
                            headlineContent = { Text(if (longPressedElem.isLocked) "Unlock Object" else "Lock Object") },
                            leadingContent = {
                                Icon(if (longPressedElem.isLocked) Icons.Default.LockOpen else Icons.Default.Lock, contentDescription = null)
                            },
                            modifier = Modifier.clickable {
                                viewModel.setLongPressedElement(null)
                                viewModel.toggleElementLock(longPressedElem.id)
                            }
                        )
                        ListItem(
                            headlineContent = { Text("Delete Object", color = MaterialTheme.colorScheme.error) },
                            leadingContent = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            modifier = Modifier.clickable { viewModel.deleteSelected() }
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

            // Page Selector Drawer with Rendered Page Thumbnails & Classifications
            if (uiState.showPageDrawer) {
                ModalBottomSheet(
                    onDismissRequest = { viewModel.togglePageDrawer() },
                    sheetState = rememberModalBottomSheetState()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Document Pages (${uiState.document?.pageCount ?: 0})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            itemsIndexed(uiState.document?.pages ?: emptyList()) { idx, p ->
                                val isCurrent = idx == uiState.currentPageIndex
                                val pageThumb = remember(p.pageIndex, p.elements.size, p.backgroundConfig) {
                                    PdfThumbnailProvider.renderPageModelThumbnail(p, targetWidthPx = 100)
                                }
                                val classTag = when (p.contentClassification) {
                                    PageContentClassification.NATIVE_EDITABLE -> "Native Vector"
                                    PageContentClassification.FLATTENED_IMAGE -> "Flattened / Scan"
                                    PageContentClassification.MIXED_NATIVE_AND_FLATTENED -> "Mixed Content"
                                }
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.selectPage(idx)
                                            viewModel.togglePageDrawer()
                                        },
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Image(
                                            bitmap = pageThumb.asImageBitmap(),
                                            contentDescription = "Page ${idx + 1} thumbnail",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(width = 44.dp, height = 58.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(6.dp))
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "Page ${idx + 1}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                "${p.widthPt.toInt()} x ${p.heightPt.toInt()} pt • ${p.activeElements.size} objects",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                classTag,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (isCurrent) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = "Current Page",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Document Information Dialog
            if (uiState.showDocumentInfoDialog && uiState.document != null) {
                val info = buildActiveDocInfo(uiState.document!!)
                AlertDialog(
                    onDismissRequest = { viewModel.showDocumentInfo(false) },
                    icon = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    title = { Text(info.title) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Classification: ${info.classificationLabel}", style = MaterialTheme.typography.bodyMedium)
                            Text("Pages: ${info.pageCount}", style = MaterialTheme.typography.bodyMedium)
                            Text("Size: ${info.sizeLabel}", style = MaterialTheme.typography.bodyMedium)
                            Text("Source: ${info.sourceLabel}", style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(info.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.showDocumentInfo(false) }) { Text("Close") }
                    }
                )
            }

            // Recent Files Bottom Sheet Dialog
            if (uiState.showRecentFilesDialog) {
                RecentFilesDialog(
                    recentFiles = uiState.recentFiles,
                    onOpenRecent = { entry -> viewModel.openRecentEntry(entry) },
                    onOpenDeviceStorage = {
                        openPdfLauncher.launch(arrayOf("application/pdf"))
                        viewModel.showRecentFilesDialog(false)
                    },
                    onLoadSample = { sampleType -> viewModel.loadSample(sampleType) },
                    onDismiss = { viewModel.showRecentFilesDialog(false) }
                )
            }

            // Export Options Dialog (6 color-preserving modes + live validation)
            if (uiState.showExportOptionsDialog) {
                ExportOptionsDialog(
                    validationReport = uiState.lastExportValidation,
                    onExport = { mode, quality, dpi ->
                        viewModel.exportDocumentWithOptions(mode, quality, dpi)
                    },
                    onDismiss = { viewModel.showExportOptionsDialog(false) }
                )
            }

            // Universal Image Import Options Dialog (aspect-ratio-preserving canvas modes)
            if (uiState.showImageImportDialog && uiState.pendingImageMetadata != null) {
                ImageImportOptionsDialog(
                    metadata = uiState.pendingImageMetadata!!,
                    imageCount = uiState.pendingImageImportUris.size,
                    onConfirm = { mode, cw, ch -> viewModel.confirmImageImport(mode, cw, ch) },
                    onDismiss = { viewModel.dismissImageImportDialog() }
                )
            }

            // Universal Image / PDF Export Dialog
            if (uiState.showUniversalExportDialog) {
                UniversalExportDialog(
                    isImageDocument = uiState.document?.isImageDocument == true,
                    onExport = { fmt, q, maxEdge, pdfMode, dpi ->
                        viewModel.exportUniversal(fmt, q, maxEdge, pdfMode, dpi)
                    },
                    onDismiss = { viewModel.showUniversalExportDialog(false) }
                )
            }

            // Search & Find/Replace Dialog
            if (uiState.showSearchDialog) {
                SearchReplaceDialog(
                    hits = uiState.searchHits,
                    onSearch = { q, cs -> viewModel.searchDocument(q, cs) },
                    onReplaceAll = { f, r, cs -> viewModel.replaceAllMatches(f, r, cs) },
                    onJumpToHit = { hit -> viewModel.jumpToSearchHit(hit) },
                    onDismiss = { viewModel.showSearchDialog(false) }
                )
            }

            // AI Engines, ONNX Models & Optional Local-Network Providers Dialog
            if (uiState.showAiProvidersDialog) {
                AiProvidersDialog(
                    onnxStatuses = uiState.onnxModelStatuses,
                    onnxDownloadProgress = uiState.onnxDownloadProgress,
                    providers = uiState.localAiProviders,
                    remoteManifestUrl = uiState.remoteManifestUrl,
                    pendingRemoteManifest = uiState.pendingRemoteManifest,
                    packageDownloadProgress = uiState.packageDownloadProgress,
                    packageInstallReport = uiState.packageInstallReport,
                    isPackageBusy = uiState.isPackageBusy,
                    onImportOnnxModel = { slot ->
                        pendingOnnxSlot = slot
                        openOnnxLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                    },
                    onImportModelConfig = { slot ->
                        pendingConfigSlot = slot
                        openConfigLauncher.launch(arrayOf("application/json", "text/plain", "text/yaml", "application/x-yaml", "*/*"))
                    },
                    onDeleteModelConfig = { slot -> viewModel.deleteModelConfig(slot) },
                    onImportSamZip = {
                        openZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                    },
                    onImportCompletePackageZip = {
                        openCompletePackageZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                    },
                    onImportPaddleDict = {
                        openPaddleDictLauncher.launch(arrayOf("text/plain", "*/*"))
                    },
                    onDownloadPaddleDict = { url -> viewModel.downloadPaddleOcrDictionary(url) },
                    onDeletePaddleDict = { viewModel.deletePaddleOcrDictionary() },
                    onFetchRemoteManifest = { url -> viewModel.saveAndFetchRemoteManifest(url) },
                    onConfirmRemoteDownload = { viewModel.confirmAndDownloadRecommendedPackage() },
                    onCancelRemoteDownload = { viewModel.cancelPackageDownload() },
                    onDismissRemoteManifest = { viewModel.dismissRemoteManifestConfirmation() },
                    onDismissPackageReport = { viewModel.dismissPackageReport() },
                    onValidateOnnxModel = { slot -> viewModel.validateOnnxModel(slot) },
                    onDownloadOnnxModel = { slot, url -> viewModel.downloadOnnxModel(slot, url) },
                    onDeleteOnnxModel = { slot -> viewModel.deleteOnnxModel(slot) },
                    onSaveProvider = { cfg -> viewModel.saveAiProviderConfig(cfg) },
                    onProbeProvider = { cfg -> viewModel.probeAiProvider(cfg) },
                    onOpenSkills = {
                        viewModel.showAiProvidersDialog(false)
                        viewModel.showSkillManagementDialog(true)
                    },
                    onDismiss = { viewModel.showAiProvidersDialog(false) }
                )
            }

            // Native AI Skills Registry Management Dialog
            if (uiState.showSkillManagementDialog) {
                SkillManagementDialog(
                    skills = uiState.registeredSkills,
                    dependencyReports = uiState.skillDependencyReports,
                    onToggleSkillEnabled = { skillId, enabled -> viewModel.setSkillEnabled(skillId, enabled) },
                    onRefreshSkills = { viewModel.refreshSkillsSnapshot() },
                    onDismiss = { viewModel.showSkillManagementDialog(false) },
                    rejectedReports = uiState.skillRejectedReports,
                    operationMessage = uiState.skillOperationMessage,
                    onImportSkillZip = {
                        importSkillZipLauncher.launch(
                            arrayOf("application/zip", "application/x-zip-compressed", "*/*")
                        )
                    },
                    onDeleteLocalSkill = { skillId -> viewModel.deleteLocalSkill(skillId) },
                    onClearRejectedReports = { viewModel.clearSkillRejectedReports() }
                )
            }

            if (uiState.showAiProvidersSettingsDialog) {
                AiProvidersSettingsDialog(
                    configs = uiState.providerConfigs,
                    healths = uiState.providerHealths,
                    preferredProvider = uiState.preferredChatProvider,
                    maskedKeys = uiState.providerMaskedKeys,
                    statusMessage = uiState.providerStatusMessage,
                    isBusy = uiState.isProviderBusy,
                    onSetPreferredProvider = { viewModel.setPreferredChatProvider(it) },
                    onToggleEnabled = { id, en -> viewModel.setProviderEnabled(id, en) },
                    onSaveApiKey = { id, key -> viewModel.saveProviderApiKey(id, key) },
                    onRemoveApiKey = { id -> viewModel.removeProviderApiKey(id) },
                    onSelectModel = { id, m -> viewModel.selectProviderModel(id, m) },
                    onRefreshModels = { id -> viewModel.refreshProviderModels(id) },
                    onTestProvider = { id -> viewModel.testProviderConnection(id) },
                    onResetCooldown = { id -> viewModel.resetProviderCooldown(id) },
                    onSetBgNinjaConsent = { viewModel.setBgNinjaConsent(it) },
                    onDismiss = { viewModel.showAiProvidersSettingsDialog(false) }
                )
            }

            if (uiState.showFullScreenChat) {
                FullScreenAiChatDialog(
                    messages = uiState.chatMessages,
                    activeMode = uiState.activeChatMode,
                    activeProviderLabel = uiState.lastActiveProviderLabel,
                    contextSummaryLabel = uiState.document?.title ?: "General AI Workspace",
                    isBusy = uiState.isAiChatBusy,
                    progressText = uiState.aiChatProgressText,
                    pendingConfirmation = uiState.pendingAgentConfirmation,
                    attachedImageUri = uiState.attachedChatImageUri,
                    activeWorkspaceLabel = uiState.activeWorkspaceLabel,
                    onSelectMode = { viewModel.setActiveChatMode(it) },
                    onSendMessage = { viewModel.sendAiChatMessage(it) },
                    onCancelOperation = { viewModel.cancelAiChatOperation() },
                    onConfirmPendingAction = { viewModel.confirmPendingAgentAction() },
                    onDismissPendingAction = { viewModel.dismissPendingAgentAction() },
                    onRetryLastMessage = { viewModel.retryLastAiChatMessage() },
                    onRegenerateLastMessage = { viewModel.regenerateLastAiChatMessage() },
                    onPickImageAttachment = {
                        chatAttachImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onPickUniversalFile = { openUniversalChatFileLauncher.launch(arrayOf("*/*")) },
                    onClearAttachment = { viewModel.setAttachedChatImage(null) },
                    onOpenGeneratedFile = { viewModel.openOrShareGeneratedFile(it) },
                    onNewChat = { viewModel.startNewChatSession() },
                    onOpenHistory = { viewModel.showChatHistoryDialog(true) },
                    onOpenProvidersSettings = { viewModel.showAiProvidersSettingsDialog(true) },
                    onCollapse = { viewModel.showFullScreenChat(false) }
                )
            }

            if (uiState.showChatHistoryDialog) {
                ChatHistoryAndMemoryDialog(
                    sessions = uiState.chatSessions,
                    activeSessionId = uiState.activeChatSessionId,
                    preferences = uiState.aiUserPreferences,
                    auditLog = uiState.adminAuditLog,
                    onNewChat = { viewModel.startNewChatSession() },
                    onOpenSession = { sid -> viewModel.openChatSession(sid) },
                    onDeleteSession = { sid -> viewModel.deleteChatSession(sid) },
                    onSavePreferences = { prefs -> viewModel.updateAiUserPreferences(prefs) },
                    onClearAuditLog = { viewModel.clearAdminAuditLog() },
                    onDismiss = { viewModel.showChatHistoryDialog(false) }
                )
            }

            // Page & Studio Tools Dialog
            if (uiState.showPageToolsDialog && uiState.document != null) {
                PageToolsDialog(
                    currentPageNumber = uiState.currentPageIndex + 1,
                    totalPages = uiState.document!!.pageCount,
                    comparisonResult = uiState.comparisonResult,
                    versionSnapshots = uiState.versionSnapshots,
                    onRotatePage = { deg -> viewModel.rotateCurrentPage(deg) },
                    onCropPage = { inset -> viewModel.cropCurrentPage(inset) },
                    onDuplicatePage = { viewModel.duplicateCurrentPage() },
                    onDeletePage = { viewModel.deleteCurrentPage() },
                    onExtractImages = { viewModel.extractAllImages() },
                    onCompareWithOriginal = { viewModel.compareWithOriginal() },
                    onSaveSnapshot = { viewModel.saveVersionSnapshot() },
                    onRestoreSnapshot = { snap -> viewModel.restoreVersionSnapshot(snap) },
                    onImportCustomFont = { openFontLauncher.launch(arrayOf("font/ttf", "application/x-font-ttf", "application/octet-stream")) },
                    onDismiss = { viewModel.showPageToolsDialog(false) }
                )
            }

            // Scene JSON Viewer / Editor Dialog
            if (uiState.showSceneJsonDialog && uiState.currentPage != null) {
                SceneJsonDialog(
                    initialJson = viewModel.getCurrentPageSceneJson(),
                    isolateByDefault = uiState.isolateLayersOnExtract,
                    onRebuildFromJson = { rawJson, isolateBg ->
                        viewModel.rebuildPageFromJsonText(rawJson, isolateBg = isolateBg)
                    },
                    onCopyJson = { rawJson ->
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("LibreDraw Scene JSON", rawJson))
                        Toast.makeText(context, "Copied Scene JSON to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    onDismiss = { viewModel.showSceneJsonDialog(false) }
                )
            }

            // Overwrite Original File Confirmation Dialog
            if (uiState.showOverwriteConfirmDialog && uiState.document != null) {
                AlertDialog(
                    onDismissRequest = { viewModel.requestOverwriteOriginalFile(false) },
                    title = { Text("Overwrite Original File?") },
                    text = {
                        Text(
                            "This will write your current layers and background edits directly back into \"${uiState.document!!.title}\" on storage. This replaces the original file."
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = { viewModel.overwriteOriginalFile() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("btn_confirm_overwrite_original")
                        ) {
                            Text("Overwrite Original")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.requestOverwriteOriginalFile(false) }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            // Cloud Gemini Vision Explicit Privacy Consent Dialog
            if (uiState.showCloudConsentDialog) {
                CloudVisionConsentDialog(
                    onUseOfflineAi = { viewModel.confirmCloudGeminiVisionRebuild(allowCloud = false) },
                    onAllowCloudGemini = { viewModel.confirmCloudGeminiVisionRebuild(allowCloud = true) },
                    onDismiss = { viewModel.dismissCloudConsentDialog() }
                )
            }

            // Side-by-Side Original vs Reconstructed Visual Diff QA & 2nd-Pass Recovery Dialog
            if (uiState.showVisualDiffDialog && uiState.lastVisualDiffReport != null) {
                VisualDiffDialog(
                    report = uiState.lastVisualDiffReport!!,
                    originalBitmap = uiState.lastVisualComparisonBitmaps.first,
                    reconstructedBitmap = uiState.lastVisualComparisonBitmaps.second,
                    onReanalyzeRegion = { rect -> viewModel.reanalyzeMissingRegion(rect) },
                    onClose = { viewModel.dismissVisualDiffDialog() }
                )
            }

            // Export Success Dialog
            if (uiState.showExportDialog) {
                ExportDialog(
                    exportedFile = uiState.exportSuccessFile,
                    onDismiss = { viewModel.dismissExportDialog() }
                )
            }
        }
    }
}

@Composable
private fun StudioInspectorSheet(
    activeTab: StudioPanelTab,
    uiState: com.example.viewmodel.PdfEditorUiState,
    viewModel: PdfEditorViewModel,
    onPickReplaceImage: () -> Unit,
    onPickBgImage: (Boolean) -> Unit,
    onPickChatImage: () -> Unit,
    onPickUniversalChatFile: () -> Unit = {},
    onCycleChatHeight: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val selectedTabIdx = when (activeTab) {
        StudioPanelTab.LAYERS -> 0
        StudioPanelTab.PROPERTIES -> 1
        StudioPanelTab.BACKGROUND -> 2
        StudioPanelTab.MAGIC -> 3
        StudioPanelTab.CHAT -> 4
        StudioPanelTab.NONE -> 0
    }

    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TabRow(selectedTabIndex = selectedTabIdx) {
                Tab(
                    selected = selectedTabIdx == 0,
                    onClick = { if (activeTab != StudioPanelTab.LAYERS) viewModel.setActivePanelTab(StudioPanelTab.LAYERS) },
                    text = { Text("Layers", maxLines = 1) },
                    modifier = Modifier.testTag("tab_studio_layers")
                )
                Tab(
                    selected = selectedTabIdx == 1,
                    onClick = { if (activeTab != StudioPanelTab.PROPERTIES) viewModel.setActivePanelTab(StudioPanelTab.PROPERTIES) },
                    text = { Text("Props", maxLines = 1) },
                    modifier = Modifier.testTag("tab_studio_properties")
                )
                Tab(
                    selected = selectedTabIdx == 2,
                    onClick = { if (activeTab != StudioPanelTab.BACKGROUND) viewModel.setActivePanelTab(StudioPanelTab.BACKGROUND) },
                    text = { Text("BG", maxLines = 1) },
                    modifier = Modifier.testTag("tab_studio_background")
                )
                Tab(
                    selected = selectedTabIdx == 3,
                    onClick = { if (activeTab != StudioPanelTab.MAGIC) viewModel.setActivePanelTab(StudioPanelTab.MAGIC) },
                    text = { Text("Magic", maxLines = 1) },
                    modifier = Modifier.testTag("tab_studio_magic")
                )
                Tab(
                    selected = selectedTabIdx == 4,
                    onClick = { if (activeTab != StudioPanelTab.CHAT) viewModel.setActivePanelTab(StudioPanelTab.CHAT) },
                    text = { Text(if (uiState.isScannedPage) "Chat •" else "Chat", maxLines = 1) },
                    modifier = Modifier.testTag("tab_studio_chat")
                )
            }

            when (activeTab) {
                StudioPanelTab.LAYERS -> {
                    LayersPanel(
                        page = uiState.currentPage,
                        selectedElementIds = uiState.selectedElementIds,
                        onSelectElement = { id, toggle -> viewModel.selectObject(id, toggle) },
                        onSelectGroupElements = { ids -> viewModel.selectLayerElements(ids) },
                        onToggleVisibility = { id -> viewModel.toggleElementVisibility(id) },
                        onToggleLock = { id -> viewModel.toggleElementLock(id) },
                        onRenameElement = { id, name -> viewModel.renameElement(id, name) },
                        onDuplicateElement = { id -> viewModel.duplicateElementById(id) },
                        onDeleteElement = { id -> viewModel.deleteElementById(id) },
                        onReorderElement = { id, toIdx -> viewModel.reorderElementInPage(id, toIdx) },
                        onToggleGroupVisibility = { gid -> viewModel.toggleGroupVisibility(gid) },
                        onToggleGroupLock = { gid -> viewModel.toggleGroupLock(gid) },
                        onToggleGroupExpanded = { gid -> viewModel.toggleGroupExpanded(gid) },
                        onRenameGroup = { gid, name -> viewModel.renameGroup(gid, name) },
                        onUngroup = { gid -> viewModel.ungroupById(gid) },
                        onToggleNativeOcg = { name -> viewModel.toggleNativeOcg(name) },
                        onOpenBackgroundPanel = { viewModel.setActivePanelTab(StudioPanelTab.BACKGROUND) },
                        onClose = { viewModel.setActivePanelTab(StudioPanelTab.NONE) },
                        onRestoreElement = { id -> viewModel.restoreDeletedElement(id) },
                        onMergeSelectedImages = { viewModel.mergeSelectedImageLayers() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StudioPanelTab.PROPERTIES -> {
                    val single = uiState.singleSelectedElement
                    val locked = single != null && (uiState.currentPage?.isEffectivelyLocked(single) == true)
                    PropertiesPanel(
                        selectedElement = single,
                        isLocked = locked,
                        onUpdateTextFormatting = { font, size, bold, italic, underline, color, align, letter, line ->
                            viewModel.updateTextFormatting(font, size, bold, italic, underline, color, align, letter, line)
                        },
                        onUpdateShapeProperties = { type, fill, stroke, width, clearFill ->
                            viewModel.updateShapeProperties(type, fill, stroke, width, clearFill)
                        },
                        onUpdateImageProperties = { fit, op, crop, aspect ->
                            viewModel.updateImageProperties(fit, op, crop, aspect)
                        },
                        onUpdateGeometry = { left, top, w, h, rot ->
                            viewModel.updateElementGeometry(left, top, w, h, rot)
                        },
                        onUpdateOpacity = { op -> viewModel.updateElementOpacity(op) },
                        onReplaceImage = onPickReplaceImage,
                        onFlipHorizontal = { viewModel.flipSelectedHorizontal() },
                        onFlipVertical = { viewModel.flipSelectedVertical() },
                        onSelectBlendMode = { mode -> viewModel.setSelectedBlendMode(mode) },
                        selectedTableCell = uiState.selectedTableCell,
                        onSelectTableCell = { r, c -> viewModel.selectTableCell(r, c) },
                        onUpdateTableCellText = { r, c, txt -> viewModel.updateSelectedTableCellText(r, c, txt) },
                        onUpdateTableCellFill = { r, c, clr -> viewModel.updateSelectedTableCellFill(r, c, clr) },
                        onToggleTableCellBold = { r, c -> viewModel.toggleSelectedTableCellBold(r, c) },
                        onInsertTableRow = { viewModel.insertSelectedTableRow() },
                        onDeleteTableRow = { viewModel.deleteSelectedTableRow() },
                        onInsertTableColumn = { viewModel.insertSelectedTableColumn() },
                        onDeleteTableColumn = { viewModel.deleteSelectedTableColumn() },
                        onMergeTableCellRight = { viewModel.mergeSelectedTableCellRight() },
                        onMergeTableCellDown = { viewModel.mergeSelectedTableCellDown() },
                        onSplitTableCell = { viewModel.splitSelectedTableCell() },
                        onToggleTableCropFallback = { viewModel.toggleSelectedTableCropFallback() },
                        onUpdateTableBorderColor = { bc -> viewModel.updateSelectedTableBorderColor(bc) },
                        onClose = { viewModel.setActivePanelTab(StudioPanelTab.NONE) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StudioPanelTab.BACKGROUND -> {
                    BackgroundPanel(
                        page = uiState.currentPage,
                        hasSelectedText = uiState.singleSelectedElement is PdfTextElement,
                        ocrInProgress = uiState.ocrInProgress,
                        backgroundWarning = uiState.backgroundComplexityWarning,
                        onSetColor = { color, all -> viewModel.setPageBackgroundColor(color, all) },
                        onPickBackgroundImage = onPickBgImage,
                        onUpdateTransform = { op, crop, ox, oy, scale, all ->
                            viewModel.updatePageBackgroundTransform(op, crop, ox, oy, scale, all)
                        },
                        onToggleLock = { viewModel.togglePageBackgroundLock() },
                        onRemoveBackground = { all -> viewModel.removePageBackground(all) },
                        onRestoreOriginal = { all -> viewModel.restoreOriginalBackground(all) },
                        onRunOcrReconstruction = { viewModel.runOcrOnScannedPage() },
                        onCleanSelectedTextBackground = { viewModel.cleanBackgroundBehindSelectedText() },
                        onSetTransparentBackground = { t -> viewModel.setTransparentBackground(t) },
                        onSetBackgroundBlur = { r -> viewModel.setBackgroundBlur(r) },
                        editOriginalBackground = uiState.editOriginalBackground,
                        onToggleEditOriginal = { viewModel.toggleEditOriginalBackground() },
                        onCommitAsOriginal = { all -> viewModel.commitCurrentBackgroundAsOriginal(all) },
                        onClose = { viewModel.setActivePanelTab(StudioPanelTab.NONE) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StudioPanelTab.MAGIC -> {
                    val page = uiState.currentPage
                    val hasRaster = (page?.backgroundConfig?.imageBitmap ?: page?.pageBackgroundBitmap) != null
                    MagicReconstructionPanel(
                        orchestratorState = uiState.orchestratorState,
                        activeToolMode = uiState.magicToolMode,
                        selectedElement = uiState.singleSelectedElement,
                        hasRasterBackground = hasRaster,
                        qaReport = uiState.lastQaReport,
                        backendSummary = uiState.orchestratorState.lastBackendSummary,
                        deletedCount = page?.deletedElements?.size ?: 0,
                        onSelectToolMode = { mode -> viewModel.setMagicToolMode(mode) },
                        onRunMagicDetect = { viewModel.runMagicDetect() },
                        onRunMagicText = { viewModel.runMagicText() },
                        onRunMagicSeparation = { viewModel.runMagicSeparation() },
                        onRunMagicBackground = { viewModel.runMagicBackground() },
                        onMagicReplace = {
                            when (uiState.singleSelectedElement) {
                                is PdfImageElement -> onPickReplaceImage()
                                is PdfTextElement -> viewModel.startTextEditing(uiState.singleSelectedElement!!.id)
                                else -> viewModel.setActivePanelTab(StudioPanelTab.PROPERTIES)
                            }
                        },
                        onMagicRestore = { viewModel.restoreLatestDeletedOrOriginal() },
                        onExportTransparentPng = { viewModel.exportSelectedAsTransparentPng() },
                        onSaveToAssetLibrary = { kind -> viewModel.saveSelectedToAssetLibrary(kind) },
                        onReclassifySelected = { cat -> viewModel.reclassifySelectedElement(cat) },
                        onCancelProcessing = { viewModel.cancelAiProcessing() },
                        onOpenAiSettings = { viewModel.showAiProvidersDialog(true) },
                        onClose = { viewModel.setActivePanelTab(StudioPanelTab.NONE) },
                        onRunSmartReconstruct = { viewModel.runSmartDocumentReconstruct() },
                        isolateLayersOnExtract = uiState.isolateLayersOnExtract,
                        hasSceneJson = page?.sceneJson != null,
                        onToggleIsolateLayers = { viewModel.toggleIsolateLayersOnExtract() },
                        onRunGeminiJsonRebuild = { viewModel.runGeminiJsonPosterRebuild() },
                        onRunOfflineVisualRebuild = { viewModel.runLocalVisualPosterRebuild() },
                        onOpenSceneJson = { viewModel.showSceneJsonDialog(true) },
                        visualDiffReport = uiState.lastVisualDiffReport,
                        onOpenVisualDiff = { viewModel.runVisualDiffValidation() },
                        onRemovePersonBackground = { viewModel.runRemovePersonBackground() },
                        onChangeBgColor = { color -> viewModel.changeRemovedBackgroundColor(color) },
                        lastRemovedBgColor = uiState.lastRemovedBgColorArgb,
                        pendingPreviewTitle = uiState.pendingAiPreviewTitle,
                        onAcceptPreview = { viewModel.acceptAiPreview() },
                        onRejectPreview = { viewModel.rejectAiPreview() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StudioPanelTab.CHAT -> {
                    val selected = uiState.singleSelectedElement
                    val contextLabel = when {
                        uiState.document == null -> "No document open"
                        selected is PdfTextElement -> "Page ${uiState.currentPageIndex + 1} • Text: ${selected.text.take(22)}"
                        selected != null -> "Page ${uiState.currentPageIndex + 1} • Selected: ${selected.name.ifBlank { selected.id }}"
                        else -> "Page ${uiState.currentPageIndex + 1} of ${uiState.document!!.pageCount}"
                    }
                    val activeSkills = uiState.registeredSkills.count {
                        it.manifest.enabled && it.validationStatus == com.example.ai.skills.SkillValidationStatus.VALID
                    }
                    val quickSuggestions = remember(selected?.id, selected?.javaClass?.simpleName, uiState.isScannedPage) {
                        when {
                            selected is PdfTextElement -> listOf(
                                "Make text bold",
                                "Change color to red",
                                "Increase font size",
                                "Clean text background",
                                "Align center"
                            )
                            selected is PdfImageElement -> listOf(
                                "Remove background",
                                "Enhance image",
                                "Sharpen image",
                                "Flip horizontally",
                                "Export transparent PNG"
                            )
                            selected is PdfTableElement -> listOf(
                                "Add a row",
                                "Add a column",
                                "Extract text",
                                "Inspect page"
                            )
                            uiState.isScannedPage -> listOf(
                                "Run OCR",
                                "Detect objects",
                                "Reconstruct document",
                                "Remove background",
                                "Check quality"
                            )
                            else -> listOf(
                                "Inspect page",
                                "Extract text",
                                "Run OCR",
                                "Remove background",
                                "Compare with original",
                                "Check quality"
                            )
                        }
                    }
                    AiChatEditorPanel(
                        messages = uiState.chatMessages,
                        isBusy = uiState.isAiChatBusy,
                        progressText = uiState.aiChatProgressText,
                        contextSummaryLabel = contextLabel,
                        activeSkillCount = activeSkills,
                        pendingConfirmation = uiState.pendingAgentConfirmation,
                        pendingPreviewTitle = uiState.pendingAiPreviewTitle,
                        attachedImageUri = uiState.attachedChatImageUri,
                        canUndo = uiState.canUndo,
                        canRedo = uiState.canRedo,
                        onSendMessage = { viewModel.sendAiChatMessage(it) },
                        onCancelOperation = { viewModel.cancelAiChatOperation() },
                        onClearConversation = { viewModel.clearAiChatConversation() },
                        onConfirmPendingAction = { viewModel.confirmPendingAgentAction() },
                        onDismissPendingAction = { viewModel.dismissPendingAgentAction() },
                        onRetryLastMessage = { viewModel.retryLastAiChatMessage() },
                        onAcceptPreview = { viewModel.acceptAiPreview() },
                        onRejectPreview = { viewModel.rejectAiPreview() },
                        onPickAttachment = onPickChatImage,
                        onClearAttachment = { viewModel.setAttachedChatImage(null) },
                        onUndo = { viewModel.undo() },
                        onRedo = { viewModel.redo() },
                        onOpenSkillsManager = { viewModel.showSkillManagementDialog(true) },
                        onClose = { viewModel.setActivePanelTab(StudioPanelTab.NONE) },
                        quickSuggestions = quickSuggestions,
                        beforePreviewBitmap = uiState.lastVisualComparisonBitmaps.first,
                        afterPreviewBitmap = uiState.lastVisualComparisonBitmaps.second,
                        onCycleHeight = onCycleChatHeight,
                        isScannedPage = uiState.isScannedPage,
                        ocrInProgress = uiState.ocrInProgress,
                        lastExtractedOcrText = uiState.lastExtractedOcrText,
                        onExtractTextInChat = { viewModel.extractTextIntoChat() },
                        onPickUniversalFile = onPickUniversalChatFile,
                        onRegenerateLastMessage = { viewModel.regenerateLastAiChatMessage() },
                        onNewChat = { viewModel.startNewChatSession() },
                        onOpenHistory = { viewModel.showChatHistoryDialog(true) },
                        activeMode = uiState.activeChatMode,
                        onSelectMode = { viewModel.setActiveChatMode(it) },
                        activeProviderLabel = uiState.lastActiveProviderLabel,
                        onOpenProvidersSettings = { viewModel.showAiProvidersSettingsDialog(true) },
                        onExpandFullScreen = { viewModel.showFullScreenChat(true) },
                        onOpenGeneratedFile = { viewModel.openOrShareGeneratedFile(it) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StudioPanelTab.NONE -> {}
            }
        }
    }
}

private fun sharePdfFile(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, "Share PDF"))
}

private fun printPdfDocument(context: Context, document: PdfDocumentModel) {
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
    val jobName = "${document.title.ifBlank { "Document" }} Print"
    val adapter = PdfPrintDocumentAdapter(context, document)
    printManager.print(jobName, adapter, PrintAttributes.Builder().build())
}
