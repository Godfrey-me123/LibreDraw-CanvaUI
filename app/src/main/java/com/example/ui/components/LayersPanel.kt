package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.ObjectGroup
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import kotlin.math.roundToInt

@Composable
fun LayersPanel(
    page: PdfPageModel?,
    selectedElementIds: Set<String>,
    onSelectElement: (String, Boolean) -> Unit,
    onSelectGroupElements: (Set<String>) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onRenameElement: (String, String) -> Unit,
    onDuplicateElement: (String) -> Unit,
    onDeleteElement: (String) -> Unit,
    onReorderElement: (String, Int) -> Unit,
    onToggleGroupVisibility: (String) -> Unit,
    onToggleGroupLock: (String) -> Unit,
    onToggleGroupExpanded: (String) -> Unit,
    onRenameGroup: (String, String) -> Unit,
    onUngroup: (String) -> Unit,
    onToggleNativeOcg: (String) -> Unit,
    onOpenBackgroundPanel: () -> Unit,
    onClose: () -> Unit,
    onRestoreElement: (String) -> Unit = {},
    onMergeSelectedImages: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf<LayerCategory?>(null) }
    var showDeletedObjects by remember { mutableStateOf(false) }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var renameGroupTargetId by remember { mutableStateOf<String?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    Surface(
        modifier = modifier.testTag("layers_panel"),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp
    ) {
        if (page == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                Text("No page active")
            }
            return@Surface
        }

        val allTopOrdered = remember(page.elements) {
            page.activeElements.sortedByDescending { it.zIndex }
        }
        val filteredElements = remember(allTopOrdered, selectedCategory) {
            if (selectedCategory == null) allTopOrdered
            else allTopOrdered.filter { it.layerCategory == selectedCategory }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header explicitly distinguishing Virtual Object Tree vs Native OCG Layers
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
                    Icon(Icons.Default.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            text = if (page.nativeOcgLayers.isNotEmpty()) {
                                "Layers & Virtual Object Tree"
                            } else {
                                "Virtual Object Tree"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (page.nativeOcgLayers.isNotEmpty()) {
                                "Page ${page.pageIndex + 1} • Native OCGs + ${allTopOrdered.size} objects"
                            } else {
                                "Page ${page.pageIndex + 1} • No native PDF OCG layers • ${allTopOrdered.size} objects"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("btn_close_layers")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close Layers Panel")
                }
            }

            // Category Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All (${allTopOrdered.size})") }
                )
                val catLabels = listOf(
                    LayerCategory.TEXT to "Text",
                    LayerCategory.IMAGES to "Images",
                    LayerCategory.PERSON to "Person",
                    LayerCategory.SIGNATURE to "Signature",
                    LayerCategory.LOGO to "Logo",
                    LayerCategory.STAMP to "Stamp",
                    LayerCategory.LINE to "Line",
                    LayerCategory.TABLE to "Table",
                    LayerCategory.TABLE_CELL to "Cell",
                    LayerCategory.FORM_FIELD to "Form",
                    LayerCategory.CHECKBOX to "Checkbox",
                    LayerCategory.WATERMARK to "Watermark",
                    LayerCategory.CHART to "Chart",
                    LayerCategory.VECTOR_GRAPHICS to "Vectors",
                    LayerCategory.SHAPES to "Shapes",
                    LayerCategory.RECONSTRUCTED to "OCR/AI",
                    LayerCategory.BACKGROUND to "Background",
                    LayerCategory.ANNOTATIONS to "Annot"
                )
                for ((cat, label) in catLabels) {
                    val count = allTopOrdered.count { it.layerCategory == cat }
                    if (count > 0) {
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                            label = { Text("$label ($count)") }
                        )
                    }
                }
            }

            val selectedImageCount = remember(selectedElementIds, allTopOrdered) {
                allTopOrdered.count { it.id in selectedElementIds && it is PdfImageElement }
            }
            if (selectedImageCount >= 2) {
                OutlinedButton(
                    onClick = onMergeSelectedImages,
                    modifier = Modifier.fillMaxWidth().testTag("btn_merge_selected_images")
                ) {
                    Text("Merge Selected Image Layers ($selectedImageCount)")
                }
            }

            HorizontalDivider()

            val rowHeightPx = with(LocalDensity.current) { 58.dp.toPx() }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Native PDF OCG Layers Section (only when genuinely present in PDF catalog)
                if (page.nativeOcgLayers.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Native PDF Layers (OCG)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                for (ocg in page.nativeOcgLayers) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(ocg.name, style = MaterialTheme.typography.bodyMedium)
                                        Switch(
                                            checked = ocg.visible,
                                            onCheckedChange = { onToggleNativeOcg(ocg.name) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Group Hierarchy Cards
                if (page.groups.isNotEmpty() && selectedCategory == null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (group in page.groups) {
                                GroupNodeHeader(
                                    group = group,
                                    memberCount = allTopOrdered.count { it.groupId == group.id },
                                    onSelectMembers = {
                                        val memberIds = allTopOrdered.filter { it.groupId == group.id }.map { it.id }.toSet()
                                        onSelectGroupElements(memberIds)
                                    },
                                    onToggleExpand = { onToggleGroupExpanded(group.id) },
                                    onToggleVisibility = { onToggleGroupVisibility(group.id) },
                                    onToggleLock = { onToggleGroupLock(group.id) },
                                    onRename = {
                                        renameGroupTargetId = group.id
                                        renameDraft = group.name
                                    },
                                    onUngroup = { onUngroup(group.id) }
                                )
                            }
                        }
                    }
                }

                // Individual Object Layers (draggable & reorderable)
                itemsIndexed(filteredElements, key = { _, e -> e.id }) { visualIdx, elem ->
                    val globalVisualIdx = allTopOrdered.indexOfFirst { it.id == elem.id }
                    val isGroupedHidden = elem.groupId != null && !(page.groups.find { it.id == elem.groupId }?.isExpanded ?: true)
                    if (!isGroupedHidden) {
                        val groupName = elem.groupId?.let { gid -> page.groups.find { it.id == gid }?.name }
                        ObjectLayerRow(
                            element = elem,
                            groupName = groupName,
                            isSelected = elem.id in selectedElementIds,
                            isEffectivelyLocked = page.isEffectivelyLocked(elem),
                            canMoveUp = globalVisualIdx > 0,
                            canMoveDown = globalVisualIdx in 0 until allTopOrdered.lastIndex,
                            rowHeightPx = rowHeightPx,
                            onClick = { onSelectElement(elem.id, false) },
                            onToggleVisibility = { onToggleVisibility(elem.id) },
                            onToggleLock = { onToggleLock(elem.id) },
                            onMoveUp = { onReorderElement(elem.id, (globalVisualIdx - 1).coerceAtLeast(0)) },
                            onMoveDown = { onReorderElement(elem.id, (globalVisualIdx + 1).coerceAtMost(allTopOrdered.lastIndex)) },
                            onDragReorderDelta = { steps ->
                                if (steps != 0 && globalVisualIdx >= 0) {
                                    onReorderElement(elem.id, (globalVisualIdx + steps).coerceIn(0, allTopOrdered.lastIndex))
                                }
                            },
                            onRename = {
                                renameTargetId = elem.id
                                renameDraft = elem.displayName
                            },
                            onDuplicate = { onDuplicateElement(elem.id) },
                            onDelete = { onDeleteElement(elem.id) }
                        )
                    }
                }

                // Page Background Virtual Entry at Bottom
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenBackgroundPanel)
                            .testTag("layer_page_background_row")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.Wallpaper,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = page.backgroundConfig.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (page.backgroundConfig.isRemoved) "Background Removed • Tap to manage"
                                    else "Page Background • Tap to edit color/image",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (page.backgroundConfig.isLocked) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = "Locked",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Expandable Deleted Objects (Recoverable) section
                if (page.deletedElements.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("deleted_objects_section")
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showDeletedObjects = !showDeletedObjects },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                        Text(
                                            "Deleted Objects (${page.deletedElements.size})",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Icon(
                                        if (showDeletedObjects) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (showDeletedObjects) "Collapse deleted objects" else "Expand deleted objects"
                                    )
                                }
                                if (showDeletedObjects) {
                                    for (deleted in page.deletedElements) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = deleted.displayName,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = { onRestoreElement(deleted.id) },
                                                modifier = Modifier.testTag("btn_restore_${deleted.id}")
                                            ) {
                                                Text("Restore")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Rename Element Dialog
    if (renameTargetId != null) {
        RenameLayerDialog(
            title = "Rename Layer Object",
            currentName = renameDraft,
            onDismiss = { renameTargetId = null },
            onConfirm = { newName ->
                renameTargetId?.let { onRenameElement(it, newName) }
                renameTargetId = null
            }
        )
    }

    // Rename Group Dialog
    if (renameGroupTargetId != null) {
        RenameLayerDialog(
            title = "Rename Group",
            currentName = renameDraft,
            onDismiss = { renameGroupTargetId = null },
            onConfirm = { newName ->
                renameGroupTargetId?.let { onRenameGroup(it, newName) }
                renameGroupTargetId = null
            }
        )
    }
}

