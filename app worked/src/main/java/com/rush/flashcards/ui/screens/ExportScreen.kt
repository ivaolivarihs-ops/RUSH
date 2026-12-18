package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.ui.components.RushApkgIconBadge
import com.rush.flashcards.ui.components.RushModernCard

@Composable
fun ExportScreen(
    allDecks: List<DeckWithStats>,
    onTriggerExport: (format: ExportFormat, deckIds: Set<String>?, suggestedFileName: String, includeProgress: Boolean) -> Unit
) {
    var selectedFormat by remember { mutableStateOf(ExportFormat.CSV) }
    var exportAll by remember { mutableStateOf(true) }
    var selectedDeckIds by remember(allDecks) { mutableStateOf(allDecks.map { it.deck.id }.toSet()) }
    var pendingApkgExport by remember { mutableStateOf<Pair<Set<String>?, String>?>(null) }

    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        labelColor = MaterialTheme.colorScheme.onSurface
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        RushModernCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Format",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    ExportFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { selectedFormat = fmt },
                            leadingIcon = if (fmt == ExportFormat.APKG) {
                                { RushApkgIconBadge(size = 18.dp) }
                            } else null,
                            label = { Text(fmt.label) },
                            colors = chipColors
                        )
                    }
                }
                if (selectedFormat == ExportFormat.APKG) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RushApkgIconBadge(size = 32.dp)
                        Text(
                            "Anki package (.apkg) with decks, media, cloze cards, RUSH categories, deck notes, and optional progress.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        when (selectedFormat) {
                            ExportFormat.CSV -> "Comma-separated values for spreadsheets and flashcard apps."
                            ExportFormat.TSV -> "Tab-separated values for text import."
                            ExportFormat.TXT -> "Plain text (Front [Tab] Back)."
                            ExportFormat.JSON -> "Structured JSON card export."
                            ExportFormat.APKG -> ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        RushModernCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Scope",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = exportAll,
                        onClick = { exportAll = true },
                        label = { Text("All (${allDecks.size})") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = !exportAll,
                        onClick = { exportAll = false },
                        label = { Text("Select Decks") },
                        colors = chipColors
                    )
                }

                if (!exportAll) {
                    HorizontalDivider()
                    if (allDecks.isEmpty()) {
                        Text(
                            "No decks available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        allDecks.forEach { item ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = item.deck.id in selectedDeckIds,
                                    onCheckedChange = { checked ->
                                        selectedDeckIds = if (checked) {
                                            selectedDeckIds + item.deck.id
                                        } else {
                                            selectedDeckIds - item.deck.id
                                        }
                                    }
                                )
                                Text(
                                    "${item.deck.title} (${item.totalCards})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        val scopeIds = if (exportAll) null else selectedDeckIds
                        val baseName = if (exportAll) {
                            "rush-collection"
                        } else {
                            val first = allDecks.firstOrNull { it.deck.id in selectedDeckIds }?.deck?.title ?: "rush-decks"
                            first.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        }
                        val fileName = if (selectedFormat == ExportFormat.APKG) {
                            GoogleDriveBackupCoordinator.buildStandardBackupFilename(System.currentTimeMillis())
                        } else {
                            "$baseName.${selectedFormat.extension}"
                        }
                        if (selectedFormat == ExportFormat.APKG) {
                            pendingApkgExport = scopeIds to fileName
                        } else {
                            onTriggerExport(selectedFormat, scopeIds, fileName, true)
                        }
                    },
                    enabled = allDecks.isNotEmpty() && (exportAll || selectedDeckIds.isNotEmpty()),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                ) {
                    Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Export ${selectedFormat.label}")
                }
            }
        }
    }

    pendingApkgExport?.let { (scopeIds, fileName) ->
        var includeProgress by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { pendingApkgExport = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RushApkgIconBadge(size = 32.dp)
                    Text("APKG Export Options")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { includeProgress = true }
                    ) {
                        RadioButton(selected = includeProgress, onClick = { includeProgress = true })
                        Column {
                            Text("Export with Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Includes review history, intervals, due dates, learning progress, media, and cloze cards.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { includeProgress = false }
                    ) {
                        RadioButton(selected = !includeProgress, onClick = { includeProgress = false })
                        Column {
                            Text("Export without Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Exports flashcard content, formatting, media, and cloze cards only (excludes review history).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        "RUSH categories and deck notes are included automatically. Standard Anki apps ignore RUSH-specific extras.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Selected: ${if (includeProgress) "Export with Progress" else "Export without Progress"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingApkgExport = null
                        onTriggerExport(ExportFormat.APKG, scopeIds, fileName, includeProgress)
                    }
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { pendingApkgExport = null }) { Text("Cancel") }
            }
        )
    }
}
