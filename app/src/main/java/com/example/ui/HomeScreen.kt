package com.example.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.DocumentSourceType
import com.example.model.PageContentClassification
import com.example.model.PdfDocumentModel
import com.example.model.PdfImageElement
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.pdf.PdfThumbnailProvider
import com.example.pdf.RecentPdfEntry
import com.example.pdf.SamplePdfProvider
import com.example.pdf.SavedProjectEntry
import com.example.ui.components.LibreDrawServiceDescriptor
import com.example.ui.components.LibreDrawServiceItem
import com.example.ui.components.LibreDrawToolRowItem
import com.example.ui.theme.LibreDrawServiceColors
import com.example.ui.theme.LibreDrawServiceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date

data class DocumentInfoSummary(
    val title: String,
    val sourceLabel: String,
    val pageCount: Int,
    val sizeLabel: String,
    val classificationLabel: String,
    val details: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    activeDocument: PdfDocumentModel?,
    hasUnsavedChanges: Boolean,
    recentFiles: List<RecentPdfEntry>,
    savedProjects: List<SavedProjectEntry>,
    onResumeActiveDocument: () -> Unit,
    onOpenDevicePdf: () -> Unit,
    onOpenRecent: (RecentPdfEntry) -> Unit,
    onOpenSavedProject: (SavedProjectEntry) -> Unit,
    onDeleteSavedProject: (SavedProjectEntry) -> Unit,
    onCreateNewPdf: (title: String, widthPt: Float, heightPt: Float, pageCount: Int, bgColorArgb: Long?) -> Unit,
    onLoadSample: (SamplePdfProvider.SampleType) -> Unit,
    onOpenImage: () -> Unit = {},
    onOpenMultipleImages: () -> Unit = {},
    onOpenAiProvidersSettings: (() -> Unit)? = null,
    onOpenAiChat: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val serviceColors = LibreDrawServiceTheme.colors
    var searchQuery by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showPdfToolsSheet by remember { mutableStateOf(false) }
    var inspectedDocInfo by remember { mutableStateOf<DocumentInfoSummary?>(null) }

    val locale = LocalLocale.current.platformLocale
    val dateFormat = remember(locale) { SimpleDateFormat("MMM d, h:mm a", locale) }

    val filteredSaved = remember(savedProjects, searchQuery) {
        if (searchQuery.isBlank()) savedProjects
        else savedProjects.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.classificationLabel.contains(searchQuery, ignoreCase = true)
        }
    }

    val filteredRecents = remember(recentFiles, searchQuery) {
        if (searchQuery.isBlank()) recentFiles
        else recentFiles.filter { it.displayName.contains(searchQuery, ignoreCase = true) }
    }

    // All 6 studio services share the exact same LibreDrawServiceColors token & reusable card.
    val services = remember(onOpenDevicePdf, onOpenImage, onOpenMultipleImages) {
        listOf(
            LibreDrawServiceDescriptor(
                id = "open_pdf",
                title = "Open PDF",
                subtitle = "Browse storage",
                icon = Icons.Default.FileOpen,
                testTag = "btn_home_open_pdf",
                onClick = onOpenDevicePdf
            ),
            LibreDrawServiceDescriptor(
                id = "create_pdf",
                title = "Create PDF",
                subtitle = "Blank studio doc",
                icon = Icons.Default.NoteAdd,
                testTag = "btn_home_create_pdf",
                onClick = { showCreateDialog = true }
            ),
            LibreDrawServiceDescriptor(
                id = "browse_device",
                title = "Browse Device",
                subtitle = "Storage & Drive",
                icon = Icons.Default.FolderOpen,
                testTag = "btn_home_browse_storage",
                onClick = onOpenDevicePdf
            ),
            LibreDrawServiceDescriptor(
                id = "pdf_tools",
                title = "PDF Tools",
                subtitle = "OCR & Inspectors",
                icon = Icons.Default.Build,
                testTag = "btn_home_pdf_tools",
                onClick = { showPdfToolsSheet = true }
            ),
            LibreDrawServiceDescriptor(
                id = "open_image",
                title = "Open Image",
                subtitle = "Photo & PNG editor",
                icon = Icons.Default.Image,
                testTag = "btn_home_open_image",
                onClick = onOpenImage
            ),
            LibreDrawServiceDescriptor(
                id = "images_to_pdf",
                title = "Images → PDF",
                subtitle = "Multi-photo layout",
                icon = Icons.Default.Collections,
                testTag = "btn_home_images_to_pdf",
                onClick = onOpenMultipleImages
            )
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            val isExpanded = maxWidth >= 600.dp
            val horizontalPadding = if (isExpanded) 24.dp else 16.dp
            val serviceColumns = if (isExpanded) 3 else 2

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 1040.dp)
            ) {
                // Clean, flat top header (no gradients, restrained single accent)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(horizontal = horizontalPadding, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(serviceColors.iconContainerBackground)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PictureAsPdf,
                                        contentDescription = "LibreDraw logo",
                                        tint = serviceColors.iconTint,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "LibreDraw PDF Studio",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = serviceColors.titleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "PDF Studio • Layers • OCR",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = serviceColors.subtitleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (onOpenAiChat != null) {
                                IconButton(
                                    onClick = onOpenAiChat,
                                    modifier = Modifier.testTag("btn_home_open_ai_chat")
                                ) {
                                    Icon(
                                        imageVector = androidx.compose.material.icons.Icons.Default.AutoAwesome,
                                        contentDescription = "Open LibreDraw AI Chat",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (onOpenAiProvidersSettings != null) {
                                IconButton(
                                    onClick = onOpenAiProvidersSettings,
                                    modifier = Modifier.testTag("btn_home_ai_providers_settings")
                                ) {
                                    Icon(
                                        imageVector = androidx.compose.material.icons.Icons.Default.Settings,
                                        contentDescription = "AI Agents & Providers Settings"
                                    )
                                }
                            }
                            if (activeDocument != null) {
                                IconButton(
                                    onClick = { inspectedDocInfo = buildActiveDocInfo(activeDocument) },
                                    modifier = Modifier.testTag("btn_home_active_doc_info")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = "Active Document Info",
                                        tint = serviceColors.subtitleText
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    text = "Search documents & saved projects",
                                    color = serviceColors.subtitleText
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = serviceColors.subtitleText
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Clear search",
                                            tint = serviceColors.subtitleText
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = serviceColors.cardBorder,
                                focusedBorderColor = serviceColors.activeCardBorder,
                                unfocusedContainerColor = MaterialTheme.colorScheme.background,
                                focusedContainerColor = MaterialTheme.colorScheme.background
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_home_search")
                        )
                    }
                }
                HorizontalDivider(color = serviceColors.cardBorder, thickness = 1.dp)

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = 18.dp,
                        bottom = 32.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    // 1. Active Working Copy Resume Banner (protects unsaved edits)
                    if (activeDocument != null) {
                        item {
                            ActiveSessionBanner(
                                document = activeDocument,
                                hasUnsavedChanges = hasUnsavedChanges,
                                colors = serviceColors,
                                onClick = onResumeActiveDocument
                            )
                        }
                    }

                    // 2. Unified Services Grid (single consistent colour system across all 6 services)
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeader(
                                title = "Quick Actions",
                                subtitle = "All document and image workflows",
                                colors = serviceColors
                            )
                            val rows = services.chunked(serviceColumns)
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                for (rowItems in rows) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        for (service in rowItems) {
                                            LibreDrawServiceItem(
                                                title = service.title,
                                                subtitle = service.subtitle,
                                                icon = service.icon,
                                                selected = service.selected,
                                                colors = serviceColors,
                                                onClick = service.onClick,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag(service.testTag)
                                            )
                                        }
                                        // Pad trailing empty slots on uneven final row
                                        repeat(serviceColumns - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Saved Projects & Recently Edited
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeader(
                                title = "Saved Projects",
                                count = filteredSaved.size,
                                colors = serviceColors
                            )

                            if (filteredSaved.isEmpty()) {
                                EmptySectionCard(
                                    message = "Saved and edited PDFs appear here with thumbnails for quick reopening.",
                                    colors = serviceColors
                                )
                            } else {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(filteredSaved, key = { it.filePath }) { project ->
                                        SavedProjectThumbnailCard(
                                            project = project,
                                            dateLabel = dateFormat.format(Date(project.lastEditedMs)),
                                            colors = serviceColors,
                                            onOpen = { onOpenSavedProject(project) },
                                            onInfo = {
                                                inspectedDocInfo = DocumentInfoSummary(
                                                    title = project.title,
                                                    sourceLabel = project.file.name,
                                                    pageCount = project.pageCount,
                                                    sizeLabel = "${(project.fileSizeBytes / 1024).coerceAtLeast(1)} KB",
                                                    classificationLabel = project.classificationLabel,
                                                    details = "Last edited ${dateFormat.format(Date(project.lastEditedMs))}\nStored in App Studio Projects"
                                                )
                                            },
                                            onDelete = { onDeleteSavedProject(project) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. Recent Documents
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeader(
                                title = "Recent Documents",
                                count = filteredRecents.size,
                                colors = serviceColors
                            )

                            if (filteredRecents.isEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = serviceColors.cardBackground,
                                    border = BorderStroke(1.dp, serviceColors.cardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.History,
                                            contentDescription = null,
                                            tint = serviceColors.subtitleText
                                        )
                                        Text(
                                            text = "No recent device PDFs matched. Tap Open PDF or explore the templates below.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = serviceColors.subtitleText
                                        )
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (entry in filteredRecents) {
                                        RecentDocumentRowCard(
                                            entry = entry,
                                            dateLabel = dateFormat.format(Date(entry.lastOpenedMs)),
                                            colors = serviceColors,
                                            onOpen = { onOpenRecent(entry) },
                                            onInfo = {
                                                inspectedDocInfo = DocumentInfoSummary(
                                                    title = entry.displayName,
                                                    sourceLabel = entry.uriString,
                                                    pageCount = entry.pageCount,
                                                    sizeLabel = "Device Storage URI",
                                                    classificationLabel = "Opened Document",
                                                    details = "Last opened ${dateFormat.format(Date(entry.lastOpenedMs))}"
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. Studio Templates & Test PDFs
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeader(
                                title = "Templates & Samples",
                                subtitle = "Test editable, mixed-layout, and scanned PDFs",
                                colors = serviceColors
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SamplePdfCard(
                                    title = "Business Invoice",
                                    badge = "Editable • 2 Pages",
                                    sampleType = SamplePdfProvider.SampleType.INVOICE_BUSINESS,
                                    colors = serviceColors,
                                    onClick = { onLoadSample(SamplePdfProvider.SampleType.INVOICE_BUSINESS) },
                                    modifier = Modifier.testTag("btn_sample_invoice")
                                )
                                SamplePdfCard(
                                    title = "Tech Newsletter",
                                    badge = "Mixed Layout • 2 Pages",
                                    sampleType = SamplePdfProvider.SampleType.NEWSLETTER_BROCHURE,
                                    colors = serviceColors,
                                    onClick = { onLoadSample(SamplePdfProvider.SampleType.NEWSLETTER_BROCHURE) },
                                    modifier = Modifier.testTag("btn_sample_newsletter")
                                )
                                SamplePdfCard(
                                    title = "Scanned Agreement",
                                    badge = "Flattened • OCR Ready",
                                    sampleType = SamplePdfProvider.SampleType.SCANNED_AGREEMENT,
                                    colors = serviceColors,
                                    onClick = { onLoadSample(SamplePdfProvider.SampleType.SCANNED_AGREEMENT) },
                                    modifier = Modifier.testTag("btn_sample_scanned")
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Create New PDF Dialog
    if (showCreateDialog) {
        CreateNewPdfDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { title, wPt, hPt, pages, bgColor ->
                showCreateDialog = false
                onCreateNewPdf(title, wPt, hPt, pages, bgColor)
            }
        )
    }

    // PDF Tools Bottom Sheet (same unified service colour system)
    if (showPdfToolsSheet) {
        ModalBottomSheet(onDismissRequest = { showPdfToolsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "PDF Studio Tools",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = serviceColors.titleText
                )
                Text(
                    "Launch specialized workflows on any PDF document.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = serviceColors.subtitleText
                )
                HorizontalDivider(color = serviceColors.cardBorder)

                LibreDrawToolRowItem(
                    icon = Icons.Default.DocumentScanner,
                    title = "Scanned & Flattened PDF OCR Reconstruction",
                    subtitle = "Open a scanned PDF and reconstruct editable text, borders, and clean background regions.",
                    colors = serviceColors,
                    onClick = {
                        showPdfToolsSheet = false
                        onLoadSample(SamplePdfProvider.SampleType.SCANNED_AGREEMENT)
                    }
                )
                LibreDrawToolRowItem(
                    icon = Icons.Default.Layers,
                    title = "PDF Object & Virtual Layer Inspector",
                    subtitle = "Open any PDF from device storage to inspect text runs, images, vector paths, and OCG layers.",
                    colors = serviceColors,
                    onClick = {
                        showPdfToolsSheet = false
                        onOpenDevicePdf()
                    }
                )
                LibreDrawToolRowItem(
                    icon = Icons.Default.AutoFixHigh,
                    title = "Create Blank Multi-Page Studio PDF",
                    subtitle = "Start from scratch with customizable page sizes, backgrounds, vector shapes, and typography.",
                    colors = serviceColors,
                    onClick = {
                        showPdfToolsSheet = false
                        showCreateDialog = true
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    // Document Information Dialog
    inspectedDocInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { inspectedDocInfo = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = serviceColors.iconTint
                )
            },
            title = { Text(info.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoRow("Classification", info.classificationLabel)
                    InfoRow("Pages", "${info.pageCount}")
                    InfoRow("Size", info.sizeLabel)
                    InfoRow("Source", info.sourceLabel)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        info.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = serviceColors.subtitleText
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedDocInfo = null }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun ActiveSessionBanner(
    document: PdfDocumentModel,
    hasUnsavedChanges: Boolean,
    colors: LibreDrawServiceColors,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.activeCardBackground,
        border = BorderStroke(1.dp, colors.activeCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("card_resume_active_doc")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val activeThumb = remember(document.pages.firstOrNull()) {
                document.pages.firstOrNull()?.let {
                    runCatching { PdfThumbnailProvider.renderPageModelThumbnail(it, 120) }.getOrNull()
                }
            }
            ThumbnailFrame(bitmap = activeThumb, widthDp = 44, heightDp = 58, borderColor = colors.cardBorder)

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (hasUnsavedChanges) "Continue Editing • Unsaved Changes" else "Open in Workspace",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.iconTint,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.titleText,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${document.pageCount} page(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtitleText
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "Resume Editing",
                tint = colors.iconTint
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    colors: LibreDrawServiceColors,
    subtitle: String? = null,
    count: Int? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.titleText
            )
            if (count != null) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = colors.badgeBackground
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.badgeText,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.subtitleText
            )
        }
    }
}

@Composable
private fun EmptySectionCard(
    message: String,
    colors: LibreDrawServiceColors
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.cardBackground,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.subtitleText,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SavedProjectThumbnailCard(
    project: SavedProjectEntry,
    dateLabel: String,
    colors: LibreDrawServiceColors,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit
) {
    val thumb by produceState<Bitmap?>(initialValue = null, project.filePath, project.lastEditedMs) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                PdfThumbnailProvider.renderFileThumbnail(project.file, pageIndex = 0, targetWidthPx = 220)
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.cardBackground,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier
            .width(164.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .testTag("saved_project_${project.title}")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ThumbnailFrame(bitmap = thumb, widthDp = 128, heightDp = 152, borderColor = colors.cardBorder)
            }
            Text(
                text = project.title,
                style = MaterialTheme.typography.labelLarge,
                color = colors.titleText,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${project.pageCount}p • $dateLabel",
                style = MaterialTheme.typography.labelSmall,
                color = colors.subtitleText,
                maxLines = 1
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onInfo) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Document Info",
                        tint = colors.subtitleText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete Saved Project",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentDocumentRowCard(
    entry: RecentPdfEntry,
    dateLabel: String,
    colors: LibreDrawServiceColors,
    onOpen: () -> Unit,
    onInfo: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, entry.uriString) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                PdfThumbnailProvider.renderUriThumbnail(context, Uri.parse(entry.uriString), 0, 140)
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.cardBackground,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .testTag("home_recent_${entry.displayName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ThumbnailFrame(bitmap = thumb, widthDp = 44, heightDp = 58, borderColor = colors.cardBorder)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.titleText,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$dateLabel • ${entry.pageCount} page(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtitleText
                )
            }
            IconButton(onClick = onInfo) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "Document Info",
                    tint = colors.subtitleText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun SamplePdfCard(
    title: String,
    badge: String,
    sampleType: SamplePdfProvider.SampleType,
    colors: LibreDrawServiceColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, sampleType) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = SamplePdfProvider.getSampleFile(context, sampleType)
                PdfThumbnailProvider.renderFileThumbnail(f, 0, 200)
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.cardBackground,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = modifier
            .width(156.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ThumbnailFrame(bitmap = thumb, widthDp = 124, heightDp = 148, borderColor = colors.cardBorder)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = colors.titleText,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = colors.badgeBackground
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.badgeText,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ThumbnailFrame(
    bitmap: Bitmap?,
    widthDp: Int,
    heightDp: Int,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant
) {
    val serviceColors = LibreDrawServiceTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = widthDp.dp, height = heightDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "PDF page thumbnail",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.PictureAsPdf,
                contentDescription = null,
                tint = serviceColors.iconTint.copy(alpha = 0.65f),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateNewPdfDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, widthPt: Float, heightPt: Float, pageCount: Int, bgColorArgb: Long?) -> Unit
) {
    var title by remember { mutableStateOf("Untitled Document") }
    var selectedFormat by remember { mutableStateOf("Letter") }
    var landscape by remember { mutableStateOf(false) }
    var pages by remember { mutableIntStateOf(1) }
    var selectedBgColor by remember { mutableStateOf<Long?>(null) }

    val baseDims = when (selectedFormat) {
        "A4" -> 595f to 842f
        "Legal" -> 612f to 1008f
        else -> 612f to 792f
    }
    val wPt = if (landscape) baseDims.second else baseDims.first
    val hPt = if (landscape) baseDims.first else baseDims.second

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Create New PDF",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Document Title", style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        placeholder = { Text("Untitled Document") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Page Size", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (fmt in listOf("Letter", "A4", "Legal")) {
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                label = { Text(fmt, maxLines = 1, softWrap = false) }
                            )
                        }
                    }

                    Text("Orientation", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = !landscape,
                            onClick = { landscape = false },
                            label = { Text("Portrait", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = landscape,
                            onClick = { landscape = true },
                            label = { Text("Landscape", maxLines = 1, softWrap = false) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Pages: $pages", style = MaterialTheme.typography.labelLarge)
                        Row {
                            OutlinedButton(onClick = { pages = (pages - 1).coerceAtLeast(1) }) { Text("-") }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(onClick = { pages = (pages + 1).coerceAtMost(10) }) { Text("+") }
                        }
                    }

                    Text("Paper Tone", style = MaterialTheme.typography.labelMedium)
                    val paperColors = listOf<Pair<Long?, String>>(
                        null to "White",
                        0xFFFFFBF0L to "Cream",
                        0xFFF1F5F9L to "Slate"
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for ((cVal, label) in paperColors) {
                            FilterChip(
                                selected = selectedBgColor == cVal,
                                onClick = { selectedBgColor = cVal },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(
                        onClick = {
                            onCreate(title.ifBlank { "Untitled Document" }, wPt, hPt, pages, selectedBgColor)
                        },
                        modifier = Modifier.testTag("btn_confirm_create_pdf")
                    ) {
                        Text("Create")
                    }
                }
            }
        }
    }
}

fun buildActiveDocInfo(doc: PdfDocumentModel): DocumentInfoSummary {
    val page0 = doc.getPage(0)
    val textCount = doc.pages.sumOf { p -> p.activeElements.count { it is PdfTextElement } }
    val imgCount = doc.pages.sumOf { p -> p.activeElements.count { it is PdfImageElement } }
    val shapeCount = doc.pages.sumOf { p -> p.activeElements.count { it is PdfShapeElement } }
    val tableCount = doc.pages.sumOf { p -> p.activeElements.count { it is PdfTableElement } }
    val classification = when {
        doc.sourceType != DocumentSourceType.PDF -> doc.sourceType.displayName
        doc.pages.any { it.contentClassification == PageContentClassification.MIXED_NATIVE_AND_FLATTENED } ->
            "Mixed Native & Flattened"
        doc.pages.any { it.contentClassification == PageContentClassification.FLATTENED_IMAGE } ->
            "Flattened / Scanned PDF"
        else -> "Native Vector PDF"
    }
    val dims = if (page0 != null) "${page0.widthPt.toInt()} x ${page0.heightPt.toInt()} pt" else "Unknown"
    val ocgNote = if (doc.nativeOcgPresent) "Native OCG layers detected" else "Virtual object hierarchy"

    return DocumentInfoSummary(
        title = doc.title,
        sourceLabel = doc.sourceFile?.name ?: doc.sourceUri?.lastPathSegment ?: "Studio Working Copy",
        pageCount = doc.pageCount,
        sizeLabel = if (doc.fileSizeBytes > 0) "${(doc.fileSizeBytes / 1024).coerceAtLeast(1)} KB" else dims,
        classificationLabel = classification,
        details = "Page 1 size: $dims\nObjects: $textCount text, $imgCount images, $shapeCount shapes, $tableCount tables\nLayers: $ocgNote"
    )
}
