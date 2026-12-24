package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.agent.AdminAuditEntry
import com.example.ai.agent.AiUserPreferences
import com.example.ai.agent.ConversationSession
import com.example.ai.agent.ResponseDetailPreference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight Material 3 Markdown renderer for AI Chat messages.
 * Supports headings (#/##/###), bold (**text**), inline code (`code`),
 * fenced code blocks (```...```), bullet/numbered lists, and pipe tables (| a | b |).
 */
@Composable
fun ChatMarkdownText(
    text: String,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    val codeBg = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    val codeColor = MaterialTheme.colorScheme.onSurface
    val dividerColor = contentColor.copy(alpha = 0.18f)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> {
                    Text(
                        text = parseInlineMarkdown(block.text, codeBg, codeColor),
                        style = when (block.level) {
                            1 -> MaterialTheme.typography.titleSmall
                            2 -> MaterialTheme.typography.labelLarge
                            else -> MaterialTheme.typography.labelMedium
                        },
                        fontWeight = FontWeight.Bold,
                        color = contentColor
                    )
                }
                is MdBlock.Paragraph -> {
                    Text(
                        text = parseInlineMarkdown(block.text, codeBg, codeColor),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor
                    )
                }
                is MdBlock.BulletItem -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = block.marker,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor.copy(alpha = 0.85f)
                        )
                        Text(
                            text = parseInlineMarkdown(block.text, codeBg, codeColor),
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is MdBlock.CodeBlock -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(codeBg)
                            .padding(8.dp)
                    ) {
                        if (block.language.isNotBlank()) {
                            Text(
                                text = block.language,
                                style = MaterialTheme.typography.labelSmall,
                                color = codeColor.copy(alpha = 0.6f),
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            Text(
                                text = block.code,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = codeColor
                            )
                        }
                    }
                }
                is MdBlock.TableBlock -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(codeBg)
                            .horizontalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        block.rows.forEachIndexed { rIdx, row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { cell ->
                                    Text(
                                        text = cell.trim(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                        color = codeColor
                                    )
                                }
                            }
                            if (rIdx == 0 && block.rows.size > 1) {
                                HorizontalDivider(color = dividerColor)
                            }
                        }
                    }
                }
            }
        }
    }
}

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class BulletItem(val marker: String, val text: String) : MdBlock()
    data class CodeBlock(val language: String, val code: String) : MdBlock()
    data class TableBlock(val rows: List<List<String>>) : MdBlock()
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val lines = raw.lines()
    val result = mutableListOf<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> i++
            trimmed.startsWith("```") -> {
                val lang = trimmed.removePrefix("```").trim()
                val buf = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    buf.add(lines[i])
                    i++
                }
                i++ // skip closing fence
                result.add(MdBlock.CodeBlock(lang, buf.joinToString("\n")))
            }
            trimmed.startsWith("### ") -> {
                result.add(MdBlock.Heading(3, trimmed.removePrefix("### ").trim()))
                i++
            }
            trimmed.startsWith("## ") -> {
                result.add(MdBlock.Heading(2, trimmed.removePrefix("## ").trim()))
                i++
            }
            trimmed.startsWith("# ") -> {
                result.add(MdBlock.Heading(1, trimmed.removePrefix("# ").trim()))
                i++
            }
            trimmed.startsWith("|") && trimmed.endsWith("|") -> {
                val tableRows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val tl = lines[i].trim()
                    if (!tl.startsWith("|") || !tl.endsWith("|")) break
                    val cells = tl.removePrefix("|").removeSuffix("|").split("|")
                    val isSeparator = cells.all { it.trim().matches(Regex("[:\\-\\s]+")) }
                    if (!isSeparator) tableRows.add(cells)
                    i++
                }
                if (tableRows.isNotEmpty()) result.add(MdBlock.TableBlock(tableRows))
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                result.add(MdBlock.BulletItem("•", trimmed.drop(2).trim()))
                i++
            }
            NUMBERED_LIST_REGEX.matches(trimmed) -> {
                val m = NUMBERED_LIST_REGEX.find(trimmed)!!
                result.add(MdBlock.BulletItem("${m.groupValues[1]}.", m.groupValues[2].trim()))
                i++
            }
            else -> {
                result.add(MdBlock.Paragraph(trimmed))
                i++
            }
        }
    }
    return result
}

private val NUMBERED_LIST_REGEX = Regex("^(\\d+)\\.\\s+(.*)$")

