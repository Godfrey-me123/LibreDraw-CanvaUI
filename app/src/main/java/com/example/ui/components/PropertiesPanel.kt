package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignJustify
import androidx.compose.material.icons.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.FormatAlignRight
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BlendModeType
import com.example.model.ElementOrigin
import com.example.model.ImageFitMode
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import kotlin.math.roundToInt

@Composable
fun PropertiesPanel(
    selectedElement: PdfElement?,
    isLocked: Boolean = selectedElement?.isLocked ?: false,
    onUpdateTextFormatting: (fontFamily: String?, fontSizePt: Float?, isBold: Boolean?, isItalic: Boolean?, isUnderline: Boolean?, colorArgb: Long?, alignment: TextAlignment?, letterSpacing: Float?, lineSpacingMultiplier: Float?) -> Unit,
    onUpdateShapeProperties: (shapeType: ShapeType?, fillColorArgb: Long?, strokeColorArgb: Long?, strokeWidthPt: Float?, clearFill: Boolean) -> Unit,
    onUpdateImageProperties: (fitMode: ImageFitMode?, opacity: Float?, cropRectNormalized: PdfRect?, preserveAspectRatio: Boolean?) -> Unit,
    onUpdateGeometry: (left: Float?, top: Float?, width: Float?, height: Float?, rotation: Float?) -> Unit,
    onUpdateOpacity: (Float) -> Unit,
    onReplaceImage: () -> Unit,
    onFlipHorizontal: () -> Unit = {},
    onFlipVertical: () -> Unit = {},
    onSelectBlendMode: (BlendModeType) -> Unit = {},
    selectedTableCell: Pair<Int, Int>? = null,
    onSelectTableCell: (Int, Int) -> Unit = { _, _ -> },
    onUpdateTableCellText: (Int, Int, String) -> Unit = { _, _, _ -> },
    onUpdateTableCellFill: (Int, Int, Long?) -> Unit = { _, _, _ -> },
    onToggleTableCellBold: (Int, Int) -> Unit = { _, _ -> },
    onInsertTableRow: () -> Unit = {},
    onDeleteTableRow: () -> Unit = {},
    onInsertTableColumn: () -> Unit = {},
    onDeleteTableColumn: () -> Unit = {},
    onMergeTableCellRight: () -> Unit = {},
    onMergeTableCellDown: () -> Unit = {},
    onSplitTableCell: () -> Unit = {},
    onToggleTableCropFallback: () -> Unit = {},
    onUpdateTableBorderColor: (Long) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag("properties_panel"),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (selectedElement) {
                            is PdfTextElement -> "Text Properties"
                            is PdfImageElement -> "Image Properties"
                            is PdfShapeElement -> "Shape & Vector Styling"
                            is PdfTableElement -> "Table Properties (${selectedElement.rows}×${selectedElement.cols})"
                            else -> "Object Properties"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (selectedElement != null) {
                        val originLabel = when (selectedElement.origin) {
                            ElementOrigin.NATIVE_PDF -> "Native PDF Object"
                            ElementOrigin.RECONSTRUCTED_OCR -> {
                                val conf = (selectedElement as? PdfTextElement)?.ocrConfidence
                                if (conf != null) "Reconstructed OCR (${(conf * 100).roundToInt()}%)" else "Reconstructed OCR"
                            }
                            ElementOrigin.AI_SEGMENTED -> {
                                val conf = selectedElement.confidenceScore
                                if (conf != null) "AI-Segmented Object (${(conf * 100).roundToInt()}%)" else "AI-Segmented Object"
                            }
                            ElementOrigin.AI_INPAINTED -> "AI-Reconstructed Background"
                            ElementOrigin.VECTOR_RECONSTRUCTED -> "Reconstructed Vector Shape"
                            ElementOrigin.VIRTUAL_OVERLAY -> "Added Studio Overlay"
                            ElementOrigin.IMPORTED -> "Imported Asset"
                        }
                        Text(
                            text = if (isLocked) "$originLabel • Locked" else originLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("btn_close_properties")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close Properties")
                }
            }

            when (selectedElement) {
                is PdfTextElement -> {
                    TextFormattingSection(
                        element = selectedElement,
                        onUpdate = onUpdateTextFormatting
                    )
                }
                is PdfImageElement -> {
                    ImagePropertiesSection(
                        element = selectedElement,
                        onUpdateImage = onUpdateImageProperties,
                        onReplaceImage = onReplaceImage
                    )
                }
                is PdfShapeElement -> {
                    ShapePropertiesSection(
                        element = selectedElement,
                        onUpdate = onUpdateShapeProperties
                    )
                }
                is PdfTableElement -> {
                    TablePropertiesSection(
                        table = selectedElement,
                        isLocked = isLocked,
                        selectedCell = selectedTableCell ?: (0 to 0),
                        onSelectCell = onSelectTableCell,
                        onUpdateCellText = onUpdateTableCellText,
                        onUpdateCellFill = onUpdateTableCellFill,
                        onToggleCellBold = onToggleTableCellBold,
                        onInsertRow = onInsertTableRow,
                        onDeleteRow = onDeleteTableRow,
                        onInsertColumn = onInsertTableColumn,
                        onDeleteColumn = onDeleteTableColumn,
                        onMergeRight = onMergeTableCellRight,
                        onMergeDown = onMergeTableCellDown,
                        onSplitCell = onSplitTableCell,
                        onToggleCropFallback = onToggleTableCropFallback,
                        onUpdateBorderColor = onUpdateTableBorderColor
                    )
                }
                null -> {
                    Text(
                        "Tap any text, image, table, or vector object on the page to inspect and edit its typography, cells, crop, opacity, border, and coordinates.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Opacity + Interactive Geometry Steppers (X, Y, W, H, Rotation)
            if (selectedElement != null) {
                HorizontalDivider()
                Column {
                    Text(
                        "Object Opacity: ${(selectedElement.opacity * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = selectedElement.opacity,
                        onValueChange = onUpdateOpacity,
                        enabled = !isLocked,
                        valueRange = 0.05f..1f
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onFlipHorizontal,
                        enabled = !isLocked,
                        modifier = Modifier.weight(1f).testTag("btn_flip_horizontal")
                    ) {
                        Text(if (selectedElement.isFlippedH) "Flip H (On)" else "Flip H")
                    }
                    OutlinedButton(
                        onClick = onFlipVertical,
                        enabled = !isLocked,
                        modifier = Modifier.weight(1f).testTag("btn_flip_vertical")
                    ) {
                        Text(if (selectedElement.isFlippedV) "Flip V (On)" else "Flip V")
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Blend Mode", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (mode in BlendModeType.entries) {
                            FilterChip(
                                selected = selectedElement.blendMode == mode,
                                onClick = { if (!isLocked) onSelectBlendMode(mode) },
                                enabled = !isLocked,
                                label = { Text(mode.displayName) },
                                modifier = Modifier.testTag("blend_mode_${mode.name}")
                            )
                        }
                    }
                }
                GeometrySection(
                    element = selectedElement,
                    isLocked = isLocked,
                    onUpdateGeometry = onUpdateGeometry
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextFormattingSection(
    element: PdfTextElement,
    onUpdate: (String?, Float?, Boolean?, Boolean?, Boolean?, Long?, TextAlignment?, Float?, Float?) -> Unit
) {
    val standardFonts = listOf(
        "Arial",
        "Liberation Serif",
        "Times New Roman",
        "Helvetica",
        "Times-Roman",
        "Courier",
        "Roboto",
        "Sans-Serif",
        "Serif",
        "Monospace"
    )
    var fontExpanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ExposedDropdownMenuBox(
            expanded = fontExpanded,
            onExpandedChange = { fontExpanded = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = element.fontFamily,
                onValueChange = {},
                readOnly = true,
                label = { Text("Font Family") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fontExpanded) },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth()
                    .testTag("dropdown_font_family")
            )
            ExposedDropdownMenu(
                expanded = fontExpanded,
                onDismissRequest = { fontExpanded = false }
            ) {
                for (fontName in standardFonts) {
                    DropdownMenuItem(
                        text = { Text(fontName) },
                        onClick = {
                            onUpdate(fontName, null, null, null, null, null, null, null, null)
                            fontExpanded = false
                        }
                    )
                }
            }
        }

        // Font Size & Style
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        val newSize = (element.fontSizePt - 1f).coerceAtLeast(6f)
                        onUpdate(null, newSize, null, null, null, null, null, null, null)
                    },
                    modifier = Modifier.testTag("btn_font_size_minus")
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease Font Size")
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "${element.fontSizePt.toInt()} pt",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                IconButton(
                    onClick = {
                        val newSize = (element.fontSizePt + 1f).coerceAtMost(120f)
                        onUpdate(null, newSize, null, null, null, null, null, null, null)
                    },
                    modifier = Modifier.testTag("btn_font_size_plus")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Increase Font Size")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = element.isBold,
                    onClick = { onUpdate(null, null, !element.isBold, null, null, null, null, null, null) },
                    label = { Icon(Icons.Default.FormatBold, contentDescription = "Bold") },
                    modifier = Modifier.testTag("chip_bold")
                )
                FilterChip(
                    selected = element.isItalic,
                    onClick = { onUpdate(null, null, null, !element.isItalic, null, null, null, null, null) },
                    label = { Icon(Icons.Default.FormatItalic, contentDescription = "Italic") },
                    modifier = Modifier.testTag("chip_italic")
                )
                FilterChip(
                    selected = element.isUnderline,
                    onClick = { onUpdate(null, null, null, null, !element.isUnderline, null, null, null, null) },
                    label = { Icon(Icons.Default.FormatUnderlined, contentDescription = "Underline") },
                    modifier = Modifier.testTag("chip_underline")
                )
            }
        }

        // Alignment
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { onUpdate(null, null, null, null, null, null, TextAlignment.LEFT, null, null) },
                modifier = Modifier.testTag("align_left")
            ) {
                Icon(
                    Icons.Default.FormatAlignLeft,
                    contentDescription = "Align Left",
                    tint = if (element.alignment == TextAlignment.LEFT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { onUpdate(null, null, null, null, null, null, TextAlignment.CENTER, null, null) },
                modifier = Modifier.testTag("align_center")
            ) {
                Icon(
                    Icons.Default.FormatAlignCenter,
                    contentDescription = "Align Center",
                    tint = if (element.alignment == TextAlignment.CENTER) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { onUpdate(null, null, null, null, null, null, TextAlignment.RIGHT, null, null) },
                modifier = Modifier.testTag("align_right")
            ) {
                Icon(
                    Icons.Default.FormatAlignRight,
                    contentDescription = "Align Right",
                    tint = if (element.alignment == TextAlignment.RIGHT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { onUpdate(null, null, null, null, null, null, TextAlignment.JUSTIFY, null, null) },
                modifier = Modifier.testTag("align_justify")
            ) {
                Icon(
                    Icons.Default.FormatAlignJustify,
                    contentDescription = "Align Justify",
                    tint = if (element.alignment == TextAlignment.JUSTIFY) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Letter & Line Spacing
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Letter Spacing: ${String.format("%.2f", element.letterSpacing)}", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = element.letterSpacing,
                    onValueChange = { onUpdate(null, null, null, null, null, null, null, it, null) },
                    valueRange = -0.05f..0.4f
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Line Spacing: ${String.format("%.2f", element.lineSpacingMultiplier)}x", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = element.lineSpacingMultiplier,
                    onValueChange = { onUpdate(null, null, null, null, null, null, null, null, it) },
                    valueRange = 0.8f..2.2f
                )
            }
        }

        // Color Palette
        Text("Text Color", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val palette = listOf(
            0xFF000000L, 0xFF1E293BL, 0xFF2563EBL, 0xFF059669L,
            0xFFDC2626L, 0xFFD97706L, 0xFF7C3AEDL, 0xFF475569L, 0xFFFFFFFFL
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (colorVal in palette) {
                val isSelected = element.colorArgb == colorVal
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(colorVal))
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.LightGray,
                            shape = CircleShape
                        )
                        .clickable { onUpdate(null, null, null, null, null, colorVal, null, null, null) }
                )
            }
        }
    }
}

@Composable
private fun ImagePropertiesSection(
    element: PdfImageElement,
    onUpdateImage: (fitMode: ImageFitMode?, opacity: Float?, cropRectNormalized: PdfRect?, preserveAspectRatio: Boolean?) -> Unit,
    onReplaceImage: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = onReplaceImage,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn_props_replace_image")
        ) {
            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
            Text("Replace Image (Photo Picker)")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            FilterChip(
                selected = element.preserveAspectRatio,
                onClick = { onUpdateImage(null, null, null, !element.preserveAspectRatio) },
                leadingIcon = { Icon(Icons.Default.AspectRatio, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Lock Aspect Ratio") }
            )
            OutlinedButton(
                onClick = { onUpdateImage(null, null, PdfRect(0f, 0f, 1f, 1f), null) }
            ) {
                Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Reset Crop")
            }
        }

        Text("Image Scaling & Fit Mode", style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = element.fitMode == ImageFitMode.FIT_CENTER,
                onClick = { onUpdateImage(ImageFitMode.FIT_CENTER, null, null, null) },
                label = { Text("Fit Center") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = element.fitMode == ImageFitMode.FILL_CROP,
                onClick = { onUpdateImage(ImageFitMode.FILL_CROP, null, null, null) },
                label = { Text("Fill / Crop") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = element.fitMode == ImageFitMode.STRETCH,
                onClick = { onUpdateImage(ImageFitMode.STRETCH, null, null, null) },
                label = { Text("Stretch") },
                modifier = Modifier.weight(1f)
            )
        }

        // Crop Inset Sliders
        val hInset = element.cropNormalizedRect.left.coerceIn(0f, 0.35f)
        val vInset = element.cropNormalizedRect.top.coerceIn(0f, 0.35f)
        Text("Crop Horizontal Trim: ${(hInset * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
        Slider(
            value = hInset,
            onValueChange = { inset ->
                onUpdateImage(null, null, PdfRect(inset, vInset, 1f - inset, 1f - vInset), null)
            },
            valueRange = 0f..0.35f
        )
        Text("Crop Vertical Trim: ${(vInset * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
        Slider(
            value = vInset,
            onValueChange = { inset ->
                onUpdateImage(null, null, PdfRect(hInset, inset, 1f - hInset, 1f - inset), null)
            },
            valueRange = 0f..0.35f
        )
    }
}

@Composable
private fun ShapePropertiesSection(
    element: PdfShapeElement,
    onUpdate: (ShapeType?, Long?, Long?, Float?, Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Shape Type", style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (st in ShapeType.values()) {
                FilterChip(
                    selected = element.shapeType == st,
                    onClick = { onUpdate(st, null, null, null, false) },
                    label = { Text(st.name.lowercase().replaceFirstChar { it.uppercase() }) }
                )
            }
        }

        // Fill Color Palette
        Text("Fill Color", style = MaterialTheme.typography.bodySmall)
        val fillPalette = listOf(
            0xFF2563EBL, 0xFF10B981L, 0xFFEF4444L, 0xFFF59E0BL,
            0xFF8B5CF6L, 0xFF0F172AL, 0xFFF1F5F9L
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = element.fillColorArgb == null,
                onClick = { onUpdate(null, null, null, null, true) },
                label = { Text("None") }
            )
            for (c in fillPalette) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(c))
                        .border(
                            width = if (element.fillColorArgb == c) 3.dp else 1.dp,
                            color = if (element.fillColorArgb == c) MaterialTheme.colorScheme.primary else Color.LightGray,
                            shape = CircleShape
                        )
                        .clickable { onUpdate(null, c, null, null, false) }
                )
            }
        }

        // Border / Stroke Color Palette
        Text("Border / Stroke Color", style = MaterialTheme.typography.bodySmall)
        val strokePalette = listOf(
            0xFF0F172AL, 0xFF2563EBL, 0xFF059669L, 0xFFDC2626L,
            0xFFD97706L, 0xFF7C3AEDL, 0xFF64748BL
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (sc in strokePalette) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(sc))
                        .border(
                            width = if (element.strokeColorArgb == sc) 3.dp else 1.dp,
                            color = if (element.strokeColorArgb == sc) MaterialTheme.colorScheme.primary else Color.LightGray,
                            shape = CircleShape
                        )
                        .clickable { onUpdate(null, null, sc, null, false) }
                )
            }
        }

        // Stroke Width
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Border Width: ${String.format("%.1f", element.strokeWidthPt)} pt")
            Row {
                IconButton(onClick = {
                    onUpdate(null, null, null, (element.strokeWidthPt - 0.5f).coerceAtLeast(0.5f), false)
                }) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease Stroke")
                }
                IconButton(onClick = {
                    onUpdate(null, null, null, (element.strokeWidthPt + 0.5f).coerceAtMost(12f), false)
                }) {
                    Icon(Icons.Default.Add, contentDescription = "Increase Stroke")
                }
            }
        }
    }
}

