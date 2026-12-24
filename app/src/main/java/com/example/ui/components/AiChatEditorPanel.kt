package com.example.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import com.example.ai.agent.AiChatMessage
import com.example.ai.agent.AiChatMode
import com.example.ai.agent.ChatRole
import com.example.ai.agent.PendingAgentConfirmation
import com.example.ai.tools.ToolExecutionResult

private val DEFAULT_CHAT_SUGGESTIONS = listOf(
    "What can LibreDraw do?",
    "Inspect page",
    "Extract text",
    "Check AI models",
    "Search GitHub ONNX OCR"
)

/**
 * Conversational AI Document & Image Editor panel designed to sit inside LibreDraw's
 * StudioInspectorSheet (bottom sheet on phones, docked side panel on tablets) so the
 * document canvas remains visible and interactive during every conversation turn.
 */
@Composable
fun AiChatEditorPanel(
    messages: List<AiChatMessage>,
    isBusy: Boolean,
    progressText: String,
    contextSummaryLabel: String,
    activeSkillCount: Int,
    pendingConfirmation: PendingAgentConfirmation?,
    pendingPreviewTitle: String?,
    attachedImageUri: Uri?,
    canUndo: Boolean,
    canRedo: Boolean,
    onSendMessage: (String) -> Unit,
    onCancelOperation: () -> Unit,
    onClearConversation: () -> Unit,
    onConfirmPendingAction: () -> Unit,
    onDismissPendingAction: () -> Unit,
    onRetryLastMessage: () -> Unit,
    onAcceptPreview: () -> Unit,
    onRejectPreview: () -> Unit,
    onPickAttachment: () -> Unit,
    onClearAttachment: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenSkillsManager: () -> Unit,
    onClose: () -> Unit,
    quickSuggestions: List<String> = DEFAULT_CHAT_SUGGESTIONS,
    beforePreviewBitmap: Bitmap? = null,
    afterPreviewBitmap: Bitmap? = null,
    onCycleHeight: (() -> Unit)? = null,
    isScannedPage: Boolean = false,
    ocrInProgress: Boolean = false,
    lastExtractedOcrText: String? = null,
    onExtractTextInChat: (() -> Unit)? = null,
    onPickUniversalFile: (() -> Unit)? = null,
    onRegenerateLastMessage: (() -> Unit)? = null,
    onNewChat: (() -> Unit)? = null,
    onOpenHistory: (() -> Unit)? = null,
    activeMode: AiChatMode = AiChatMode.GENERAL_CHAT,
    onSelectMode: ((AiChatMode) -> Unit)? = null,
    activeProviderLabel: String = "Gemini",
    onOpenProvidersSettings: (() -> Unit)? = null,
    onExpandFullScreen: (() -> Unit)? = null,
    onOpenGeneratedFile: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(messages.size, pendingConfirmation?.id, isBusy) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun submitInput() {
        val trimmed = inputText.trim()
        if (trimmed.isNotEmpty() && !isBusy) {
            onSendMessage(trimmed)
            inputText = ""
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "LibreDraw AI",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = contextSummaryLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onNewChat != null) {
                IconButton(
                    onClick = onNewChat,
                    modifier = Modifier.testTag("btn_new_chat")
                ) {
                    Icon(
                        imageVector = Icons.Default.AddComment,
                        contentDescription = "New conversation",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            if (onOpenHistory != null) {
                IconButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.testTag("btn_chat_history")
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = "Conversations, memory & audit log",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onCycleHeight != null) {
                IconButton(
                    onClick = onCycleHeight,
                    modifier = Modifier.testTag("btn_toggle_chat_height")
                ) {
                    Icon(
                        imageVector = Icons.Default.Height,
                        contentDescription = "Resize chat panel",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onOpenProvidersSettings != null) {
                IconButton(
                    onClick = onOpenProvidersSettings,
                    modifier = Modifier.testTag("btn_open_providers_settings")
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "AI Agents & Providers ($activeProviderLabel)",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            if (onExpandFullScreen != null) {
                IconButton(
                    onClick = onExpandFullScreen,
                    modifier = Modifier.testTag("btn_expand_ai_chat")
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInFull,
                        contentDescription = "Expand chat full screen",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            IconButton(
                onClick = onOpenSkillsManager,
                modifier = Modifier.testTag("btn_open_skills_manager")
            ) {
                Icon(
                    imageVector = Icons.Default.Extension,
                    contentDescription = "Manage AI Skills ($activeSkillCount active)",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onClearConversation,
                enabled = messages.isNotEmpty() || isBusy,
                modifier = Modifier.testTag("btn_clear_ai_chat")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = "Clear conversation",
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("btn_close_ai_chat")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close AI Chat",
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Compact Mode Selector + Active Provider Pill (preserves history on mode switch)
        if (onSelectMode != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier
                        .clickable(enabled = onOpenProvidersSettings != null) { onOpenProvidersSettings?.invoke() }
                        .testTag("pill_active_provider")
                ) {
                    Text(
                        text = activeProviderLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
                AiChatMode.entries.forEach { mode ->
                    FilterChip(
                        selected = activeMode == mode,
                        onClick = { onSelectMode(mode) },
                        label = { Text(mode.shortLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        modifier = Modifier.testTag("chip_chat_mode_${mode.name.lowercase()}")
                    )
                }
            }
        }

        // Integrated Scanned Document OCR Extract Card (replaces standalone bottom banner)
        if ((isScannedPage || ocrInProgress || !lastExtractedOcrText.isNullOrBlank()) && onExtractTextInChat != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("card_chat_extract_banner")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.DocumentScanner,
                            contentDescription = "Scanned document OCR",
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    ocrInProgress -> "Extracting text with OCR…"
                                    isScannedPage -> "Scanned Document Page"
                                    else -> "Extracted Text Ready"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = if (isScannedPage) {
                                    "Extract editable text layers and add to chat context"
                                } else {
                                    lastExtractedOcrText?.take(90)?.replace('\n', ' ').orEmpty()
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (ocrInProgress) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        } else {
                            Button(
                                onClick = onExtractTextInChat,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                modifier = Modifier.testTag("btn_chat_extract_text")
                            ) {
                                Text(if (isScannedPage) "Extract Text" else "Re-extract")
                            }
                        }
                    }
                }
            }
        }

        // Before / After Preview Approval Bar
        if (pendingPreviewTitle != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().testTag("card_chat_preview_approval")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Preview: $pendingPreviewTitle",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRejectPreview,
                            modifier = Modifier.testTag("btn_chat_reject_preview")
                        ) {
                            Text("Reject")
                        }
                        Button(
                            onClick = onAcceptPreview,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("btn_chat_accept_preview")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Accept")
                        }
                    }
                    if (beforePreviewBitmap != null && afterPreviewBitmap != null &&
                        !beforePreviewBitmap.isRecycled && !afterPreviewBitmap.isRecycled
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Before", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Image(
                                    bitmap = beforePreviewBitmap.asImageBitmap(),
                                    contentDescription = "Before preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(64.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("After", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Image(
                                    bitmap = afterPreviewBitmap.asImageBitmap(),
                                    contentDescription = "After preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(64.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Conversation message list
        if (messages.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Ask anything (general Q&A, coding, Kiswahili/English, design, GitHub research) or control LibreDraw.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$activeSkillCount AI skills active • non-destructive editing • memory & audit saved locally.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 80.dp, max = 230.dp)
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(
                    items = messages,
                    key = { _, msg -> msg.id }
                ) { idx, message ->
                    val isLastAssistant = message.role == ChatRole.ASSISTANT && idx == messages.lastIndex
                    val isLastAssistantError = message.isError && isLastAssistant
                    ChatMessageBubble(
                        message = message,
                        showRetry = isLastAssistantError && !isBusy,
                        showRegenerate = isLastAssistant && !message.isError && !isBusy && onRegenerateLastMessage != null,
                        onCopy = { clipboard.setText(AnnotatedString(message.text)) },
                        onRetry = onRetryLastMessage,
                        onRegenerate = { onRegenerateLastMessage?.invoke() },
                        onOpenGeneratedFile = onOpenGeneratedFile
                    )
                }
            }
        }

        // Destructive Confirmation Gate Card
        if (pendingConfirmation != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth().testTag("card_pending_agent_confirmation")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Confirm Action",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Text(
                        text = pendingConfirmation.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onDismissPendingAction,
                            modifier = Modifier.testTag("btn_dismiss_agent_action")
                        ) {
                            Text("Skip")
                        }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = onConfirmPendingAction,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("btn_confirm_agent_action")
                        ) {
                            Text("Approve")
                        }
                    }
                }
            }
        }

        // Quick suggestions row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            quickSuggestions.forEach { suggestion ->
                AssistChip(
                    onClick = { if (!isBusy) onSendMessage(suggestion) },
                    enabled = !isBusy,
                    label = {
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.testTag(
                        "chip_chat_suggestion_${suggestion.lowercase().replace(' ', '_')}"
                    )
                )
            }
        }

        // Busy indicator & Cancel button
        if (isBusy) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = progressText.ifBlank { "Working…" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onCancelOperation,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("btn_cancel_ai_chat")
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Attached image pill
        if (attachedImageUri != null) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = attachedImageUri.lastPathSegment ?: "Attached image",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onClearAttachment,
                        modifier = Modifier.testTag("btn_clear_chat_attachment")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove attached image",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Composer row with Undo / Redo / Attach / Input / Send
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onUndo,
                enabled = canUndo && !isBusy,
                modifier = Modifier.testTag("btn_chat_undo")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "Undo last change",
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onRedo,
                enabled = canRedo && !isBusy,
                modifier = Modifier.testTag("btn_chat_redo")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Redo,
                    contentDescription = "Redo change",
                    modifier = Modifier.size(18.dp)
                )
            }
            if (onPickUniversalFile != null) {
                IconButton(
                    onClick = onPickUniversalFile,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("btn_open_chat_file")
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = "Open PDF or image file",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            IconButton(
                onClick = onPickAttachment,
                enabled = !isBusy,
                modifier = Modifier.testTag("btn_attach_chat_image")
            ) {
                Icon(
                    imageVector = Icons.Default.AttachFile,
                    contentDescription = "Attach image for vision analysis",
                    modifier = Modifier.size(18.dp)
                )
            }
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(
                        text = "Ask anything or command LibreDraw…",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                },
                textStyle = MaterialTheme.typography.bodySmall,
                singleLine = false,
                maxLines = 3,
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitInput() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_ai_chat_message")
            )
            IconButton(
                onClick = { submitInput() },
                enabled = inputText.trim().isNotEmpty() && !isBusy,
                modifier = Modifier.testTag("btn_send_ai_chat")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send message",
                    tint = if (inputText.trim().isNotEmpty() && !isBusy) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun ChatMessageBubble(
    message: AiChatMessage,
    showRetry: Boolean,
    showRegenerate: Boolean,
    onCopy: () -> Unit,
    onRetry: () -> Unit,
    onRegenerate: () -> Unit,
    onOpenGeneratedFile: ((String) -> Unit)? = null
) {
    val isUser = message.role == ChatRole.USER
    val isSystem = message.role == ChatRole.SYSTEM
    val containerColor = when {
        message.isError -> MaterialTheme.colorScheme.errorContainer
        isUser -> MaterialTheme.colorScheme.primaryContainer
        isSystem -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        message.isError -> MaterialTheme.colorScheme.onErrorContainer
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        isSystem -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 12.dp,
                topEnd = 12.dp,
                bottomStart = if (isUser) 12.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 12.dp
            ),
            color = containerColor,
            modifier = Modifier
                .fillMaxWidth(if (isSystem) 1f else 0.9f)
                .testTag("chat_bubble_${message.role.name.lowercase()}")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (message.hasAttachment) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = "Image attached",
                            tint = contentColor.copy(alpha = 0.8f),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = message.attachmentLabel ?: "Image attached",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.8f)
                        )
                    }
                }

                if (isUser) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor
                    )
                } else {
                    ChatMarkdownText(
                        text = message.text,
                        contentColor = contentColor
                    )
                }

                if (message.loadedSkillIds.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        message.loadedSkillIds.forEach { skillId ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = skillId,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                if (!message.providerUsed.isNullOrBlank() && !isUser) {
                    Text(
                        text = buildString {
                            append(message.providerUsed)
                            if (message.usedFallback) append(" (fallback)")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.7f)
                    )
                }

                if (message.generatedFiles.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        message.generatedFiles.forEach { filePath ->
                            val label = filePath.substringAfterLast('/')
                            AssistChip(
                                onClick = { onOpenGeneratedFile?.invoke(filePath) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.testTag("chip_generated_file_$label")
                            )
                        }
                    }
                }

                if (message.executedSteps.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        message.executedSteps.forEach { step ->
                            ToolExecutionStepRow(step)
                        }
                    }
                }

                if (!isUser || showRetry) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isUser) {
                            TextButton(
                                onClick = onCopy,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("btn_copy_ai_response")
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy response", modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Copy", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (showRegenerate) {
                            TextButton(
                                onClick = onRegenerate,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("btn_regenerate_ai_chat")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Regenerate response", modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Regenerate", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (showRetry) {
                            TextButton(
                                onClick = onRetry,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("btn_retry_ai_chat")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retry", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolExecutionStepRow(step: ToolExecutionResult) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = if (step.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = if (step.success) "Succeeded" else "Failed",
            tint = if (step.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = buildString {
                append(step.toolId)
                if (!step.backendUsed.isNullOrBlank()) {
                    append(" • ")
                    append(step.backendUsed)
                }
                if (step.summary.isNotBlank()) {
                    append(": ")
                    append(step.summary)
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
