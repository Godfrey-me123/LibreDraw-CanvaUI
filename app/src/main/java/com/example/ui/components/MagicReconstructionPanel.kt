package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.OrchestratorState
import com.example.ai.QualityAssuranceReport
import com.example.ai.VisualDiffReport
import com.example.model.LayerCategory
import com.example.model.MagicToolMode
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import kotlin.math.roundToInt

@Composable
fun MagicReconstructionPanel(
    orchestratorState: OrchestratorState,
    activeToolMode: MagicToolMode,
    selectedElement: PdfElement?,
    hasRasterBackground: Boolean,
    qaReport: QualityAssuranceReport?,
    backendSummary: String,
    deletedCount: Int,
    onSelectToolMode: (MagicToolMode) -> Unit,
    onRunMagicDetect: () -> Unit,
    onRunMagicText: () -> Unit,
    onRunMagicSeparation: () -> Unit,
    onRunMagicBackground: () -> Unit,
    onMagicReplace: () -> Unit,
    onMagicRestore: () -> Unit,
    onExportTransparentPng: () -> Unit,
    onSaveToAssetLibrary: (String) -> Unit,
    onReclassifySelected: (LayerCategory) -> Unit,
    onCancelProcessing: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onClose: () -> Unit,
    onRunSmartReconstruct: () -> Unit = {},
    isolateLayersOnExtract: Boolean = true,
    hasSceneJson: Boolean = false,
    onToggleIsolateLayers: () -> Unit = {},
    onRunGeminiJsonRebuild: () -> Unit = {},
    onRunOfflineVisualRebuild: () -> Unit = {},
    onOpenSceneJson: () -> Unit = {},
    visualDiffReport: VisualDiffReport? = null,
    onOpenVisualDiff: () -> Unit = {},
    onRemovePersonBackground: () -> Unit = {},
    onChangeBgColor: (Long?) -> Unit = {},
    lastRemovedBgColor: Long? = null,
    pendingPreviewTitle: String? = null,
    onAcceptPreview: () -> Unit = {},
    onRejectPreview: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag("magic_studio_panel"),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Magic Reconstruction", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = backendSummary.ifBlank { "Offline On-Device ML Kit + OpenCV" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                IconButton(onClick = onOpenAiSettings, modifier = Modifier.testTag("btn_open_ai_settings")) {
                    Icon(Icons.Default.Settings, contentDescription = "AI Engine & Model Manager")
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("btn_close_magic_panel")) {
                    Icon(Icons.Default.Close, contentDescription = "Close Magic Panel")
                }
            }

            // Pending AI Result Preview / Accept / Reject Banner
            if (pendingPreviewTitle != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("banner_pending_ai_preview")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = pendingPreviewTitle,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRejectPreview,
                            modifier = Modifier.testTag("btn_reject_ai_preview")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Undo")
                        }
                        Button(
                            onClick = onAcceptPreview,
                            modifier = Modifier.testTag("btn_accept_ai_preview")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Keep")
                        }
                    }
                }
            }

            // PROMINENT QUICK ACTIONS: Remove Person / Passport / Photo Background (Photoshop-Grade)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Instant Remove Background (Person / Passport / Photo)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onRemovePersonBackground,
                            modifier = Modifier.testTag("btn_remove_person_bg")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Remove Person BG (Zero Fringe)")
                        }
                        OutlinedButton(
                            onClick = onExportTransparentPng,
                            modifier = Modifier.testTag("btn_export_transparent_png")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Transparent PNG")
                        }
                    }
                    // Post-removal Background Color / Transparent PNG Switcher
                    Text(
                        "Background Fill After Removal",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                    val bgChoices: List<Pair<String, Long?>> = listOf(
                        "None (PNG)" to null,
                        "White" to 0xFFFFFFFFL,
                        "Passport Blue" to 0xFF1D4ED8L,
                        "Sky Blue" to 0xFF93C5FDL,
                        "Light Gray" to 0xFFE5E7EBL,
                        "Red" to 0xFFDC2626L,
                        "Black" to 0xFF000000L
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        bgChoices.forEach { (label, argb) ->
                            val isSelected = lastRemovedBgColor == argb
                            FilterChip(
                                selected = isSelected,
                                onClick = { onChangeBgColor(argb) },
                                label = { Text(label, maxLines = 1) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(if (argb == null) Color.Transparent else Color(argb))
                                            .border(
                                                width = 1.dp,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                shape = CircleShape
                                            )
                                    )
                                },
                                modifier = Modifier.testTag("chip_bg_${label.lowercase().replace(" ", "_").replace("(", "").replace(")", "")}")
                            )
                        }
                    }
                }
            }

            // Live Orchestrator Progress & Cancel
            if (orchestratorState.isRunning) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = orchestratorState.currentStage.ifBlank { "Processing..." },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            TextButton(onClick = onCancelProcessing, modifier = Modifier.testTag("btn_cancel_magic")) {
                                Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel")
                            }
                        }
                        LinearProgressIndicator(
                            progress = { orchestratorState.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Active Tool Hints (Point-to-select / Grab / Erase / Mask Brush / Ruler)
            Text("Interactive Canvas Tools", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MagicModeChip(
                    label = "Magic Select",
                    icon = Icons.Default.TouchApp,
                    selected = activeToolMode == MagicToolMode.MAGIC_SELECT,
                    tag = "chip_magic_select",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.MAGIC_SELECT) MagicToolMode.NONE else MagicToolMode.MAGIC_SELECT) }
                )
                MagicModeChip(
                    label = "Magic Grab",
                    icon = Icons.Default.ContentCut,
                    selected = activeToolMode == MagicToolMode.MAGIC_GRAB,
                    tag = "chip_magic_grab",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.MAGIC_GRAB) MagicToolMode.NONE else MagicToolMode.MAGIC_GRAB) }
                )
                MagicModeChip(
                    label = "Magic Eraser",
                    icon = Icons.Default.AutoFixHigh,
                    selected = activeToolMode == MagicToolMode.MAGIC_ERASER,
                    tag = "chip_magic_eraser",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.MAGIC_ERASER) MagicToolMode.NONE else MagicToolMode.MAGIC_ERASER) }
                )
                MagicModeChip(
                    label = "Mask Brush",
                    icon = Icons.Default.Brush,
                    selected = activeToolMode == MagicToolMode.MAGIC_MASK_BRUSH,
                    tag = "chip_mask_brush",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.MAGIC_MASK_BRUSH) MagicToolMode.NONE else MagicToolMode.MAGIC_MASK_BRUSH) }
                )
                MagicModeChip(
                    label = "Rect",
                    icon = Icons.Default.CropFree,
                    selected = activeToolMode == MagicToolMode.RECT_SELECT,
                    tag = "chip_rect_select",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.RECT_SELECT) MagicToolMode.NONE else MagicToolMode.RECT_SELECT) }
                )
                MagicModeChip(
                    label = "Lasso",
                    icon = Icons.Default.Gesture,
                    selected = activeToolMode == MagicToolMode.FREEHAND_LASSO,
                    tag = "chip_lasso_select",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.FREEHAND_LASSO) MagicToolMode.NONE else MagicToolMode.FREEHAND_LASSO) }
                )
                MagicModeChip(
                    label = "Poly Lasso",
                    icon = Icons.Default.Polyline,
                    selected = activeToolMode == MagicToolMode.POLYGON_LASSO,
                    tag = "chip_polygon_lasso",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.POLYGON_LASSO) MagicToolMode.NONE else MagicToolMode.POLYGON_LASSO) }
                )
                MagicModeChip(
                    label = "Sel Brush",
                    icon = Icons.Default.Brush,
                    selected = activeToolMode == MagicToolMode.SELECTION_BRUSH,
                    tag = "chip_selection_brush",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.SELECTION_BRUSH) MagicToolMode.NONE else MagicToolMode.SELECTION_BRUSH) }
                )
                MagicModeChip(
                    label = "Clone",
                    icon = Icons.Default.ContentCopy,
                    selected = activeToolMode == MagicToolMode.CLONE_BRUSH,
                    tag = "chip_clone_brush",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.CLONE_BRUSH) MagicToolMode.NONE else MagicToolMode.CLONE_BRUSH) }
                )
                MagicModeChip(
                    label = "Dropper",
                    icon = Icons.Default.Colorize,
                    selected = activeToolMode == MagicToolMode.EYEDROPPER,
                    tag = "chip_eyedropper",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.EYEDROPPER) MagicToolMode.NONE else MagicToolMode.EYEDROPPER) }
                )
                MagicModeChip(
                    label = "Draw",
                    icon = Icons.Default.Draw,
                    selected = activeToolMode == MagicToolMode.FREEHAND_DRAW,
                    tag = "chip_freehand_draw",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.FREEHAND_DRAW) MagicToolMode.NONE else MagicToolMode.FREEHAND_DRAW) }
                )
                MagicModeChip(
                    label = "Sign",
                    icon = Icons.Default.Brush,
                    selected = activeToolMode == MagicToolMode.SIGNATURE_DRAW,
                    tag = "chip_signature_draw",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.SIGNATURE_DRAW) MagicToolMode.NONE else MagicToolMode.SIGNATURE_DRAW) }
                )
                MagicModeChip(
                    label = "Ruler",
                    icon = Icons.Default.Straighten,
                    selected = activeToolMode == MagicToolMode.MEASURE_RULER,
                    tag = "chip_measure_ruler",
                    onClick = { onSelectToolMode(if (activeToolMode == MagicToolMode.MEASURE_RULER) MagicToolMode.NONE else MagicToolMode.MEASURE_RULER) }
                )
            }

            if (activeToolMode != MagicToolMode.NONE) {
                val hint = when (activeToolMode) {
                    MagicToolMode.MAGIC_SELECT -> "Tap any foreground object (logo, signature, stamp, photo) on the page to isolate it with an alpha mask."
                    MagicToolMode.MAGIC_GRAB -> "Tap an object to lift it as an independent transparent layer and reconstruct the background behind it."
                    MagicToolMode.MAGIC_ERASER -> "Tap any object or region on the page to erase it and reconstruct the background cleanly."
                    MagicToolMode.MAGIC_MASK_BRUSH -> "Paint directly on the selected object's region to refine its alpha mask."
                    MagicToolMode.RECT_SELECT -> "Drag a rectangle on the page to multi-select all unlocked objects inside."
                    MagicToolMode.FREEHAND_LASSO -> "Draw a freehand loop around objects to select them together."
                    MagicToolMode.POLYGON_LASSO -> "Tap vertices around objects to create a precise polygonal selection boundary."
                    MagicToolMode.SELECTION_BRUSH -> "Brush over objects to paint an accurate selection mask."
                    MagicToolMode.CLONE_BRUSH -> "Tap to sample source origin, then paint to stamp duplicate pixels."
                    MagicToolMode.EYEDROPPER -> "Tap anywhere on the page to sample exact color."
                    MagicToolMode.FREEHAND_DRAW -> "Sketch freehand vector strokes directly onto the document."
                    MagicToolMode.SIGNATURE_DRAW -> "Write your signature directly onto the document as an editable vector path."
                    MagicToolMode.MEASURE_RULER -> "Tap two points on the page to measure exact distance in PDF points (pt) and millimeters (mm)."
                    MagicToolMode.NONE -> ""
                }
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider()

            // Free On-Phone Visual Layer Isolation & JSON Scene Reconstruction
            Text("Visual Layer Isolation & Rebuild (Free Offline Default)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Button(
                onClick = onRunOfflineVisualRebuild,
                enabled = !orchestratorState.isRunning && hasRasterBackground,
                modifier = Modifier.fillMaxWidth().testTag("btn_offline_visual_rebuild")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Offline Visual Layer Rebuild (Free)", maxLines = 1)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRunGeminiJsonRebuild,
                    enabled = !orchestratorState.isRunning && hasRasterBackground,
                    modifier = Modifier.weight(1f).testTag("btn_ai_json_rebuild")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cloud / JSON Rebuild", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenSceneJson,
                    enabled = !orchestratorState.isRunning,
                    modifier = Modifier.weight(1f).testTag("btn_view_scene_json")
                ) {
                    Icon(Icons.Default.TextSnippet, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (hasSceneJson) "Scene JSON *" else "Scene JSON", maxLines = 1)
                }
            }
            FilterChip(
                selected = isolateLayersOnExtract,
                onClick = onToggleIsolateLayers,
                leadingIcon = { Icon(Icons.Default.LayersClear, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = {
                    Text(
                        if (isolateLayersOnExtract) "Isolate Layers: Erase extracted items from BG (ON)"
                        else "Isolate Layers: Keep BG untouched (OFF)"
                    )
                },
                modifier = Modifier.fillMaxWidth().testTag("chip_isolate_layers")
            )

            // One-tap Page Reconstruction Actions
            Text("One-Tap Page Actions", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRunMagicDetect,
                    enabled = !orchestratorState.isRunning && hasRasterBackground,
                    modifier = Modifier.weight(1f).testTag("btn_magic_detect")
                ) {
                    Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Magic Detect")
                }
                OutlinedButton(
                    onClick = onRunMagicText,
                    enabled = !orchestratorState.isRunning && hasRasterBackground,
                    modifier = Modifier.weight(1f).testTag("btn_magic_text")
                ) {
                    Icon(Icons.Default.TextSnippet, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Magic Text")
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRunMagicSeparation,
                    enabled = !orchestratorState.isRunning && hasRasterBackground,
                    modifier = Modifier.weight(1f).testTag("btn_magic_separation")
                ) {
                    Icon(Icons.Default.Splitscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Separate")
                }
                OutlinedButton(
                    onClick = onRunMagicBackground,
                    enabled = !orchestratorState.isRunning && hasRasterBackground,
                    modifier = Modifier.weight(1f).testTag("btn_magic_background")
                ) {
                    Icon(Icons.Default.LayersClear, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Magic BG")
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onMagicReplace,
                    enabled = selectedElement != null,
                    modifier = Modifier.weight(1f).testTag("btn_magic_replace")
                ) {
                    Icon(Icons.Default.FindReplace, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Replace")
                }
                OutlinedButton(
                    onClick = onMagicRestore,
                    enabled = deletedCount > 0 || hasRasterBackground,
                    modifier = Modifier.weight(1f).testTag("btn_magic_restore")
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (deletedCount > 0) "Restore ($deletedCount)" else "Restore")
                }
            }
            OutlinedButton(
                onClick = onRunSmartReconstruct,
                enabled = !orchestratorState.isRunning && hasRasterBackground,
                modifier = Modifier.fillMaxWidth().testTag("btn_smart_tables_forms")
            ) {
                Icon(Icons.Default.GridOn, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tables, Forms & Full Smart Reconstruct")
            }
            OutlinedButton(
                onClick = onOpenVisualDiff,
                enabled = !orchestratorState.isRunning && hasRasterBackground,
                modifier = Modifier.fillMaxWidth().testTag("btn_visual_diff_qa")
            ) {
                Icon(Icons.Default.Splitscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                val badge = visualDiffReport?.let {
                    " (${(it.visualSimilarityScore * 100f).roundToInt()}% Match)"
                } ?: ""
                Text("Compare & Visual Diff QA$badge")
            }

            if (!hasRasterBackground) {
                Text(
                    "Note: Magic Detect, Grab, and Eraser target raster/scanned page imagery. This page is pure native vector — every element is already individually editable!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Selected object extraction & manual category reclassification
            if (selectedElement != null) {
                HorizontalDivider()
                Text(
                    "Selected: ${selectedElement.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text("Reclassify Object Category:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val cats = listOf(
                        LayerCategory.SIGNATURE to "Signature",
                        LayerCategory.LOGO to "Logo",
                        LayerCategory.STAMP to "Stamp",
                        LayerCategory.IMAGES to "Image",
                        LayerCategory.VECTOR_GRAPHICS to "Vector",
                        LayerCategory.TABLE to "Table",
                        LayerCategory.LINE to "Line"
                    )
                    for ((cat, label) in cats) {
                        FilterChip(
                            selected = selectedElement.layerCategory == cat,
                            onClick = { onReclassifySelected(cat) },
                            label = { Text(label) }
                        )
                    }
                }

                if (selectedElement is PdfImageElement && selectedElement.bitmap != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onExportTransparentPng,
                            modifier = Modifier.weight(1f).testTag("btn_export_png")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save PNG")
                        }
                        OutlinedButton(
                            onClick = {
                                val kind = when (selectedElement.layerCategory) {
                                    LayerCategory.SIGNATURE -> "SIGNATURE"
                                    LayerCategory.STAMP -> "STAMP"
                                    LayerCategory.LOGO -> "LOGO"
                                    else -> "OBJECT"
                                }
                                onSaveToAssetLibrary(kind)
                            },
                            modifier = Modifier.weight(1f).testTag("btn_save_to_library")
                        ) {
                            Text("Add to Library")
                        }
                    }
                }
            }

            // Quality Assurance Report Card (honest confidence & warning reporting)
            if (qaReport != null) {
                HorizontalDivider()
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (qaReport.passedAutoAccept) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                if (qaReport.passedAutoAccept) Icons.Default.AutoAwesome else Icons.Default.WarningAmber,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                "QA Confidence: ${(qaReport.overallConfidence * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "Low-conf: ${qaReport.lowConfidenceCount} • Duplicates: ${qaReport.duplicateCount} • Overlaps: ${qaReport.overlapWarnings}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        qaReport.issues.take(3).forEach { issue ->
                            Text("• ${issue.message}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MagicModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
        label = { Text(label) },
        modifier = Modifier.testTag(tag)
    )
}
