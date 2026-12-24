package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.agent.AiChatMessage
import com.example.ai.agent.AiChatMode
import com.example.ai.agent.ChatRole
import com.example.ai.agent.PendingAgentConfirmation

/**
 * Full-screen expanded LibreDraw AI workspace preserving the exact same conversation history,
 * memory, provider router, tool registry, and active mode as the compact side/bottom panel.
 */
@Composable
fun FullScreenAiChatDialog(
    messages: List<AiChatMessage>,
    activeMode: AiChatMode,
    activeProviderLabel: String,
    contextSummaryLabel: String,
    isBusy: Boolean,
    progressText: String,
    pendingConfirmation: PendingAgentConfirmation?,
    attachedImageUri: Uri?,
    activeWorkspaceLabel: String?,
    onSelectMode: (AiChatMode) -> Unit,
    onSendMessage: (String) -> Unit,
    onCancelOperation: () -> Unit,
    onConfirmPendingAction: () -> Unit,
    onDismissPendingAction: () -> Unit,
    onRetryLastMessage: () -> Unit,
    onRegenerateLastMessage: () -> Unit,
    onPickImageAttachment: () -> Unit,
    onPickUniversalFile: () -> Unit,
    onClearAttachment: () -> Unit,
    onOpenGeneratedFile: (String) -> Unit,
    onNewChat: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenProvidersSettings: () -> Unit,
    onCollapse: () -> Unit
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

    Dialog(
        onDismissRequest = onCollapse,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .testTag("dialog_fullscreen_ai_chat")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp).size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "LibreDraw AI — ${activeMode.displayName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = contextSummaryLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier
                                        .clickable(onClick = onOpenProvidersSettings)
                                        .testTag("fullscreen_pill_provider")
                                ) {
                                    Text(
                                        text = activeProviderLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onNewChat, modifier = Modifier.testTag("fullscreen_btn_new_chat")) {
                            Icon(Icons.Default.AddComment, contentDescription = "New Chat")
                        }
                        IconButton(onClick = onOpenHistory, modifier = Modifier.testTag("fullscreen_btn_history")) {
                            Icon(Icons.Default.History, contentDescription = "Conversation History")
                        }
                        IconButton(onClick = onOpenProvidersSettings, modifier = Modifier.testTag("fullscreen_btn_settings")) {
                            Icon(Icons.Default.Settings, contentDescription = "AI Agents & Providers")
                        }
                        IconButton(onClick = onCollapse, modifier = Modifier.testTag("fullscreen_btn_collapse")) {
                            Icon(Icons.Default.CloseFullscreen, contentDescription = "Collapse full-screen chat")
                        }
                    }
                }

                if (!activeWorkspaceLabel.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Workspace: $activeWorkspaceLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                        )
                    }
                }

                // Scrollable messages area
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.background),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (messages.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = activeMode.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = activeMode.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Switch modes anytime without losing this conversation history.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(messages, key = { _, msg -> msg.id }) { idx, msg ->
                        val isLastAssistant = msg.role == ChatRole.ASSISTANT && idx == messages.lastIndex
                        ChatMessageBubble(
                            message = msg,
                            showRetry = msg.isError && isLastAssistant && !isBusy,
                            showRegenerate = isLastAssistant && !msg.isError && !isBusy,
                            onCopy = { clipboard.setText(AnnotatedString(msg.text)) },
                            onRetry = onRetryLastMessage,
                            onRegenerate = onRegenerateLastMessage,
                            onOpenGeneratedFile = onOpenGeneratedFile
                        )
                    }
                }

                // Confirmation gate
                if (pendingConfirmation != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .testTag("fullscreen_card_confirmation"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Text("Confirm Action", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            }
                            Text(pendingConfirmation.summary, style = MaterialTheme.typography.bodySmall)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = onDismissPendingAction) { Text("Skip") }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = onConfirmPendingAction,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                ) { Text("Approve") }
                            }
                        }
                    }
                }

                // Mode selector + quick suggestions directly above composer
                Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AiChatMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = activeMode == mode,
                                    onClick = { onSelectMode(mode) },
                                    label = { Text(mode.shortLabel, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("fullscreen_mode_${mode.name.lowercase()}")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            activeMode.quickSuggestions.forEach { suggestion ->
                                AssistChip(
                                    onClick = { if (!isBusy) onSendMessage(suggestion) },
                                    enabled = !isBusy,
                                    label = { Text(suggestion, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                                )
                            }
                        }

                        if (isBusy) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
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
                                    modifier = Modifier.testTag("fullscreen_btn_stop")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop")
                                }
                            }
                        }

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
                                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = attachedImageUri.lastPathSegment ?: "Attached image",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = onClearAttachment) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove attachment", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = onPickUniversalFile,
                                enabled = !isBusy,
                                modifier = Modifier.testTag("fullscreen_btn_pick_file")
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = "Attach file, code, or ZIP archive")
                            }
                            IconButton(
                                onClick = onPickImageAttachment,
                                enabled = !isBusy,
                                modifier = Modifier.testTag("fullscreen_btn_pick_image")
                            ) {
                                Icon(Icons.Default.AttachFile, contentDescription = "Attach image for vision analysis")
                            }
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                placeholder = {
                                    Text("Ask in ${activeMode.shortLabel} mode…", style = MaterialTheme.typography.bodySmall)
                                },
                                textStyle = MaterialTheme.typography.bodyMedium,
                                maxLines = 4,
                                enabled = !isBusy,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submitInput() }),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("fullscreen_input_message")
                            )
                            IconButton(
                                onClick = { submitInput() },
                                enabled = inputText.trim().isNotEmpty() && !isBusy,
                                modifier = Modifier.testTag("fullscreen_btn_send")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send message",
                                    tint = if (inputText.trim().isNotEmpty() && !isBusy) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