private fun parseInlineMarkdown(
    text: String,
    codeBg: Color,
    codeColor: Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    val startLen = length
                    append(text.substring(i + 2, end))
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), startLen, length)
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    val startLen = length
                    append(text.substring(i + 1, end))
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                            color = codeColor
                        ),
                        startLen,
                        length
                    )
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

/**
 * Dialog managing persistent conversation history, user AI preferences,
 * and the 4-level administrative audit log.
 */
@Composable
fun ChatHistoryAndMemoryDialog(
    sessions: List<ConversationSession>,
    activeSessionId: String,
    preferences: AiUserPreferences,
    auditLog: List<AdminAuditEntry>,
    onNewChat: () -> Unit,
    onOpenSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onSavePreferences: (AiUserPreferences) -> Unit,
    onClearAuditLog: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var lang by remember(preferences) { mutableStateOf(preferences.preferredLanguage) }
    var detail by remember(preferences) { mutableStateOf(preferences.responseDetail) }
    var exportFmt by remember(preferences) { mutableStateOf(preferences.preferredExportFormat) }
    var notes by remember(preferences) { mutableStateOf(preferences.designNotes) }
    val timeFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Conversations, Memory & Audit") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("History", maxLines = 1) },
                        icon = { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("tab_memory_history")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Prefs", maxLines = 1) },
                        icon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("tab_memory_prefs")
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Audit", maxLines = 1) },
                        icon = { Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("tab_memory_audit")
                    )
                }

                when (selectedTab) {
                    0 -> {
                        Button(
                            onClick = onNewChat,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_dialog_new_chat")
                        ) {
                            Icon(Icons.Default.AddComment, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start New Chat")
                        }
                        if (sessions.isEmpty()) {
                            Text(
                                "No saved conversations yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(sessions, key = { it.id }) { s ->
                                    val isCurrent = s.id == activeSessionId
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenSession(s.id) }
                                            .testTag("session_item_${s.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.Description,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = s.title,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = buildString {
                                                        append("${s.messages.size} msg")
                                                        if (!s.linkedDocumentTitle.isNullOrBlank()) {
                                                            append(" • ${s.linkedDocumentTitle}")
                                                        }
                                                        append(" • ${timeFormat.format(Date(s.updatedAtMs))}")
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { onDeleteSession(s.id) },
                                                modifier = Modifier.testTag("btn_delete_session_${s.id}")
                                            ) {
                                                Icon(
                                                    Icons.Default.DeleteOutline,
                                                    contentDescription = "Delete conversation",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = lang,
                                onValueChange = { lang = it },
                                label = { Text("Preferred language") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("input_pref_language")
                            )
                            Text("Response detail", style = MaterialTheme.typography.labelMedium)
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ResponseDetailPreference.entries.forEach { opt ->
                                    FilterChip(
                                        selected = detail == opt,
                                        onClick = { detail = opt },
                                        label = { Text(opt.label) },
                                        modifier = Modifier.testTag("chip_pref_detail_${opt.name.lowercase()}")
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = exportFmt,
                                onValueChange = { exportFmt = it },
                                label = { Text("Default export format (PDF/PNG/JPG)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("input_pref_export")
                            )
                            OutlinedTextField(
                                value = notes,
                                onValueChange = { notes = it },
                                label = { Text("Design / workflow notes") },
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth().testTag("input_pref_notes")
                            )
                            Button(
                                onClick = {
                                    onSavePreferences(
                                        AiUserPreferences(
                                            preferredLanguage = lang.ifBlank { "Auto (match user)" },
                                            responseDetail = detail,
                                            preferredExportFormat = exportFmt.ifBlank { "PDF" },
                                            designNotes = notes.trim()
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().testTag("btn_save_ai_prefs")
                            ) {
                                Text("Save Preferences")
                            }
                        }
                    }
                    2 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${auditLog.size} recorded action(s)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = onClearAuditLog,
                                enabled = auditLog.isNotEmpty(),
                                modifier = Modifier.testTag("btn_clear_audit_log")
                            ) {
                                Text("Clear Log")
                            }
                        }
                        if (auditLog.isEmpty()) {
                            Text(
                                "No administrative actions recorded yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(auditLog, key = { it.id }) { entry ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "L${entry.permissionLevel.level} • ${entry.operation} (${entry.approvalStatus})",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = entry.executionResult,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "${entry.resourcesAffected} • ${timeFormat.format(Date(entry.timestampMs))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("btn_close_memory_dialog")) {
                Text("Close")
            }
        }
    )
}
