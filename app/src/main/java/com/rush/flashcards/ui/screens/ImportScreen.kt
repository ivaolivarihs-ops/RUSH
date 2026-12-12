package com.rush.flashcards.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.backup.ApkjInspectResult
import com.rush.flashcards.data.backup.ApkjPayload
import com.rush.flashcards.data.importer.*
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.ui.components.QuizletWebViewDialog

private enum class ImportTab(val label: String) {
    QUIZLET("Quizlet"),
    FILE("File"),
    TEXT("Text"),
    BACKUP("Backup")
}

@Composable
fun ImportScreen(
    isImporting: Boolean,
    allDecks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    inspectedBackup: ApkjInspectResult?,
    quizletWebViewRequest: ImportResult.RequiresWebView?,
    bulkRawText: String,
    bulkParseResult: BulkParseResult?,
    onImportQuizletUrl: (String, String?) -> Unit,
    onQuizletWebViewExtracted: (String, String?) -> Unit,
    onDismissQuizletWebView: () -> Unit,
    onPickAnyFile: () -> Unit,
    onParseBulkText: (String, BulkFormat, SeparatorOption, Int, Int, Int?, Boolean) -> Unit,
    onConfirmBulkImport: (String?, String, String?, Boolean) -> Unit,
    onClearBulkPreview: () -> Unit,
    onPickApkjFile: () -> Unit,
    onConfirmRestore: (ApkjPayload, Set<String>?) -> Unit,
    onCancelRestore: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(ImportTab.QUIZLET) }
    var quizletUrl by remember { mutableStateOf("") }
    var customDeckTitle by remember { mutableStateOf("") }

    var pastedText by remember(bulkRawText) { mutableStateOf(bulkRawText) }
    var formatOverride by remember { mutableStateOf(BulkFormat.AUTO) }
    var sepOverride by remember { mutableStateOf(SeparatorOption.AUTO) }
    var frontCol by remember { mutableIntStateOf(0) }
    var backCol by remember { mutableIntStateOf(1) }
    var hasHeader by remember { mutableStateOf(false) }
    var skipDuplicates by remember { mutableStateOf(true) }
    var targetDeckId by remember { mutableStateOf<String?>(null) }
    var newDeckTitle by remember { mutableStateOf("") }
    var selectedCatId by remember { mutableStateOf<String?>(null) }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // Clean icon-driven source tabs
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                selected = selectedTab == ImportTab.QUIZLET,
                onClick = { selectedTab = ImportTab.QUIZLET },
                leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Quizlet") }
            )
            FilterChip(
                selected = selectedTab == ImportTab.FILE,
                onClick = { selectedTab = ImportTab.FILE },
                leadingIcon = { Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("File") }
            )
            FilterChip(
                selected = selectedTab == ImportTab.TEXT,
                onClick = { selectedTab = ImportTab.TEXT },
                leadingIcon = { Icon(Icons.Filled.TextFields, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Text") }
            )
            FilterChip(
                selected = selectedTab == ImportTab.BACKUP,
                onClick = { selectedTab = ImportTab.BACKUP },
                leadingIcon = { Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Backup") }
            )
        }

        when (selectedTab) {
            ImportTab.QUIZLET -> {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Quizlet Link", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = quizletUrl,
                            onValueChange = { quizletUrl = it },
                            label = { Text("Paste Quizlet URL") },
                            placeholder = { Text("https://quizlet.com/...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customDeckTitle,
                            onValueChange = { customDeckTitle = it },
                            label = { Text("Deck Title (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onImportQuizletUrl(quizletUrl, customDeckTitle.ifBlank { null }) },
                            enabled = !isImporting && quizletUrl.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isImporting) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (isImporting) "Importing..." else "Import")
                        }
                    }
                }
            }

            ImportTab.FILE -> {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Import File", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Supports CSV, TSV, TXT, JSON, Anki (.apkg), and RUSH (.apkj).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onPickAnyFile,
                            enabled = !isImporting,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Choose File")
                        }
                    }
                }
            }

            ImportTab.TEXT -> {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Bulk Paste", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = pastedText,
                            onValueChange = { pastedText = it },
                            label = { Text("Paste cards (CSV, TSV, or TXT)") },
                            minLines = 5,
                            maxLines = 12,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onParseBulkText(pastedText, formatOverride, sepOverride, frontCol, backCol, null, hasHeader)
                            },
                            enabled = pastedText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Preview, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Preview Cards")
                        }
                    }
                }
            }

            ImportTab.BACKUP -> {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Restore Backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Select an .apkj file to restore decks, cards, images, and review history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onPickApkjFile, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Select .apkj")
                        }
                    }
                }
            }
        }

        // Bulk Preview & Column Mapping Section (appears for both File and Text imports)
        if (bulkParseResult != null && (selectedTab == ImportTab.FILE || selectedTab == ImportTab.TEXT)) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Preview (${bulkParseResult.previewCards.size} cards)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = onClearBulkPreview) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear")
                        }
                    }

                    Text(
                        "Detected: ${bulkParseResult.detectedFormat.label} • ${bulkParseResult.detectedSeparator.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (bulkParseResult.malformedRows.isNotEmpty()) {
                        Text(
                            "${bulkParseResult.malformedRows.size} malformed row(s) skipped",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (bulkParseResult.duplicateCount > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = skipDuplicates, onCheckedChange = { skipDuplicates = it })
                            Text("Skip ${bulkParseResult.duplicateCount} duplicate(s)", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    // Separator override chips
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        SeparatorOption.entries.forEach { opt ->
                            FilterChip(
                                selected = sepOverride == opt,
                                onClick = {
                                    sepOverride = opt
                                    onParseBulkText(pastedText, formatOverride, opt, frontCol, backCol, null, hasHeader)
                                },
                                label = { Text(opt.label) }
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = hasHeader,
                            onCheckedChange = {
                                hasHeader = it
                                onParseBulkText(pastedText, formatOverride, sepOverride, frontCol, backCol, null, it)
                            }
                        )
                        Text("First row is header", style = MaterialTheme.typography.bodySmall)
                    }

                    if (bulkParseResult.columnCount >= 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            ColumnSelectorDropdown(
                                label = "Front Col",
                                headers = bulkParseResult.headers,
                                selected = frontCol,
                                onSelect = { col ->
                                    frontCol = col
                                    onParseBulkText(pastedText, formatOverride, sepOverride, col, backCol, null, hasHeader)
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ColumnSelectorDropdown(
                                label = "Back Col",
                                headers = bulkParseResult.headers,
                                selected = backCol,
                                onSelect = { col ->
                                    backCol = col
                                    onParseBulkText(pastedText, formatOverride, sepOverride, frontCol, col, null, hasHeader)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Target deck choice
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = targetDeckId == null,
                            onClick = { targetDeckId = null },
                            label = { Text("+ New Deck") }
                        )
                        allDecks.forEach { d ->
                            FilterChip(
                                selected = targetDeckId == d.deck.id,
                                onClick = { targetDeckId = d.deck.id },
                                label = { Text(d.deck.title) }
                            )
                        }
                    }

                    if (targetDeckId == null) {
                        OutlinedTextField(
                            value = newDeckTitle,
                            onValueChange = { newDeckTitle = it },
                            label = { Text("New Deck Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (categories.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = selectedCatId == null,
                                    onClick = { selectedCatId = null },
                                    label = { Text("No Category") }
                                )
                                categories.forEach { c ->
                                    FilterChip(
                                        selected = selectedCatId == c.id,
                                        onClick = { selectedCatId = c.id },
                                        label = { Text(c.name) }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // Preview first 15 cards
                    bulkParseResult.previewCards.take(15).forEach { row ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(
                                "${row.rowNumber}. ${row.front}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2
                            )
                            Text(
                                row.back,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                    }
                    if (bulkParseResult.previewCards.size > 15) {
                        Text(
                            "...and ${bulkParseResult.previewCards.size - 15} more cards",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }

                    Button(
                        onClick = {
                            onConfirmBulkImport(targetDeckId, newDeckTitle, selectedCatId, skipDuplicates)
                        },
                        enabled = bulkParseResult.previewCards.isNotEmpty() && !isImporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Import ${if (skipDuplicates) bulkParseResult.previewCards.count { !it.isDuplicate } else bulkParseResult.previewCards.size} Cards")
                    }
                }
            }
        }
    }

    quizletWebViewRequest?.let { req ->
        QuizletWebViewDialog(
            url = req.url,
            setId = req.setId,
            onExtractedJson = { payload -> onQuizletWebViewExtracted(payload, customDeckTitle.ifBlank { null }) },
            onDismiss = onDismissQuizletWebView
        )
    }

    inspectedBackup?.let { inspected ->
        var selectedIds by remember(inspected) {
            mutableStateOf(inspected.payload.decks.map { it.id }.toSet())
        }
        AlertDialog(
            onDismissRequest = onCancelRestore,
            title = { Text("Restore Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${inspected.payload.decks.size} deck(s), ${inspected.payload.cards.size} card(s), ${inspected.payload.reviewHistory.size} reviews.")
                    inspected.payload.decks.forEach { deck ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = deck.id in selectedIds,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selectedIds + deck.id else selectedIds - deck.id
                                }
                            )
                            Text(deck.title)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onConfirmRestore(inspected.payload, selectedIds) },
                    enabled = selectedIds.isNotEmpty()
                ) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = onCancelRestore) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ColumnSelectorDropdown(
    label: String,
    headers: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${headers.getOrNull(selected) ?: "Col ${selected + 1}"}", maxLines = 1)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            headers.forEachIndexed { idx, name ->
                DropdownMenuItem(
                    text = { Text("${idx + 1}: $name") },
                    onClick = { onSelect(idx); expanded = false }
                )
            }
        }
    }
}
