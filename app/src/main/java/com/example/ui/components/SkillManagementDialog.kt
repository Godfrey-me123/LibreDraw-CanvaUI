package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.ai.skills.RegisteredSkill
import com.example.ai.skills.SkillDependencyReport
import com.example.ai.skills.SkillReadinessState
import com.example.ai.skills.SkillSource
import com.example.ai.skills.SkillValidationStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dialog for browsing, searching, importing (.zip), removing local skills, enabling/disabling,
 * and inspecting live tool dependencies & diagnostics for all registered LibreDraw AI skills.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillManagementDialog(
    skills: List<RegisteredSkill>,
    dependencyReports: Map<String, SkillDependencyReport>,
    onToggleSkillEnabled: (String, Boolean) -> Unit,
    onRefreshSkills: () -> Unit,
    onDismiss: () -> Unit,
    rejectedReports: List<String> = emptyList(),
    operationMessage: String? = null,
    onImportSkillZip: (() -> Unit)? = null,
    onDeleteLocalSkill: ((String) -> Unit)? = null,
    onClearRejectedReports: (() -> Unit)? = null
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var expandedSkillIds by remember { mutableStateOf(emptySet<String>()) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var pendingDeleteSkill by remember { mutableStateOf<RegisteredSkill?>(null) }

    val categories = remember(skills) {
        listOf("All") + skills.map { it.manifest.category }.distinct().sorted()
    }

    val filteredSkills = remember(skills, searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        skills.filter { skill ->
            val matchesCategory = selectedCategory == "All" ||
                skill.manifest.category.equals(selectedCategory, ignoreCase = true)
            val matchesQuery = q.isEmpty() ||
                skill.manifest.name.lowercase().contains(q) ||
                skill.manifest.id.lowercase().contains(q) ||
                skill.manifest.description.lowercase().contains(q) ||
                skill.manifest.category.lowercase().contains(q) ||
                skill.manifest.activationKeywords.any { it.lowercase().contains(q) }
            matchesCategory && matchesQuery
        }.sortedBy { it.manifest.name }
    }

    val enabledCount = remember(skills) {
        skills.count { it.manifest.enabled && it.validationStatus == SkillValidationStatus.VALID }
    }
    val readyCount = remember(skills, dependencyReports) {
        skills.count {
            val r = dependencyReports[it.manifest.id]?.readiness
            r == SkillReadinessState.READY || r == SkillReadinessState.READY_WITH_FALLBACK || r == SkillReadinessState.DEGRADED
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .widthIn(max = 520.dp)
            .testTag("dialog_skill_management"),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Extension,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("AI Skills Registry", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "$enabledCount/${skills.size} enabled • $readyCount operational",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefreshSkills,
                    modifier = Modifier.testTag("btn_refresh_skills")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh skill status")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search skills or capabilities…", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.testTag("btn_clear_skill_search")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                            }
                        }
                    } else null,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_search_skills")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text(category, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                            modifier = Modifier.testTag(
                                "chip_skill_cat_${category.lowercase().replace(' ', '_')}"
                            )
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onImportSkillZip != null) {
                        item(key = "header_import_zip") {
                            OutlinedButton(
                                onClick = onImportSkillZip,
                                modifier = Modifier.fillMaxWidth().testTag("btn_import_skill_zip")
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import Skill Package (.ZIP)")
                            }
                        }
                    }

                    if (!operationMessage.isNullOrBlank()) {
                        item(key = "header_op_message") {
                            val isErr = operationMessage.contains("fail", ignoreCase = true) ||
                                operationMessage.contains("blocked", ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isErr) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth().testTag("card_skill_op_message")
                            ) {
                                Text(
                                    text = operationMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isErr) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    }

                    if (rejectedReports.isNotEmpty()) {
                        item(key = "header_rejected_reports") {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth().testTag("card_skill_rejected_reports")
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${rejectedReports.size} skill loading issue(s)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.clickable { showDiagnostics = !showDiagnostics }.padding(vertical = 4.dp)
                                        )
                                        if (onClearRejectedReports != null) {
                                            TextButton(onClick = onClearRejectedReports) {
                                                Text("Clear", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                    if (showDiagnostics) {
                                        rejectedReports.forEach { msg ->
                                            Text(
                                                text = "• $msg",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (filteredSkills.isEmpty()) {
                        item(key = "empty_skills") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (skills.isEmpty()) "No skills registered." else "No skills match your search.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(
                            items = filteredSkills,
                            key = { it.manifest.id }
                        ) { skill ->
                            val report = dependencyReports[skill.manifest.id]
                            val isExpanded = skill.manifest.id in expandedSkillIds
                            SkillCard(
                                skill = skill,
                                report = report,
                                isExpanded = isExpanded,
                                onToggleExpanded = {
                                    expandedSkillIds = if (isExpanded) {
                                        expandedSkillIds - skill.manifest.id
                                    } else {
                                        expandedSkillIds + skill.manifest.id
                                    }
                                },
                                onToggleEnabled = { enabled ->
                                    onToggleSkillEnabled(skill.manifest.id, enabled)
                                },
                                onRequestDelete = if (skill.manifest.source == SkillSource.LOCAL_INSTALLED && onDeleteLocalSkill != null) {
                                    { pendingDeleteSkill = skill }
                                } else null
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("btn_close_skills_dialog")
            ) {
                Text("Close")
            }
        }
    )

    val toDelete = pendingDeleteSkill
    if (toDelete != null && onDeleteLocalSkill != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteSkill = null },
            title = { Text("Remove Local Skill?") },
            text = { Text("Delete '${toDelete.manifest.name}' (${toDelete.manifest.id}) from device storage?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteLocalSkill(toDelete.manifest.id)
                        pendingDeleteSkill = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("btn_confirm_delete_skill")
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSkill = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkillCard(
    skill: RegisteredSkill,
    report: SkillDependencyReport?,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRequestDelete: (() -> Unit)? = null
) {
    val readiness = report?.readiness ?: if (!skill.manifest.enabled) {
        SkillReadinessState.DISABLED
    } else if (skill.validationStatus != SkillValidationStatus.VALID) {
        SkillReadinessState.INVALID
    } else {
        SkillReadinessState.READY
    }

    val badgeColor = when (readiness) {
        SkillReadinessState.READY -> MaterialTheme.colorScheme.primaryContainer
        SkillReadinessState.READY_WITH_FALLBACK -> MaterialTheme.colorScheme.secondaryContainer
        SkillReadinessState.DEGRADED -> MaterialTheme.colorScheme.tertiaryContainer
        SkillReadinessState.BLOCKED, SkillReadinessState.INVALID -> MaterialTheme.colorScheme.errorContainer
        SkillReadinessState.DISABLED -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeTextColor = when (readiness) {
        SkillReadinessState.READY -> MaterialTheme.colorScheme.onPrimaryContainer
        SkillReadinessState.READY_WITH_FALLBACK -> MaterialTheme.colorScheme.onSecondaryContainer
        SkillReadinessState.DEGRADED -> MaterialTheme.colorScheme.onTertiaryContainer
        SkillReadinessState.BLOCKED, SkillReadinessState.INVALID -> MaterialTheme.colorScheme.onErrorContainer
        SkillReadinessState.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card_skill_${skill.manifest.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = skill.manifest.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "${skill.manifest.category} • v${skill.manifest.version} • ${skill.manifest.source.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (onRequestDelete != null) {
                    IconButton(
                        onClick = onRequestDelete,
                        modifier = Modifier.testTag("btn_remove_skill_${skill.manifest.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove local skill ${skill.manifest.name}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Switch(
                    checked = skill.manifest.enabled,
                    enabled = skill.validationStatus == SkillValidationStatus.VALID,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("switch_skill_${skill.manifest.id}")
                )
            }

            Text(
                text = skill.manifest.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (skill.lastLoadedAtMs != null) {
                val formatted = remember(skill.lastLoadedAtMs) {
                    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(skill.lastLoadedAtMs))
                }
                Text(
                    text = "Last loaded: $formatted",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeColor)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = readiness.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = badgeTextColor
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleExpanded)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("btn_toggle_skill_deps_${skill.manifest.id}")
                ) {
                    Text(
                        text = if (isExpanded) "Hide tools" else "Tools (${report?.toolStatuses?.size ?: 0})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (isExpanded) "Hide tool dependencies" else "Show tool dependencies",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (skill.validationError != null) {
                Text(
                    text = "Validation error: ${skill.validationError}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (report != null && report.missingSkillDependencies.isNotEmpty()) {
                Text(
                    text = "Missing skill dependencies: ${report.missingSkillDependencies.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isExpanded && report != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    report.toolStatuses.forEach { dep ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val icon = when {
                                dep.available && dep.statusLabel.contains("fallback", ignoreCase = true) -> Icons.Default.Warning
                                dep.available -> Icons.Default.CheckCircle
                                else -> Icons.Default.ErrorOutline
                            }
                            val tint = when {
                                dep.available && dep.statusLabel.contains("fallback", ignoreCase = true) -> MaterialTheme.colorScheme.tertiary
                                dep.available -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.error
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = dep.statusLabel,
                                tint = tint,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${dep.toolId} (${if (dep.required) "req" else "opt"}) — ${dep.statusLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (report.summary.isNotBlank()) {
                        Text(
                            text = report.summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
