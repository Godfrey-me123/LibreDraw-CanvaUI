package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.example.model.BackgroundComplexity
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import kotlin.math.roundToInt

@Composable
fun BackgroundPanel(
    page: PdfPageModel?,
    hasSelectedText: Boolean,
    ocrInProgress: Boolean,
    backgroundWarning: String?,
    onSetColor: (Long?, Boolean) -> Unit,
    onPickBackgroundImage: (Boolean) -> Unit,
    onUpdateTransform: (opacity: Float?, crop: PdfRect?, offsetX: Float?, offsetY: Float?, scale: Float?, applyAll: Boolean) -> Unit,
    onToggleLock: () -> Unit,
    onRemoveBackground: (Boolean) -> Unit,
    onRestoreOriginal: (Boolean) -> Unit,
    onRunOcrReconstruction: () -> Unit,
    onCleanSelectedTextBackground: () -> Unit,
    onSetTransparentBackground: (Boolean) -> Unit = {},
    onSetBackgroundBlur: (Float) -> Unit = {},
    editOriginalBackground: Boolean = false,
    onToggleEditOriginal: () -> Unit = {},
    onCommitAsOriginal: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var applyToAllPages by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.testTag("background_panel"),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp
    ) {
        if (page == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(20.dp)) { Text("No page selected") }
            return@Surface
        }

        val bg = page.backgroundConfig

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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Wallpaper, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Page Background Manager", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = when {
                                editOriginalBackground -> "Editing Copy + Original Snapshot"
                                bg.isCustomBackground -> "Added / Modified Editing Background"
                                bg.hasOriginalRasterBackground -> "Original PDF Page Background"
                                else -> "Standard White PDF Paper"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (editOriginalBackground) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("btn_close_background")) {
                    Icon(Icons.Default.Close, contentDescription = "Close Background Panel")
                }
            }

            // Warning banner for complex photo/patterned backgrounds
            val activeWarning = backgroundWarning ?: if (page.backgroundComplexity == BackgroundComplexity.TEXTURED_OR_PHOTO) {
                "Complex textured/photo background detected — full background cleaning may preserve subtle artifacts."
            } else null

            if (activeWarning != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(
                            text = activeWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // Apply to all pages toggle + Background Lock
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Apply changes to all pages", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = applyToAllPages,
                            onCheckedChange = { applyToAllPages = it },
                            modifier = Modifier.testTag("switch_bg_apply_all")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Also update Original background", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Applies color, image & cleanup edits to Original snapshot too",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = editOriginalBackground,
                            onCheckedChange = { onToggleEditOriginal() },
                            modifier = Modifier.testTag("switch_bg_edit_original")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Lock background layer", style = MaterialTheme.typography.bodyMedium)
                        FilterChip(
                            selected = bg.isLocked,
                            onClick = onToggleLock,
                            leadingIcon = {
                                Icon(
                                    if (bg.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(if (bg.isLocked) "Locked" else "Unlocked") }
                        )
                    }
                }
            }

            // Background Color Palette
            Text("Background Paper Color", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            val bgColors = listOf<Pair<Long?, String>>(
                null to "Default",
                0xFFFFFBF0L to "Cream",
                0xFFF1F5F9L to "Slate",
                0xFFE0F2FEL to "Sky",
                0xFFDCFCE7L to "Mint",
                0xFFFCE7F3L to "Rose",
                0xFF1E293BL to "Dark"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for ((colorVal, label) in bgColors) {
                    val isSelected = !bg.isRemoved && bg.colorArgb == colorVal
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colorVal?.let { Color(it) } ?: Color.White)
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.LightGray,
                                    shape = CircleShape
                                )
                                .clickable { onSetColor(colorVal, applyToAllPages) }
                                .testTag("bg_color_$label")
                        )
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Background Opacity Slider
            Column {
                Text(
                    "Background Opacity: ${(bg.opacity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = bg.opacity,
                    onValueChange = { onUpdateTransform(it, null, null, null, null, applyToAllPages) },
                    valueRange = 0.05f..1f
                )
            }

            // Transparent Background & Background Blur Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Transparent Background (Alpha PNG)", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = bg.isTransparent,
                    onCheckedChange = onSetTransparentBackground,
                    modifier = Modifier.testTag("switch_bg_transparent")
                )
            }
            Column {
                Text(
                    "Background Blur: ${bg.backgroundBlurRadiusPx.roundToInt()} px",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = bg.backgroundBlurRadiusPx,
                    onValueChange = onSetBackgroundBlur,
                    enabled = bg.imageBitmap != null && !bg.isRemoved,
                    valueRange = 0f..24f,
                    modifier = Modifier.testTag("slider_bg_blur")
                )
            }

            // Background Image Controls (Import / Replace + Crop / Reposition / Scale)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onPickBackgroundImage(applyToAllPages) },
                    modifier = Modifier.weight(1f).testTag("btn_bg_import_image")
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text(if (bg.imageBitmap != null) "Replace Image" else "Import Image")
                }
            }

            if (bg.imageBitmap != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Background Image Crop & Reposition", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                        Text("Scale: ${(bg.scale * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = bg.scale,
                            onValueChange = { onUpdateTransform(null, null, null, null, it, applyToAllPages) },
                            valueRange = 0.5f..2.0f
                        )

                        val cropInsetX = bg.cropRectNormalized.left.coerceIn(0f, 0.4f)
                        Text("Horizontal Crop Trim: ${(cropInsetX * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = cropInsetX,
                            onValueChange = { inset ->
                                val c = PdfRect(inset, bg.cropRectNormalized.top, 1f - inset, bg.cropRectNormalized.bottom)
                                onUpdateTransform(null, c, null, null, null, applyToAllPages)
                            },
                            valueRange = 0f..0.35f
                        )

                        Text("Position Offset X: ${bg.offsetXPt.roundToInt()} pt", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = bg.offsetXPt,
                            onValueChange = { onUpdateTransform(null, null, it, null, null, applyToAllPages) },
                            valueRange = -150f..150f
                        )
                    }
                }
            }

            // Remove / Restore Original Background
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onRemoveBackground(applyToAllPages) },
                    modifier = Modifier.weight(1f).testTag("btn_bg_remove")
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" Remove", maxLines = 1)
                }
                Button(
                    onClick = { onRestoreOriginal(applyToAllPages) },
                    modifier = Modifier.weight(1f).testTag("btn_bg_restore")
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" Restore Orig", maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = { onCommitAsOriginal(applyToAllPages) },
                modifier = Modifier.fillMaxWidth().testTag("btn_bg_commit_original")
            ) {
                Text("Commit Active Background as New Original", maxLines = 1)
            }

            HorizontalDivider()

            // Flattened / Scanned PDF Reconstruction & Background Inpainting
            Text("Flattened & Scanned Page Tools", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRunOcrReconstruction,
                    enabled = !ocrInProgress,
                    modifier = Modifier.weight(1f).testTag("btn_bg_run_ocr")
                ) {
                    if (ocrInProgress) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Text(" OCR Rebuild", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onCleanSelectedTextBackground,
                    enabled = hasSelectedText,
                    modifier = Modifier.weight(1f).testTag("btn_bg_clean_region")
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" Clean Region", maxLines = 1)
                }
            }
        }
    }
}