@Composable
private fun GroupNodeHeader(
    group: ObjectGroup,
    memberCount: Int,
    onSelectMembers: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleVisibility: () -> Unit,
    onToggleLock: () -> Unit,
    onRename: () -> Unit,
    onUngroup: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelectMembers)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onToggleExpand) {
                Icon(
                    if (group.isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (group.isExpanded) "Collapse group" else "Expand group"
                )
            }
            Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(group.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$memberCount objects", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onToggleVisibility) {
                Icon(
                    if (group.isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = "Toggle group visibility",
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onToggleLock) {
                Icon(
                    if (group.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = "Toggle group lock",
                    modifier = Modifier.size(18.dp)
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Group options", modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Rename Group") },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = { menuOpen = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Ungroup") },
                        leadingIcon = { Icon(Icons.Default.FolderOff, contentDescription = null) },
                        onClick = { menuOpen = false; onUngroup() }
                    )
                }
            }
        }
    }
}

@Composable
private fun ObjectLayerRow(
    element: PdfElement,
    groupName: String?,
    isSelected: Boolean,
    isEffectivelyLocked: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    rowHeightPx: Float,
    onClick: () -> Unit,
    onToggleVisibility: () -> Unit,
    onToggleLock: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDragReorderDelta: (Int) -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    val bgColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent

    val icon = when (element) {
        is PdfTextElement -> Icons.Default.TextFields
        is PdfImageElement -> Icons.Default.Image
        is PdfTableElement -> Icons.Default.TableChart
        is PdfShapeElement -> if (element.isVectorPath) Icons.Default.Polyline else Icons.Default.Category
    }

    val originTag = when (element.origin) {
        ElementOrigin.NATIVE_PDF -> "Native"
        ElementOrigin.RECONSTRUCTED_OCR -> "OCR"
        ElementOrigin.VIRTUAL_OVERLAY -> "Overlay"
        ElementOrigin.IMPORTED -> "Imported"
        ElementOrigin.AI_SEGMENTED -> "AI Seg"
        ElementOrigin.AI_INPAINTED -> "Inpaint"
        ElementOrigin.VECTOR_RECONSTRUCTED -> "Vector Rec"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (groupName != null) Modifier.padding(start = 12.dp) else Modifier
            )
            .graphicsLayer { translationY = dragOffsetY }
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("layer_row_${element.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Drag-to-reorder handle (long press + drag vertically)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .pointerInput(element.id, rowHeightPx) {
                    detectDragGesturesAfterLongPress(
                        onDragEnd = {
                            val steps = (dragOffsetY / rowHeightPx).roundToInt()
                            dragOffsetY = 0f
                            onDragReorderDelta(steps)
                        },
                        onDragCancel = { dragOffsetY = 0f },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragOffsetY += dragAmount.y
                        }
                    )
                }
        ) {
            Icon(
                Icons.Default.DragHandle,
                contentDescription = "Drag to reorder layer",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        val thumbBmp = (element as? PdfImageElement)?.bitmap
        if (thumbBmp != null) {
            Image(
                bitmap = thumbBmp.asImageBitmap(),
                contentDescription = "${element.displayName} thumbnail",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (element.isVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = element.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (element.isVisible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(originTag)
                    element.confidenceScore?.let { conf ->
                        append(" • ${(conf * 100).roundToInt()}%")
                    }
                    if (element.categoryOverride != null) {
                        append(" • ${element.layerCategory.displayName}")
                    }
                    if (groupName != null) append(" • $groupName")
                    if (!element.isVisible) append(" • Hidden")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onToggleVisibility, modifier = Modifier.testTag("layer_vis_${element.id}")) {
            Icon(
                if (element.isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                contentDescription = if (element.isVisible) "Hide layer" else "Show layer",
                modifier = Modifier.size(18.dp)
            )
        }

        IconButton(onClick = onToggleLock, modifier = Modifier.testTag("layer_lock_${element.id}")) {
            Icon(
                if (isEffectivelyLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                contentDescription = if (isEffectivelyLocked) "Unlock layer" else "Lock layer",
                tint = if (isEffectivelyLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Layer options", modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Move Up") },
                    enabled = canMoveUp,
                    leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
                    onClick = { menuOpen = false; onMoveUp() }
                )
                DropdownMenuItem(
                    text = { Text("Move Down") },
                    enabled = canMoveDown,
                    leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
                    onClick = { menuOpen = false; onMoveDown() }
                )
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    onClick = { menuOpen = false; onRename() }
                )
                DropdownMenuItem(
                    text = { Text("Duplicate") },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    onClick = { menuOpen = false; onDuplicate() }
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Delete") },
                    leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun RenameLayerDialog(
    title: String,
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draft by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Layer Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(draft) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
