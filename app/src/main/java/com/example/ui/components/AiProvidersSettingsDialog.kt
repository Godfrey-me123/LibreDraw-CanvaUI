package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.providers.AiProviderConfig
import com.example.ai.providers.AiProviderHealth
import com.example.ai.providers.AiProviderId
import com.example.ai.providers.AiProviderSupportTier
import com.example.ai.providers.BgNinjaBackgroundRemovalService
import com.example.ai.providers.ProviderConnectionState

/**
 * Dedicated Settings → AI Agents & Providers screen.
 * - Keeps Gemini (existing Firebase AI Logic) as primary.
 * - Enables Groq as active secondary provider with Android Keystore-backed encrypted key storage.
 * - Configures BGNinja (no API key, explicit consent toggle, visible attribution link).
 * - Separates xAI Grok clearly from Groq and marks unimplemented providers "Config Only — Not Active".
 */
@Composable
fun AiProvidersSettingsDialog(
    configs: List<AiProviderConfig>,
    healths: List<AiProviderHealth>,
    preferredProvider: AiProviderId?,
    maskedKeys: Map<AiProviderId, String?>,
    statusMessage: String?,
    isBusy: Boolean,
    onSetPreferredProvider: (AiProviderId?) -> Unit,
    onToggleEnabled: (AiProviderId, Boolean) -> Unit,
    onSaveApiKey: (AiProviderId, String) -> Unit,
    onRemoveApiKey: (AiProviderId) -> Unit,
    onSelectModel: (AiProviderId, String) -> Unit,
    onRefreshModels: (AiProviderId) -> Unit,
    onTestProvider: (AiProviderId) -> Unit,
    onResetCooldown: (AiProviderId) -> Unit,
    onSetBgNinjaConsent: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val healthMap = remember(healths) { healths.associateBy { it.id } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 760.dp)
                .testTag("dialog_ai_providers_settings")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Cloud,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AI Agents & Providers",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Primary Gemini • Groq fallback • BGNinja background removal",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("btn_close_providers_settings")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close AI Agents & Providers")
                    }
                }

                // Security note
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "API keys are encrypted with Android Keystore and never logged or written in plain text. Replace any key that was previously shared.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                // Active chat routing override
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Active Chat Routing",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = preferredProvider == null,
                            onClick = { onSetPreferredProvider(null) },
                            label = { Text("Auto (Gemini → Groq)") },
                            modifier = Modifier.testTag("chip_route_auto")
                        )
                        FilterChip(
                            selected = preferredProvider == AiProviderId.GEMINI,
                            onClick = { onSetPreferredProvider(AiProviderId.GEMINI) },
                            label = { Text("Gemini Only First") },
                            modifier = Modifier.testTag("chip_route_gemini")
                        )
                        FilterChip(
                            selected = preferredProvider == AiProviderId.GROQ,
                            onClick = { onSetPreferredProvider(AiProviderId.GROQ) },
                            label = { Text("Prefer Groq") },
                            modifier = Modifier.testTag("chip_route_groq")
                        )
                    }
                }

                if (!statusMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_provider_status_message")
                    ) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .testTag("list_ai_providers"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(configs, key = { it.id.name }) { cfg ->
                        ProviderConfigCard(
                            config = cfg,
                            health = healthMap[cfg.id],
                            maskedKey = maskedKeys[cfg.id],
                            isBusy = isBusy,
                            onToggleEnabled = { onToggleEnabled(cfg.id, it) },
                            onSaveApiKey = { onSaveApiKey(cfg.id, it) },
                            onRemoveApiKey = { onRemoveApiKey(cfg.id) },
                            onSelectModel = { onSelectModel(cfg.id, it) },
                            onRefreshModels = { onRefreshModels(cfg.id) },
                            onTestProvider = { onTestProvider(cfg.id) },
                            onResetCooldown = { onResetCooldown(cfg.id) },
                            onSetBgNinjaConsent = onSetBgNinjaConsent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderConfigCard(
    config: AiProviderConfig,
    health: AiProviderHealth?,
    maskedKey: String?,
    isBusy: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onRemoveApiKey: () -> Unit,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onTestProvider: () -> Unit,
    onResetCooldown: () -> Unit,
    onSetBgNinjaConsent: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val id = config.id
    var keyDraft by remember(id) { mutableStateOf("") }
    var showKey by remember(id) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card_provider_${id.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = id.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = when (id.supportTier) {
                                AiProviderSupportTier.ACTIVE_PRIMARY -> MaterialTheme.colorScheme.primaryContainer
                                AiProviderSupportTier.ACTIVE_SECONDARY -> MaterialTheme.colorScheme.secondaryContainer
                                AiProviderSupportTier.ACTIVE_BG_REMOVAL -> MaterialTheme.colorScheme.tertiaryContainer
                                AiProviderSupportTier.CONFIG_ONLY -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            }
                        ) {
                            Text(
                                text = id.supportTier.badge,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = id.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Endpoint: ${config.endpointUrl}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (id != AiProviderId.BGNINJA) {
                    Switch(
                        checked = config.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.testTag("switch_provider_${id.name.lowercase()}")
                    )
                }
            }

            // Live health status row
            if (health != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (health.state == ProviderConnectionState.READY) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.ErrorOutline
                        },
                        contentDescription = health.state.label,
                        tint = when (health.state) {
                            ProviderConnectionState.READY -> MaterialTheme.colorScheme.primary
                            ProviderConnectionState.DEGRADED_COOLDOWN, ProviderConnectionState.ERROR -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = buildString {
                            append("Status: ${health.state.label}")
                            if (!health.rateLimitStatus.isNullOrBlank()) append(" • ${health.rateLimitStatus}")
                            if (!health.lastErrorMessage.isNullOrBlank()) append(" — ${health.lastErrorMessage}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (health.state == ProviderConnectionState.DEGRADED_COOLDOWN) {
                        TextButton(
                            onClick = onResetCooldown,
                            modifier = Modifier.testTag("btn_reset_cooldown_${id.name.lowercase()}")
                        ) {
                            Text("Retry Now")
                        }
                    }
                }
            }

            // BGNinja specific consent & attribution section
            if (id == AiProviderId.BGNINJA) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow external upload consent",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "No API key required. Images are only uploaded when you approve.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.userConsentGranted,
                        onCheckedChange = onSetBgNinjaConsent,
                        modifier = Modifier.testTag("switch_bgninja_consent")
                    )
                }
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BgNinjaBackgroundRemovalService.ATTRIBUTION_URL)))
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("btn_bgninja_attribution_link")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${BgNinjaBackgroundRemovalService.ATTRIBUTION_TEXT} (bgninja.com)")
                }
            }

            // API key management (for Groq and config-only key-based providers)
            if (id.requiresApiKey) {
                if (!maskedKey.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Stored key: $maskedKey",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRemoveApiKey,
                            modifier = Modifier.testTag("btn_remove_key_${id.name.lowercase()}")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Remove")
                        }
                    }
                }
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    label = { Text(if (maskedKey == null) "Enter ${id.displayName} API key" else "Replace API key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showKey = !showKey },
                            modifier = Modifier.testTag("btn_toggle_key_vis_${id.name.lowercase()}")
                        ) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKey) "Hide API key" else "Show API key"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_key_${id.name.lowercase()}")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (keyDraft.isNotBlank()) {
                                onSaveApiKey(keyDraft.trim())
                                keyDraft = ""
                            }
                        },
                        enabled = keyDraft.isNotBlank() && !isBusy,
                        modifier = Modifier.testTag("btn_save_key_${id.name.lowercase()}")
                    ) {
                        Text("Save Key")
                    }
                    OutlinedButton(
                        onClick = onTestProvider,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("btn_test_provider_${id.name.lowercase()}")
                    ) {
                        Text("Test")
                    }
                    OutlinedButton(
                        onClick = onRefreshModels,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("btn_refresh_models_${id.name.lowercase()}")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Models")
                    }
                }
            } else if (id == AiProviderId.GEMINI) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onTestProvider,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("btn_test_provider_gemini")
                    ) {
                        Text("Test Gemini")
                    }
                }
            }

            // Available models chips
            if (config.availableModels.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Model: ${config.selectedModel.ifBlank { "Auto" }}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        config.availableModels.take(8).forEach { model ->
                            FilterChip(
                                selected = config.selectedModel == model,
                                onClick = { onSelectModel(model) },
                                label = { Text(model, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("chip_model_${id.name.lowercase()}_${model.take(12)}")
                            )
                        }
                    }
                }
            }
        }
    }
}