@Composable
private fun GeometrySection(
    element: PdfElement,
    isLocked: Boolean,
    onUpdateGeometry: (left: Float?, top: Float?, width: Float?, height: Float?, rotation: Float?) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Geometry & Transform (pt / deg)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("X: ${element.bounds.left.toInt()}", style = MaterialTheme.typography.bodySmall)
                Text("Y: ${element.bounds.top.toInt()}", style = MaterialTheme.typography.bodySmall)
                Text("W: ${element.bounds.width.toInt()}", style = MaterialTheme.typography.bodySmall)
                Text("H: ${element.bounds.height.toInt()}", style = MaterialTheme.typography.bodySmall)
                Text("Rot: ${element.rotation.toInt()}°", style = MaterialTheme.typography.bodySmall)
            }
            if (!isLocked) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = false,
                        onClick = { onUpdateGeometry(element.bounds.left - 5f, null, null, null, null) },
                        label = { Text("X-5") }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { onUpdateGeometry(element.bounds.left + 5f, null, null, null, null) },
                        label = { Text("X+5") }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { onUpdateGeometry(null, null, element.bounds.width + 10f, null, null) },
                        label = { Text("W+10") }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { onUpdateGeometry(null, null, null, null, (element.rotation + 15f) % 360f) },
                        leadingIcon = { Icon(Icons.Default.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("+15°") }
                    )
                }
            }
        }
    }
}

