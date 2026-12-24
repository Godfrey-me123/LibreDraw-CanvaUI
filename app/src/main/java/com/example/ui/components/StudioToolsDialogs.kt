package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.LocalAiProviderConfig
import com.example.ai.LocalAiProviderType
import com.example.ai.OnnxModelSlot
import com.example.ai.OnnxModelStatus
import com.example.ai.VisualDiffReport
import com.example.model.ImageCanvasSizingMode
import com.example.model.ImageExportFormat
import com.example.model.PdfExportMode
import com.example.model.PdfRect
import com.example.pdf.DocumentComparisonResult
import com.example.pdf.ExportValidationReport
import com.example.pdf.ImageMetadata
import com.example.pdf.PdfSearchHit
import java.io.File
import kotlin.math.roundToInt

/**
 * Advanced Export Options Dialog supporting all 6 color-preserving export modes + live validation.
 */
@Composable
fun ExportOptionsDialog(
    initialMode: PdfExportMode = PdfExportMode.ORIGINAL_FIDELITY,
    validationReport: ExportValidationReport?,
    onExport: (mode: PdfExportMode, jpegQuality: Float, flattenDpi: Float) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMode by remember { mutableStateOf(initialMode) }
    var jpegQuality by remember { mutableFloatStateOf(0.85f) }
    var flattenDpi by remember { mutableFloatStateOf(180f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Export PDF Options") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (mode in PdfExportMode.entries) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selectedMode == mode) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth().clickable { selectedMode = mode }
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            RadioButton(selected = selectedMode == mode, onClick = { selectedMode = mode })
                            Column(modifier = Modifier.weight(1f).padding(top = 6.dp)) {
                                Text(mode.displayName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                if (selectedMode == PdfExportMode.CONTROLLED_COMPRESSION || selectedMode == PdfExportMode.FLATTENED_FINAL) {
                    Text("JPEG Quality: ${(jpegQuality * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(value = jpegQuality, onValueChange = { jpegQuality = it }, valueRange = 0.4f..0.98f)
                }
                if (selectedMode == PdfExportMode.FLATTENED_FINAL) {
                    Text("Flatten DPI: ${flattenDpi.roundToInt()} DPI", style = MaterialTheme.typography.labelMedium)
                    Slider(value = flattenDpi, onValueChange = { flattenDpi = it }, valueRange = 96f..300f)
                }

                if (validationReport != null) {
                    HorizontalDivider()
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("Last Export Validation", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            }
                            Text("Pages: ${validationReport.exportedPageCount}/${validationReport.originalPageCount} • Dims OK: ${validationReport.dimensionsPreserved} • Rotation OK: ${validationReport.rotationPreserved}", style = MaterialTheme.typography.labelSmall)
                            Text("Untouched streams preserved: ${validationReport.untouchedStreamsPreserved} • OutputIntent OK: ${validationReport.outputIntentPreserved}", style = MaterialTheme.typography.labelSmall)
                            Text("Color spaces: ${validationReport.colorSpacesPreserved.joinToString().ifBlank { "DeviceRGB" }}", style = MaterialTheme.typography.labelSmall)
                            validationReport.warnings.forEach { w ->
                                Text("• $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onExport(selectedMode, jpegQuality, flattenDpi) },
                modifier = Modifier.testTag("btn_confirm_export_mode")
            ) {
                Text("Export")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * Search & Find/Replace Dialog across the document.
 */
@Composable
fun SearchReplaceDialog(
    hits: List<PdfSearchHit>,
    onSearch: (String, Boolean) -> Unit,
    onReplaceAll: (String, String, Boolean) -> Unit,
    onJumpToHit: (PdfSearchHit) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var replaceWith by remember { mutableStateOf("") }
    var caseSensitive by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.FindReplace, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Find & Replace") },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onSearch(it, caseSensitive)
                    },
                    label = { Text("Find text") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_search_query")
                )
                OutlinedTextField(
                    value = replaceWith,
                    onValueChange = { replaceWith = it },
                    label = { Text("Replace with (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_replace_text")
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = caseSensitive,
                        onClick = {
                            caseSensitive = !caseSensitive
                            onSearch(query, caseSensitive)
                        },
                        label = { Text("Case Sensitive") }
                    )
                    Text("${hits.size} match(es)", style = MaterialTheme.typography.labelMedium)
                }
                if (hits.isNotEmpty()) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(hits) { hit ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth().clickable { onJumpToHit(hit) }
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text("Page ${hit.pageIndex + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(hit.previewSnippet, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onReplaceAll(query, replaceWith, caseSensitive) },
                enabled = query.isNotBlank(),
                modifier = Modifier.testTag("btn_replace_all")
            ) {
                Text("Replace All")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * Complete AI Model Dependency Manager Dialog (ONNX models, dictionaries, configs, ZIP packages & remote manifest).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AiProvidersDialog(
    onnxStatuses: List<OnnxModelStatus>,
    onnxDownloadProgress: Map<OnnxModelSlot, Float> = emptyMap(),
    providers: List<LocalAiProviderConfig>,
    remoteManifestUrl: String = "",
    pendingRemoteManifest: com.example.ai.AiPackageManifest? = null,
    packageDownloadProgress: com.example.ai.RemotePackageDownloadProgress? = null,
    packageInstallReport: com.example.ai.AiPackageInstallReport? = null,
    isPackageBusy: Boolean = false,
    onImportOnnxModel: (OnnxModelSlot) -> Unit = {},
    onImportModelConfig: (OnnxModelSlot) -> Unit = {},
    onDeleteModelConfig: (OnnxModelSlot) -> Unit = {},
    onImportSamZip: (() -> Unit)? = null,
    onImportCompletePackageZip: (() -> Unit)? = null,
    onImportPaddleDict: (() -> Unit)? = null,
    onDownloadPaddleDict: ((String) -> Unit)? = null,
    onDeletePaddleDict: (() -> Unit)? = null,
    onFetchRemoteManifest: ((String) -> Unit)? = null,
    onConfirmRemoteDownload: (() -> Unit)? = null,
    onCancelRemoteDownload: (() -> Unit)? = null,
    onDismissRemoteManifest: (() -> Unit)? = null,
    onDismissPackageReport: (() -> Unit)? = null,
    onValidateOnnxModel: (OnnxModelSlot) -> Unit = {},
    onDownloadOnnxModel: (OnnxModelSlot, String) -> Unit = { _, _ -> },
    onDeleteOnnxModel: (OnnxModelSlot) -> Unit = {},
    onSaveProvider: (LocalAiProviderConfig) -> Unit,
    onProbeProvider: (LocalAiProviderConfig) -> Unit,
    onOpenSkills: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var showManifestConfig by remember { mutableStateOf(false) }
    var manifestUrlInput by remember(remoteManifestUrl) { mutableStateOf(remoteManifestUrl) }

    fun formatBytesShort(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 1.0) "%.1f MB".format(mb) else "${(bytes / 1024L).coerceAtLeast(1)} KB"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.95f).widthIn(max = 460.dp),
        title = { Text("AI Engines & Local Models") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Manage every required ONNX weight, dictionary, and config file. Core PDF editing, ML Kit OCR, OpenCV GrabCut, and Telea inpainting always run offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Prominent top-level package management controls
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("AI Package Manager", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (onImportCompletePackageZip != null) {
                                Button(
                                    onClick = { onImportCompletePackageZip() },
                                    enabled = !isPackageBusy,
                                    modifier = Modifier.testTag("btn_import_complete_ai_zip")
                                ) {
                                    Text("Import Complete AI Package (.ZIP)")
                                }
                            }
                            if (onFetchRemoteManifest != null) {
                                Button(
                                    onClick = { onFetchRemoteManifest("") },
                                    enabled = !isPackageBusy,
                                    modifier = Modifier.testTag("btn_download_recommended_pkg")
                                ) {
                                    Text("Download Recommended AI Package")
                                }
                            }
                            if (onOpenSkills != null) {
                                OutlinedButton(
                                    onClick = { onOpenSkills() },
                                    modifier = Modifier.testTag("btn_open_skills_from_ai_dialog")
                                ) {
                                    Text("AI Skills Registry")
                                }
                            }
                        }

                        if (showManifestConfig && onFetchRemoteManifest != null) {
                            OutlinedTextField(
                                value = manifestUrlInput,
                                onValueChange = { manifestUrlInput = it },
                                label = { Text("HTTPS Package Manifest URL") },
                                placeholder = { Text("https://example.org/libredraw/manifest.json") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("input_remote_manifest_url")
                            )
                            Text(
                                "No unverified URL is hardcoded. Configure a trusted HTTPS manifest URL to preview files, sizes, and SHA-256 checksums before downloading.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        onFetchRemoteManifest(manifestUrlInput)
                                        showManifestConfig = false
                                    },
                                    enabled = manifestUrlInput.isNotBlank() && !isPackageBusy,
                                    modifier = Modifier.testTag("btn_fetch_remote_manifest")
                                ) {
                                    Text("Load Manifest")
                                }
                                TextButton(onClick = { showManifestConfig = false }) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                }

                // Remote manifest explicit confirmation card (never downloads silently)
                if (pendingRemoteManifest != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth().testTag("card_confirm_remote_pkg")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Confirm Download: ${pendingRemoteManifest.packageId} v${pendingRemoteManifest.packageVersion}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Files: ${pendingRemoteManifest.files.size} • Total Size: ${formatBytesShort(pendingRemoteManifest.totalSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (pendingRemoteManifest.license.isNotBlank()) {
                                Text("License: ${pendingRemoteManifest.license}", style = MaterialTheme.typography.labelSmall)
                            }
                            pendingRemoteManifest.files.forEach { f ->
                                Text(
                                    "• ${f.fileName} (${if (f.sizeBytes > 0) formatBytesShort(f.sizeBytes) else "size TBD"})" +
                                        (if (f.sha256.isNotBlank()) " [SHA-256]" else ""),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { onConfirmRemoteDownload?.invoke() },
                                    modifier = Modifier.testTag("btn_confirm_remote_download")
                                ) { Text("Confirm Download") }
                                TextButton(onClick = { onDismissRemoteManifest?.invoke() }) { Text("Cancel") }
                            }
                        }
                    }
                }

                // Live resumable package download progress
                if (packageDownloadProgress != null) {
                    val fileFrac = if (packageDownloadProgress.fileTotalBytes > 0L) {
                        (packageDownloadProgress.fileBytesRead.toFloat() / packageDownloadProgress.fileTotalBytes.toFloat()).coerceIn(0f, 1f)
                    } else -1f
                    val totalFrac = if (packageDownloadProgress.overallTotalBytes > 0L) {
                        (packageDownloadProgress.overallBytesRead.toFloat() / packageDownloadProgress.overallTotalBytes.toFloat()).coerceIn(0f, 1f)
                    } else -1f
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth().testTag("card_pkg_download_progress")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(packageDownloadProgress.statusText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${formatBytesShort(packageDownloadProgress.overallBytesRead)} / ${formatBytesShort(packageDownloadProgress.overallTotalBytes)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (totalFrac >= 0f) {
                                LinearProgressIndicator(progress = { totalFrac }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            if (fileFrac >= 0f) {
                                LinearProgressIndicator(progress = { fileFrac }, modifier = Modifier.fillMaxWidth())
                            }
                            OutlinedButton(
                                onClick = { onCancelRemoteDownload?.invoke() },
                                modifier = Modifier.testTag("btn_cancel_pkg_download")
                            ) { Text("Cancel Download") }
                        }
                    }
                }

                // Detailed installation report card
                if (packageInstallReport != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (packageInstallReport.success) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("card_pkg_install_report")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${packageInstallReport.sourceLabel} Report",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(packageInstallReport.summary, style = MaterialTheme.typography.bodySmall)
                            if (packageInstallReport.licenseSummary.isNotBlank()) {
                                Text("License: ${packageInstallReport.licenseSummary}", style = MaterialTheme.typography.labelSmall)
                            }
                            packageInstallReport.errors.forEach { err ->
                                Text("✗ $err", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                            packageInstallReport.warnings.forEach { warn ->
                                Text("! $warn", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            packageInstallReport.items.forEach { item ->
                                val mark = if (item.installed) "✓" else "✗"
                                val shaTag = if (item.checksumVerified) " [SHA-256 OK]" else ""
                                Text("$mark ${item.fileName}$shaTag — ${item.message}", style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { onDismissPackageReport?.invoke() }) { Text("Dismiss Report") }
                        }
                    }
                }

                Text("Model Dependency Inventory", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                for (status in onnxStatuses) {
                    val slot = status.slot
                    val progress = onnxDownloadProgress[slot]
                    var showUrlInput by remember(slot) { mutableStateOf(false) }
                    var modelUrl by remember(slot) { mutableStateOf("") }

                    val statusColor = when (status.lifecycleStatus) {
                        com.example.ai.ModelLifecycleStatus.READY -> MaterialTheme.colorScheme.primary
                        com.example.ai.ModelLifecycleStatus.VALIDATING,
                        com.example.ai.ModelLifecycleStatus.SMOKE_TEST_RUNNING,
                        com.example.ai.ModelLifecycleStatus.DOWNLOADING -> MaterialTheme.colorScheme.tertiary
                        com.example.ai.ModelLifecycleStatus.FILE_VALIDATION_FAILED,
                        com.example.ai.ModelLifecycleStatus.INCOMPATIBLE_MODEL,
                        com.example.ai.ModelLifecycleStatus.INFERENCE_FAILED,
                        com.example.ai.ModelLifecycleStatus.CORRUPTED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val statusBadge = when (status.lifecycleStatus) {
                        com.example.ai.ModelLifecycleStatus.MISSING -> "Missing"
                        com.example.ai.ModelLifecycleStatus.DOWNLOAD_AVAILABLE -> "Download available"
                        com.example.ai.ModelLifecycleStatus.DOWNLOADING -> "Downloading"
                        com.example.ai.ModelLifecycleStatus.IMPORTED -> "Imported"
                        com.example.ai.ModelLifecycleStatus.VALIDATING -> "Validating"
                        com.example.ai.ModelLifecycleStatus.INCOMPLETE -> "Incomplete"
                        com.example.ai.ModelLifecycleStatus.DOWNLOADED -> "Missing dictionary"
                        com.example.ai.ModelLifecycleStatus.FILE_VALIDATION_FAILED -> "File validation failed"
                        com.example.ai.ModelLifecycleStatus.INCOMPATIBLE_MODEL -> "Incompatible"
                        com.example.ai.ModelLifecycleStatus.SMOKE_TEST_RUNNING -> "Smoke test running"
                        com.example.ai.ModelLifecycleStatus.READY -> "Ready"
                        com.example.ai.ModelLifecycleStatus.INFERENCE_FAILED -> "Inference failed"
                        com.example.ai.ModelLifecycleStatus.FALLBACK_ACTIVE -> "Fallback active"
                        else -> status.lifecycleStatus.name
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${slot.displayName} (~${slot.approxSizeMb} MB)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    statusBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = statusColor
                                )
                            }
                            Text(status.statusSummary, style = MaterialTheme.typography.bodySmall, color = statusColor)

                            // Required & optional dependency breakdown
                            if (status.dependencies.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    status.dependencies.forEach { dep ->
                                        val icon = when {
                                            dep.valid -> "✓"
                                            dep.installed -> "!"
                                            dep.spec.required -> "✗"
                                            else -> "○"
                                        }
                                        val reqLabel = if (dep.spec.required) "Required" else "Optional"
                                        val sizeInfo = if (dep.actualSizeBytes > 0L) {
                                            formatBytesShort(dep.actualSizeBytes)
                                        } else if (dep.expectedSizeBytes > 0L) {
                                            "exp. ~${formatBytesShort(dep.expectedSizeBytes)}"
                                        } else ""
                                        Text(
                                            "$icon ${dep.spec.displayName} ($reqLabel) — ${dep.detail}" +
                                                (if (sizeInfo.isNotBlank() && dep.actualSizeBytes == 0L) " [$sizeInfo]" else ""),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (dep.spec.required && !dep.valid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Compact diagnostics block
                            Text(
                                "Compatibility: ${status.compatibilitySummary} • Smoke test: ${status.lastSmokeTestSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!status.errorDetails.isNullOrBlank()) {
                                Text(
                                    "Error: ${status.errorDetails}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (progress != null) {
                                if (progress in 0f..1f) {
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onDownloadOnnxModel(slot, com.example.ai.AiModelPackageManager.defaultDownloadUrlForSlot(slot))
                                    },
                                    enabled = progress == null && !isPackageBusy,
                                    modifier = Modifier.testTag("btn_direct_download_${slot.id}")
                                ) {
                                    Text(if (status.installed) "Redownload" else "Download")
                                }
                                OutlinedButton(
                                    onClick = { onImportOnnxModel(slot) },
                                    enabled = progress == null && !isPackageBusy,
                                    modifier = Modifier.testTag("btn_import_onnx_${slot.id}")
                                ) {
                                    Text(if (status.installed) "Replace .onnx" else "Import .onnx")
                                }
                                OutlinedButton(
                                    onClick = { onImportModelConfig(slot) },
                                    enabled = progress == null && !isPackageBusy,
                                    modifier = Modifier.testTag("btn_import_config_${slot.id}")
                                ) {
                                    Text(if (status.hasConfigFile) "Replace config" else "Import config")
                                }
                                if (status.hasConfigFile) {
                                    TextButton(
                                        onClick = { onDeleteModelConfig(slot) },
                                        enabled = progress == null && !isPackageBusy,
                                        modifier = Modifier.testTag("btn_delete_config_${slot.id}")
                                    ) { Text("Remove config", color = MaterialTheme.colorScheme.error) }
                                }
                                if (slot == OnnxModelSlot.PADDLE_OCR_REC && onImportPaddleDict != null) {
                                    OutlinedButton(
                                        onClick = { onImportPaddleDict() },
                                        enabled = progress == null && !isPackageBusy,
                                        modifier = Modifier.testTag("btn_import_paddle_dict")
                                    ) {
                                        Text(if (status.hasDictionaryFile) "Replace keys.txt" else "Import keys.txt")
                                    }
                                    if (status.hasDictionaryFile && onDeletePaddleDict != null) {
                                        TextButton(
                                            onClick = { onDeletePaddleDict() },
                                            enabled = progress == null && !isPackageBusy,
                                            modifier = Modifier.testTag("btn_delete_paddle_dict")
                                        ) { Text("Remove keys.txt", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                                if (slot == OnnxModelSlot.MOBILE_SAM_ENCODER && onImportSamZip != null) {
                                    OutlinedButton(
                                        onClick = { onImportSamZip() },
                                        enabled = progress == null && !isPackageBusy,
                                        modifier = Modifier.testTag("btn_import_sam_zip")
                                    ) {
                                        Text("Import SAM ZIP")
                                    }
                                }
                                if (status.installed) {
                                    OutlinedButton(
                                        onClick = { onValidateOnnxModel(slot) },
                                        enabled = progress == null && !isPackageBusy &&
                                            status.lifecycleStatus != com.example.ai.ModelLifecycleStatus.SMOKE_TEST_RUNNING &&
                                            status.lifecycleStatus != com.example.ai.ModelLifecycleStatus.VALIDATING,
                                        modifier = Modifier.testTag("btn_validate_onnx_${slot.id}")
                                    ) {
                                        Text("Validate & Test")
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showUrlInput = !showUrlInput },
                                    enabled = progress == null && !isPackageBusy,
                                    modifier = Modifier.testTag("btn_url_onnx_${slot.id}")
                                ) {
                                    Text(if (showUrlInput) "Hide URL" else "URL")
                                }
                                if (status.installed) {
                                    TextButton(
                                        onClick = { onDeleteOnnxModel(slot) },
                                        enabled = progress == null && !isPackageBusy,
                                        modifier = Modifier.testTag("btn_delete_onnx_${slot.id}")
                                    ) {
                                        Text("Delete", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            if (showUrlInput) {
                                OutlinedTextField(
                                    value = modelUrl,
                                    onValueChange = { modelUrl = it },
                                    label = { Text("Direct HTTPS URL to ${slot.fileName}") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        onDownloadOnnxModel(slot, modelUrl)
                                        showUrlInput = false
                                    },
                                    enabled = modelUrl.isNotBlank() && progress == null && !isPackageBusy,
                                    modifier = Modifier.testTag("btn_download_onnx_${slot.id}")
                                ) {
                                    Text("Download")
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Text("Semantic Understanding (Cloud — Optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Gemini (Firebase AI Logic) handles semantic scene and layout understanding when explicitly requested. On-device OCR, segmentation, and inpainting remain completely independent with zero automatic network connections.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

/**
 * Page & Document Tools Dialog (Rotate, Crop, Duplicate, Delete, Extract Images, Compare, Versions).
 */
@Composable
fun PageToolsDialog(
    currentPageNumber: Int,
    totalPages: Int,
    comparisonResult: DocumentComparisonResult?,
    versionSnapshots: List<File>,
    onRotatePage: (Int) -> Unit,
    onCropPage: (Float) -> Unit,
    onDuplicatePage: () -> Unit,
    onDeletePage: () -> Unit,
    onExtractImages: () -> Unit,
    onCompareWithOriginal: () -> Unit,
    onSaveSnapshot: () -> Unit,
    onRestoreSnapshot: (File) -> Unit,
    onImportCustomFont: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Page & Studio Tools (P.$currentPageNumber/$totalPages)") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Current Page Operations", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onRotatePage(90) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate 90°")
                    }
                    OutlinedButton(onClick = { onCropPage(0.05f) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Crop 5%")
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDuplicatePage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Duplicate")
                    }
                    OutlinedButton(
                        onClick = onDeletePage,
                        enabled = totalPages > 1,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete Page")
                    }
                }

                HorizontalDivider()
                Text("Assets & Document Utilities", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExtractImages, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Extract Images")
                    }
                    OutlinedButton(onClick = onImportCustomFont, modifier = Modifier.weight(1f)) {
                        Text("Import TTF Font")
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCompareWithOriginal, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Compare Original")
                    }
                    OutlinedButton(onClick = onSaveSnapshot, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save Version")
                    }
                }

                if (comparisonResult != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(comparisonResult.summary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                    }
                }

                if (versionSnapshots.isNotEmpty()) {
                    Text("Version History (${versionSnapshots.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    versionSnapshots.take(5).forEach { snap ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth().clickable { onRestoreSnapshot(snap) }
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(snap.name.take(28), style = MaterialTheme.typography.bodySmall)
                                Text("Restore", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * Dialog shown before opening a standalone image or multi-image composition so the user can pick
 * exact canvas dimensions while strictly preserving the original aspect ratio (never stretching).
 */
@Composable
fun ImageImportOptionsDialog(
    metadata: ImageMetadata,
    imageCount: Int,
    onConfirm: (ImageCanvasSizingMode, Float, Float) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMode by remember { mutableStateOf(ImageCanvasSizingMode.ORIGINAL_DIMENSIONS) }
    var customWText by remember { mutableStateOf("800") }
    var customHText by remember { mutableStateOf("1000") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (imageCount > 1) "Compose $imageCount Images" else "Import Image Workspace") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(metadata.displayName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "${metadata.orientedWidthPx} × ${metadata.orientedHeightPx} px • ${metadata.mimeType}" +
                                (if (metadata.exifOrientationDegrees != 0) " • EXIF ${metadata.exifOrientationDegrees}°" else "") +
                                (if (metadata.hasAlphaChannel) " • Alpha" else ""),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (metadata.isVeryLarge) {
                            Text(
                                "High-resolution image: tiled decoding & memory-safe working proxy will be used.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Text("Canvas Sizing Mode (Never Stretches)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                for (mode in ImageCanvasSizingMode.entries) {
                    val selected = selectedMode == mode
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.fillMaxWidth().clickable { selectedMode = mode }.testTag("import_mode_${mode.name}")
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = selected, onClick = { selectedMode = mode })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mode.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(mode.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                if (selectedMode == ImageCanvasSizingMode.CUSTOM_SIZE) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customWText,
                            onValueChange = { customWText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Width (pt)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customHText,
                            onValueChange = { customHText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Height (pt)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cw = customWText.toFloatOrNull() ?: 800f
                    val ch = customHText.toFloatOrNull() ?: 1000f
                    onConfirm(selectedMode, cw, ch)
                },
                modifier = Modifier.testTag("btn_confirm_image_import")
            ) {
                Text("Open in Editor")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Universal Export Dialog supporting PDF, PNG, Transparent PNG, JPEG, and WEBP with
 * original vs custom resolution (preserving aspect ratio) and quality control.
 */
@Composable
fun UniversalExportDialog(
    isImageDocument: Boolean,
    onExport: (ImageExportFormat, Int, Int?, PdfExportMode, Float) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedFormat by remember { mutableStateOf(if (isImageDocument) ImageExportFormat.PNG else ImageExportFormat.PDF) }
    var quality by remember { mutableFloatStateOf(92f) }
    var customEdgeEnabled by remember { mutableStateOf(false) }
    var customMaxEdge by remember { mutableFloatStateOf(1600f) }
    var selectedPdfMode by remember { mutableStateOf(if (isImageDocument) PdfExportMode.EDITABLE_PDF else PdfExportMode.ORIGINAL_FIDELITY) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Universal Export") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Output Format", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (fmt in ImageExportFormat.entries) {
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { selectedFormat = fmt },
                            label = { Text(fmt.displayName) },
                            modifier = Modifier.testTag("export_fmt_${fmt.name}")
                        )
                    }
                }

                if (selectedFormat == ImageExportFormat.PDF) {
                    Text("PDF Fidelity Mode", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    for (mode in PdfExportMode.entries) {
                        val sel = selectedPdfMode == mode
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (sel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                            modifier = Modifier.fillMaxWidth().clickable { selectedPdfMode = mode }
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = sel, onClick = { selectedPdfMode = mode })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mode.displayName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text(mode.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                } else {
                    if (selectedFormat == ImageExportFormat.JPEG || selectedFormat == ImageExportFormat.WEBP) {
                        Text("Compression Quality: ${quality.roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                        Slider(value = quality, onValueChange = { quality = it }, valueRange = 40f..100f)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Custom Max Resolution", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = customEdgeEnabled, onCheckedChange = { customEdgeEnabled = it })
                    }
                    if (customEdgeEnabled) {
                        Text("Longest Edge: ${customMaxEdge.roundToInt()} px (aspect ratio preserved)", style = MaterialTheme.typography.labelSmall)
                        Slider(value = customMaxEdge, onValueChange = { customMaxEdge = it }, valueRange = 640f..3840f)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val edge = if (customEdgeEnabled && selectedFormat != ImageExportFormat.PDF) customMaxEdge.roundToInt() else null
                    onExport(selectedFormat, quality.roundToInt(), edge, selectedPdfMode, 180f)
                },
                modifier = Modifier.testTag("btn_confirm_universal_export")
            ) {
                Text("Export ${selectedFormat.extension.uppercase()}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Displays the structured JSON layer graph for the current poster/page, allowing inspection,
 * copying, editing, and exact layer+background rebuild on device.
 */
@Composable
fun SceneJsonDialog(
    initialJson: String,
    isolateByDefault: Boolean,
    onRebuildFromJson: (String, Boolean) -> Unit,
    onCopyJson: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var jsonText by remember(initialJson) { mutableStateOf(initialJson) }
    var isolateBg by remember(isolateByDefault) { mutableStateOf(isolateByDefault) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scene Layer JSON") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Detected background and isolated foreground layers stored as editable JSON.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Erase layers from raster BG", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = isolateBg,
                        onCheckedChange = { isolateBg = it },
                        modifier = Modifier.testTag("switch_json_isolate_bg")
                    )
                }
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    label = { Text("Scene JSON") },
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 260.dp)
                        .testTag("input_scene_json")
                )
                OutlinedButton(
                    onClick = { onCopyJson(jsonText) },
                    modifier = Modifier.fillMaxWidth().testTag("btn_copy_scene_json")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy JSON")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onRebuildFromJson(jsonText, isolateBg) },
                modifier = Modifier.testTag("btn_rebuild_from_json")
            ) {
                Text("Rebuild Layers")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * Explicit Privacy Consent Dialog before any document pixels are transmitted to Cloud Gemini Vision.
 */
@Composable
fun CloudVisionConsentDialog(
    onUseOfflineAi: () -> Unit,
    onAllowCloudGemini: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Choose Reconstruction Engine") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "By default, LibreDraw processes all documents, posters, tables, signatures, and stamps 100% offline on your phone at zero cost.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("On-Device Offline AI (Recommended)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "Runs ML Kit + Visual Typography/Table/Logo Extraction locally. No internet required and private data never leaves your device.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Text(
                    "Cloud Gemini Vision will upload an image of the current page to Firebase Gemini only if you explicitly approve below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onUseOfflineAi,
                modifier = Modifier.testTag("btn_use_offline_visual_ai")
            ) {
                Text("Use Offline AI (Free)")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                OutlinedButton(
                    onClick = onAllowCloudGemini,
                    modifier = Modifier.testTag("btn_allow_cloud_gemini")
                ) {
                    Text("Allow Cloud Gemini")
                }
            }
        }
    )
}

/**
 * Side-by-Side Original vs Reconstructed Visual Diff Comparison & 2nd-Pass Zoomed Recovery Dialog.
 */
@Composable
fun VisualDiffDialog(
    report: VisualDiffReport,
    originalBitmap: Bitmap?,
    reconstructedBitmap: Bitmap?,
    onReanalyzeRegion: (PdfRect) -> Unit,
    onClose: () -> Unit
) {
    val simPct = (report.visualSimilarityScore * 100f).roundToInt()
    AlertDialog(
        onDismissRequest = onClose,
        icon = {
            Icon(
                if (report.passedVisualThreshold) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                contentDescription = null,
                tint = if (report.passedVisualThreshold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        },
        title = { Text("Visual Comparison QA ($simPct% Match)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Side-by-side Original vs Reconstructed preview thumbnails
                if (originalBitmap != null && reconstructedBitmap != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Original", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Image(
                                bitmap = originalBitmap.asImageBitmap(),
                                contentDescription = "Original document page preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Reconstructed", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Image(
                                bitmap = reconstructedBitmap.asImageBitmap(),
                                contentDescription = "Reconstructed editable page preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            )
                        }
                    }
                }

                // Quantitative fidelity metrics
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (report.passedVisualThreshold) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Visual Similarity: $simPct% • Color Δ: ${"%.1f".format(report.meanColorDeltaPercent)}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Uncovered Salient Regions: ${report.missingObjectRegions.size} • Missing Stamps/Sigs: ${report.missingSignatureOrStampCount}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(report.summary, style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (report.tableStructureIssues.isNotEmpty()) {
                    Text("Table Verification Warnings", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    report.tableStructureIssues.forEach { warn ->
                        Text("• $warn", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }

                if (report.missingObjectRegions.isNotEmpty()) {
                    Text("2nd-Pass Region Recovery", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Tap any mismatched zone to run high-sensitivity local isolation without re-processing the whole page.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    report.missingObjectRegions.forEachIndexed { idx, rect ->
                        OutlinedButton(
                            onClick = { onReanalyzeRegion(rect) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_reanalyze_region_$idx")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Re-Analyze Region #${idx + 1} (${rect.width.toInt()}×${rect.height.toInt()} pt)")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onClose, modifier = Modifier.testTag("btn_close_visual_diff")) {
                Text("Done")
            }
        }
    )
}


