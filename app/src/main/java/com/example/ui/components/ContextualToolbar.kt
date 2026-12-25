package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AlignHorizontalCenter
import androidx.compose.material.icons.filled.AlignHorizontalLeft
import androidx.compose.material.icons.filled.AlignHorizontalRight
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.viewmodel.AlignMode

@Composable
fun ContextualToolbar(
    selectedElement: PdfElement?,
    selectedCount: Int,
    hasClipboard: Boolean,
    isMultiSelectMode: Boolean,
    hasRasterBackground: Boolean,
    onInsertText: () -> Unit,
    onInsertShape: () -> Unit,
    onInsertImage: () -> Unit,
    onInsertTable: () -> Unit = {},
    onOpenLayers: () -> Unit,
    onOpenBackground: () -> Unit,
    onOpenProperties: () -> Unit,
    onToggleMultiSelect: () -> Unit,
    onEditText: () -> Unit,
    onCleanTextBackground: () -> Unit,
    onReplaceImage: () -> Unit,
    onConsolidateText: () -> Unit,
    onFitTextToBox: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onPaste: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onBringForward: () -> Unit,
    onSendBackward: () -> Unit,
    onBringToFront: () -> Unit,
    onSendToBack: () -> Unit,
    onToggleLock: () -> Unit,
    onGroup: () -> Unit,
    onUngroup: () -> Unit,
    onAlign: (AlignMode) -> Unit,
    onDistributeHorizontal: () -> Unit,
    onDeselect: () -> Unit,
    onRemoveBackground: () -> Unit = {},
    onExportTransparentPng: () -> Unit = {},
    onOpenMagicStudio: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .padding(horizontal = 8.dp)
            .testTag("contextual_toolbar"),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (selectedCount == 0) {
                // Studio Document / Insert Mode Toolbar
                TextButton(onClick = onInsertText, modifier = Modifier.testTag("action_insert_text")) {
                    Icon(Icons.Default.PostAdd, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Text")
                }
                TextButton(onClick = onInsertShape, modifier = Modifier.testTag("action_insert_shape")) {
                    Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Shape")
                }
                TextButton(onClick = onInsertImage, modifier = Modifier.testTag("action_insert_image")) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Image")
                }
                TextButton(onClick = onInsertTable, modifier = Modifier.testTag("action_insert_table")) {
                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Table")
                }
                FilledTonalButton(onClick = onOpenMagicStudio, modifier = Modifier.testTag("action_open_magic_studio")) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Quick Actions")
                }
                if (hasClipboard) {
                    TextButton(onClick = onPaste, modifier = Modifier.testTag("action_paste")) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text("Paste")
                    }
                }
                IconButton(onClick = onToggleMultiSelect, modifier = Modifier.testTag("action_toolbar_multiselect")) {
                    Icon(
                        Icons.Default.SelectAll,
                        contentDescription = "Multi-select",
                        tint = if (isMultiSelectMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onOpenLayers, modifier = Modifier.testTag("action_open_layers")) {
                    Icon(Icons.Default.Layers, contentDescription = "Layers Panel")
                }
                IconButton(onClick = onOpenBackground, modifier = Modifier.testTag("action_open_background")) {
                    Icon(Icons.Default.Wallpaper, contentDescription = "Background Panel")
                }
            } else if (selectedCount >= 2) {
                // Multi-selection Contextual Toolbar
                Text(
                    text = "$selectedCount selected",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                IconButton(onClick = onGroup, modifier = Modifier.testTag("action_group")) {
                    Icon(Icons.Default.Folder, contentDescription = "Group Selected")
                }
                IconButton(onClick = onUngroup, modifier = Modifier.testTag("action_ungroup")) {
                    Icon(Icons.Default.FolderOff, contentDescription = "Ungroup Selected")
                }
                IconButton(onClick = { onAlign(AlignMode.LEFT) }, modifier = Modifier.testTag("action_align_left")) {
                    Icon(Icons.Default.AlignHorizontalLeft, contentDescription = "Align Left")
                }
                IconButton(onClick = { onAlign(AlignMode.CENTER_X) }, modifier = Modifier.testTag("action_align_center")) {
                    Icon(Icons.Default.AlignHorizontalCenter, contentDescription = "Align Center")
                }
                IconButton(onClick = { onAlign(AlignMode.RIGHT) }, modifier = Modifier.testTag("action_align_right")) {
                    Icon(Icons.Default.AlignHorizontalRight, contentDescription = "Align Right")
                }
                if (selectedCount >= 3) {
                    IconButton(onClick = onDistributeHorizontal, modifier = Modifier.testTag("action_distribute_h")) {
                        Icon(Icons.Default.ViewColumn, contentDescription = "Distribute Horizontally")
                    }
                }
                IconButton(onClick = onCopy, modifier = Modifier.testTag("action_copy")) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
                }
                IconButton(onClick = onCut, modifier = Modifier.testTag("action_cut")) {
                    Icon(Icons.Default.ContentCut, contentDescription = "Cut")
                }
                IconButton(onClick = onDuplicate, modifier = Modifier.testTag("action_duplicate")) {
                    Icon(Icons.Default.LibraryAdd, contentDescription = "Duplicate")
                }
                IconButton(onClick = onBringToFront, modifier = Modifier.testTag("action_to_front")) {
                    Icon(Icons.Default.FlipToFront, contentDescription = "Bring to Front")
                }
                IconButton(onClick = onSendToBack, modifier = Modifier.testTag("action_to_back")) {
                    Icon(Icons.Default.FlipToBack, contentDescription = "Send to Back")
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("action_delete")) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                }
                IconButton(onClick = onDeselect, modifier = Modifier.testTag("action_close")) {
                    Icon(Icons.Default.Close, contentDescription = "Deselect")
                }
            } else if (selectedElement != null) {
                // Single Object Contextual Toolbar
                when (selectedElement) {
                    is PdfTextElement -> {
                        TextButton(onClick = onEditText, modifier = Modifier.testTag("action_edit_text")) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Text", modifier = Modifier.padding(end = 4.dp))
                            Text("Edit")
                        }
                        if (hasRasterBackground) {
                            IconButton(onClick = onCleanTextBackground, modifier = Modifier.testTag("action_clean_bg")) {
                                Icon(Icons.Default.CleaningServices, contentDescription = "Clean Background Behind Text")
                            }
                        }
                        IconButton(onClick = onConsolidateText, modifier = Modifier.testTag("action_consolidate")) {
                            Icon(Icons.Default.MergeType, contentDescription = "Consolidate Text")
                        }
                        IconButton(onClick = onFitTextToBox, modifier = Modifier.testTag("action_fit_text")) {
                            Icon(Icons.Default.FitScreen, contentDescription = "Fit Text to Box")
                        }
                    }
                    is PdfImageElement -> {
                        FilledTonalButton(
                            onClick = onRemoveBackground,
                            modifier = Modifier.testTag("action_remove_background")
                        ) {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                            Text("Remove BG")
                        }
                        if (selectedElement.alphaMaskBitmap != null) {
                            TextButton(onClick = onExportTransparentPng, modifier = Modifier.testTag("action_export_png")) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                                Text("PNG")
                            }
                        }
                        TextButton(onClick = onReplaceImage, modifier = Modifier.testTag("action_replace_image")) {
                            Icon(Icons.Default.Image, contentDescription = "Replace Image", modifier = Modifier.padding(end = 4.dp))
                            Text("Replace")
                        }
                    }
                    is PdfShapeElement -> {
                        TextButton(onClick = onOpenProperties, modifier = Modifier.testTag("action_shape_props")) {
                            Icon(Icons.Default.Tune, contentDescription = "Shape Styling", modifier = Modifier.padding(end = 4.dp))
                            Text("Style")
                        }
                    }
                    is PdfTableElement -> {
                        TextButton(onClick = onOpenProperties, modifier = Modifier.testTag("action_table_props")) {
                            Icon(Icons.Default.TableChart, contentDescription = "Edit Table Cells & Structure", modifier = Modifier.padding(end = 4.dp))
                            Text("Edit Table")
                        }
                    }
                }

                IconButton(onClick = onOpenProperties, modifier = Modifier.testTag("action_props")) {
                    Icon(Icons.Default.Tune, contentDescription = "Properties")
                }
                IconButton(onClick = onCopy, modifier = Modifier.testTag("action_copy")) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
                }
                IconButton(onClick = onCut, modifier = Modifier.testTag("action_cut")) {
                    Icon(Icons.Default.ContentCut, contentDescription = "Cut")
                }
                if (hasClipboard) {
                    IconButton(onClick = onPaste, modifier = Modifier.testTag("action_paste")) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste")
                    }
                }
                IconButton(onClick = onDuplicate, modifier = Modifier.testTag("action_duplicate")) {
                    Icon(Icons.Default.LibraryAdd, contentDescription = "Duplicate")
                }
                IconButton(onClick = onBringForward, modifier = Modifier.testTag("action_forward")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Bring Forward")
                }
                IconButton(onClick = onSendBackward, modifier = Modifier.testTag("action_backward")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Send Backward")
                }
                IconButton(onClick = onToggleLock, modifier = Modifier.testTag("action_lock")) {
                    Icon(
                        if (selectedElement.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = if (selectedElement.isLocked) "Unlock" else "Lock"
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("action_delete")) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                }
                IconButton(onClick = onDeselect, modifier = Modifier.testTag("action_close")) {
                    Icon(Icons.Default.Close, contentDescription = "Deselect")
                }
            }
        }
    }
}