@Composable
private fun TablePropertiesSection(
    table: PdfTableElement,
    isLocked: Boolean,
    selectedCell: Pair<Int, Int>,
    onSelectCell: (Int, Int) -> Unit,
    onUpdateCellText: (Int, Int, String) -> Unit,
    onUpdateCellFill: (Int, Int, Long?) -> Unit,
    onToggleCellBold: (Int, Int) -> Unit,
    onInsertRow: () -> Unit,
    onDeleteRow: () -> Unit,
    onInsertColumn: () -> Unit,
    onDeleteColumn: () -> Unit,
    onMergeRight: () -> Unit,
    onMergeDown: () -> Unit,
    onSplitCell: () -> Unit,
    onToggleCropFallback: () -> Unit,
    onUpdateBorderColor: (Long) -> Unit
) {
    val activeRow = selectedCell.first.coerceIn(0, (table.rows - 1).coerceAtLeast(0))
    val activeCol = selectedCell.second.coerceIn(0, (table.cols - 1).coerceAtLeast(0))
    val currentCell = table.coveringCellAt(activeRow, activeCol)
    var draftText by remember(table.id, activeRow, activeCol, currentCell?.text) {
        mutableStateOf(currentCell?.text ?: "")
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Tap a Cell to Edit (${table.rows} rows × ${table.cols} cols)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)

        // Compact interactive cell picker grid
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .horizontalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (r in 0 until table.rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (c in 0 until table.cols) {
                        if (table.isCoveredByMerge(r, c)) continue
                        val cellObj = table.coveringCellAt(r, c)
                        val isSelected = currentCell?.id == cellObj?.id || (r == activeRow && c == activeCol)
                        val spanTag = if ((cellObj?.colSpan ?: 1) > 1 || (cellObj?.rowSpan ?: 1) > 1) {
                            " [${cellObj?.rowSpan}×${cellObj?.colSpan}]"
                        } else ""
                        val label = (cellObj?.text?.ifBlank { "R${r + 1}C${c + 1}" } ?: "R${r + 1}C${c + 1}") + spanTag
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectCell(r, c) },
                            label = {
                                Text(
                                    label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (cellObj?.isBold == true) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            modifier = Modifier.testTag("table_cell_${r}_${c}")
                        )
                    }
                }
            }
        }

        // Selected cell editor
        OutlinedTextField(
            value = draftText,
            onValueChange = { draftText = it },
            label = { Text("Cell R${activeRow + 1}C${activeCol + 1} Text") },
            enabled = !isLocked,
            singleLine = false,
            maxLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("input_table_cell_text")
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onUpdateCellText(activeRow, activeCol, draftText) },
                enabled = !isLocked,
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_apply_table_cell")
            ) {
                Text("Apply Cell")
            }
            FilterChip(
                selected = currentCell?.isBold == true,
                onClick = { if (!isLocked) onToggleCellBold(activeRow, activeCol) },
                enabled = !isLocked,
                leadingIcon = { Icon(Icons.Default.FormatBold, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Bold") },
                modifier = Modifier.testTag("btn_table_cell_bold")
            )
        }

        // Cell background tint
        Text("Cell Fill Color", style = MaterialTheme.typography.labelSmall)
        val cellFills = listOf(0xFFFFFFFFL, 0xFFE2E8F0L, 0xFFDBEAFEL, 0xFFD1FAE5L, 0xFFFEF3C7L, 0xFFFEE2E2L, 0xFF0F172AL)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = currentCell?.fillColorArgb == null,
                onClick = { if (!isLocked) onUpdateCellFill(activeRow, activeCol, null) },
                label = { Text("Clear") }
            )
            for (fill in cellFills) {
                Surface(
                    shape = CircleShape,
                    onClick = { if (!isLocked) onUpdateCellFill(activeRow, activeCol, fill) },
                    modifier = Modifier.size(48.dp),
                    color = Color.Transparent
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(fill))
                                .border(
                                    width = if (currentCell?.fillColorArgb == fill) 3.dp else 1.dp,
                                    color = if (currentCell?.fillColorArgb == fill) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }
        }

        // Row & column structure controls
        Text("Rows, Columns & Cell Spans", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = onInsertRow, enabled = !isLocked, modifier = Modifier.testTag("btn_table_add_row")) {
                Text("+ Row")
            }
            OutlinedButton(onClick = onDeleteRow, enabled = !isLocked && table.rows > 1, modifier = Modifier.testTag("btn_table_del_row")) {
                Text("- Row")
            }
            OutlinedButton(onClick = onInsertColumn, enabled = !isLocked, modifier = Modifier.testTag("btn_table_add_col")) {
                Text("+ Col")
            }
            OutlinedButton(onClick = onDeleteColumn, enabled = !isLocked && table.cols > 1, modifier = Modifier.testTag("btn_table_del_col")) {
                Text("- Col")
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = onMergeRight, enabled = !isLocked && activeCol < table.cols - 1, modifier = Modifier.testTag("btn_table_merge_right")) {
                Text("Merge Right")
            }
            OutlinedButton(onClick = onMergeDown, enabled = !isLocked && activeRow < table.rows - 1, modifier = Modifier.testTag("btn_table_merge_down")) {
                Text("Merge Down")
            }
            OutlinedButton(
                onClick = onSplitCell,
                enabled = !isLocked && ((currentCell?.rowSpan ?: 1) > 1 || (currentCell?.colSpan ?: 1) > 1),
                modifier = Modifier.testTag("btn_table_split_cell")
            ) {
                Text("Split")
            }
        }

        // Border color + fallback crop snapshot
        Text("Grid Border Color", style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (bc in listOf(0xFF0F172AL, 0xFF475569L, 0xFF2563EBL, 0xFF059669L)) {
                Surface(
                    shape = CircleShape,
                    onClick = { if (!isLocked) onUpdateBorderColor(bc) },
                    modifier = Modifier.size(48.dp),
                    color = Color.Transparent
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(bc))
                                .border(
                                    width = if (table.borderColorArgb == bc) 3.dp else 1.dp,
                                    color = if (table.borderColorArgb == bc) MaterialTheme.colorScheme.primary else Color.LightGray,
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }
        }

        if (table.originalTableCropBitmap != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Use Original Crop Snapshot", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text(
                        "Preserves exact original table styling if a complex scanned layout looks off.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = table.useOriginalCropFallback,
                    onCheckedChange = { if (!isLocked) onToggleCropFallback() },
                    modifier = Modifier.testTag("switch_table_crop_fallback")
                )
            }
        }
    }
}

