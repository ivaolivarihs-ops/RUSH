package com.rush.flashcards.ui.screens

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.ui.components.CardEditorDialog
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import java.io.File

@Composable
fun DeckDetailScreen(
    deck: DeckEntity?,
    cards: List<CardEntity>,
    allDecks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    onStudyDeck: () -> Unit,
    onAddCardWithImages: (String, String, String, List<Uri>, List<Uri>) -> Unit,
    onAutoSaveCard: (CardEntity, String, String, String, String, Boolean) -> Unit,
    onAttachImageToCard: (String, CardSide, Uri) -> Unit,
    onRemoveCardImage: (CardImageEntity) -> Unit,
    onDuplicateCard: (CardEntity) -> Unit,
    onToggleCardFavorite: (String, Boolean) -> Unit,
    onDeleteCard: (String) -> Unit,
    onRenameDeck: (String) -> Unit,
    onAssignCategory: (String?) -> Unit,
    onExportDeckFormat: (ExportFormat, String) -> Unit,
    onDeleteDeck: () -> Unit
) {
    if (deck == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp)) { Text("Deck not found.") }
        return
    }

    var showNewCardEditor by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<CardEntity?>(null) }
    var showRename by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showNewCardEditor = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add Card")
            }
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(deck.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        if (deck.description.isNotBlank()) {
                            Text(deck.description, style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        ) {
                            Button(onClick = onStudyDeck, enabled = cards.isNotEmpty()) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Study (${cards.size})")
                            }
                            OutlinedButton(onClick = { showRename = true }) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Rename")
                            }
                            Box {
                                OutlinedButton(onClick = { showExportMenu = true }) {
                                    Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export")
                                }
                                DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                                    ExportFormat.entries.forEach { fmt ->
                                        DropdownMenuItem(
                                            text = { Text(fmt.label) },
                                            onClick = {
                                                showExportMenu = false
                                                val safeName = deck.title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                                onExportDeckFormat(fmt, "$safeName.${fmt.extension}")
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (categories.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = deck.categoryId == null,
                                    onClick = { onAssignCategory(null) },
                                    label = { Text("Uncategorized") }
                                )
                                categories.forEach { cat ->
                                    FilterChip(
                                        selected = deck.categoryId == cat.id,
                                        onClick = { onAssignCategory(cat.id) },
                                        label = { Text(cat.name) }
                                    )
                                }
                            }
                        }

                        TextButton(onClick = onDeleteDeck) {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            items(cards, key = { it.id }) { card ->
                val imgs = imagesByCard[card.id].orEmpty()
                val frontFiles = imgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
                val backFiles = imgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingCard = card }
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FormattedCardText(
                            text = card.front,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        if (frontFiles.isNotEmpty()) {
                            LocalCardImageRow(files = frontFiles)
                        }
                        HorizontalDivider()
                        FormattedCardText(
                            text = card.back,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (backFiles.isNotEmpty()) {
                            LocalCardImageRow(files = backFiles)
                        }
                        if (card.notes.isNotBlank()) {
                            Text(
                                card.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "${card.status.name} • ${card.reviewCount} reviews",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row {
                                IconButton(onClick = { editingCard = card }) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Edit")
                                }
                                IconButton(onClick = { onDuplicateCard(card) }) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate")
                                }
                                IconButton(onClick = { onToggleCardFavorite(card.id, card.isFavorite) }) {
                                    Icon(
                                        if (card.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                        contentDescription = "Favorite",
                                        tint = if (card.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteCard(card.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewCardEditor) {
        CardEditorDialog(
            existingCard = null,
            currentDeckId = deck.id,
            allDecks = allDecks,
            cardImages = emptyList(),
            imageFileProvider = imageFileProvider,
            onSaveNew = { f, b, n, fUris, bUris -> onAddCardWithImages(f, b, n, fUris, bUris) },
            onAutoSaveExisting = { _, _, _, _, _, _ -> },
            onAttachImageToExisting = { _, _, _ -> },
            onRemoveExistingImage = {},
            onDismiss = { showNewCardEditor = false }
        )
    }

    editingCard?.let { card ->
        val liveCard = cards.firstOrNull { it.id == card.id } ?: card
        CardEditorDialog(
            existingCard = liveCard,
            currentDeckId = deck.id,
            allDecks = allDecks,
            cardImages = imagesByCard[liveCard.id].orEmpty(),
            imageFileProvider = imageFileProvider,
            onSaveNew = { _, _, _, _, _ -> },
            onAutoSaveExisting = onAutoSaveCard,
            onAttachImageToExisting = onAttachImageToCard,
            onRemoveExistingImage = onRemoveCardImage,
            onDismiss = { editingCard = null }
        )
    }

    if (showRename) {
        var newTitle by remember(deck.title) { mutableStateOf(deck.title) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename Deck") },
            text = { OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { onRenameDeck(newTitle); showRename = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } }
        )
    }
}
