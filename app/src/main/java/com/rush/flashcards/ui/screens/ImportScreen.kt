package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.backup.ApkjInspectResult
import com.rush.flashcards.data.backup.ApkjPayload

@Composable
fun ImportScreen(
    isImporting: Boolean,
    inspectedBackup: ApkjInspectResult?,
    onImportQuizletUrl: (String, String?) -> Unit,
    onImportManualText: (String, String) -> Unit,
    onPickApkjFile: () -> Unit,
    onConfirmRestore: (ApkjPayload, Set<String>?) -> Unit,
    onCancelRestore: () -> Unit
) {
    var quizletUrl by remember { mutableStateOf("") }
    var customDeckTitle by remember { mutableStateOf("") }
    var manualTitle by remember { mutableStateOf("") }
    var manualText by remember { mutableStateOf("") }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Import Quizlet Study Set", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Each Quizlet link creates a separate, independent deck.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = quizletUrl,
                    onValueChange = { quizletUrl = it },
                    label = { Text("Quizlet Set URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customDeckTitle,
                    onValueChange = { customDeckTitle = it },
                    label = { Text("Custom Deck Title (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onImportQuizletUrl(quizletUrl, customDeckTitle.ifBlank { null }) },
                    enabled = !isImporting && quizletUrl.isNotBlank()
                ) {
                    Text(if (isImporting) "Importing..." else "Import from Quizlet")
                }
            }
        }

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Restore .apkj Backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Restore all decks or pick individual decks while preserving learning history and favorites.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = onPickApkjFile) {
                    Text("Select .apkj Backup File")
                }
            }
        }

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Manual Text / Quizlet Copy-Paste Fallback", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("One card per line (separate front & back with Tab, comma, ' - ', or ' :: ').", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = manualTitle,
                    onValueChange = { manualTitle = it },
                    label = { Text("Deck Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = manualText,
                    onValueChange = { manualText = it },
                    label = { Text("Paste Terms & Definitions") },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { onImportManualText(manualTitle, manualText) },
                    enabled = manualText.isNotBlank()
                ) {
                    Text("Create Deck from Text")
                }
            }
        }
    }

    inspectedBackup?.let { inspected ->
        var selectedIds by remember(inspected) {
            mutableStateOf(inspected.payload.decks.map { it.id }.toSet())
        }
        AlertDialog(
            onDismissRequest = onCancelRestore,
            title = { Text("Restore .apkj Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Found ${inspected.payload.decks.size} deck(s), ${inspected.payload.cards.size} card(s), ${inspected.payload.reviewHistory.size} history records.")
                    inspected.payload.decks.forEach { deck ->
                        Row {
                            Checkbox(
                                checked = deck.id in selectedIds,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selectedIds + deck.id else selectedIds - deck.id
                                }
                            )
                            Text(deck.title, modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onConfirmRestore(inspected.payload, selectedIds) },
                    enabled = selectedIds.isNotEmpty()
                ) { Text("Restore Selected") }
            },
            dismissButton = {
                TextButton(onClick = onCancelRestore) { Text("Cancel") }
            }
        )
    }
}
