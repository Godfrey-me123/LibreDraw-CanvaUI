package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
fun InlineTextEditor(
    textValue: String,
    showOverflowWarning: Boolean,
    onTextChanged: (String) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onFitTextToBox: () -> Unit,
    onExpandBoxToText: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag("inline_text_editor"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Edit PDF Text Object",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("btn_cancel_text_edit")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel Editing")
                    }
                    Button(
                        onClick = onDone,
                        modifier = Modifier.testTag("btn_done_text_edit")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Done", modifier = Modifier.padding(end = 4.dp))
                        Text("Done")
                    }
                }
            }

            OutlinedTextField(
                value = textValue,
                onValueChange = onTextChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_edit_text"),
                placeholder = { Text("Enter text...") },
                minLines = 2,
                maxLines = 6
            )

            if (showOverflowWarning) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = "Warning",
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Text exceeds original box dimensions",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onFitTextToBox,
                                modifier = Modifier.testTag("btn_auto_shrink")
                            ) {
                                Icon(Icons.Default.FitScreen, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                                Text("Auto-Shrink Font")
                            }

                            Button(
                                onClick = onExpandBoxToText,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.testTag("btn_expand_box")
                            ) {
                                Icon(Icons.Default.OpenInFull, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                                Text("Expand Box")
                            }
                        }
                    }
                }
            }
        }
    }
}
