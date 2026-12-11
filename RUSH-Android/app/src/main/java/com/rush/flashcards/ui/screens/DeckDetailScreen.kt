package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity

@Composable
fun DeckDetailScreen(
    deck: DeckEntity?,
    cards: List<CardEntity>,
    categories: List<CategoryEntity>,
    onStudyDeck: () -> Unit,
    onAddCard: (String, String) -> Unit,
    onToggleCardFavorite: (String, Boolean) -> Unit,
    onDeleteCard: (String) -> Unit,
    onRenameDeck: (String) -> Unit,
    onAssignCategory: (String?) -> Unit,
    onExportDeck: () -> Unit,
    onDeleteDeck: () -> Unit
) {
    if (deck == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp)) { Text("Deck not found.") }
        return
    }

    var showAddCard by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddCard = true }) {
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
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(deck.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        if (deck.description.isNotBlank()) Text(deck.description, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onStudyDeck, enabled = cards.isNotEmpty()) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Study (${cards.size})")
                            }
                            OutlinedButton(onClick = { showRename = true }) { Text("Rename") }
                            OutlinedButton(onClick = onExportDeck) { Text("Export .apkj") }
                        }
                        if (categories.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            Text("Delete Deck", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            items(cards, key = { it.id }) { card ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(card.front, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(card.back, style = MaterialTheme.typography.bodyMedium)
                            Text("Status: ${card.status.name} • Reviews: ${card.reviewCount}", style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { onToggleCardFavorite(card.id, card.isFavorite) }) {
                            Icon(
                                if (card.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = "Favorite Card",
                                tint = if (card.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteCard(card.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete Card")
                        }
                    }
                }
            }
        }
    }

    if (showAddCard) {
        var front by remember { mutableStateOf("") }
        var back by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddCard = false },
            title = { Text("Add Flashcard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = front, onValueChange = { front = it }, label = { Text("Question / Front") })
                    OutlinedTextField(value = back, onValueChange = { back = it }, label = { Text("Answer / Back") })
                }
            },
            confirmButton = {
                TextButton(onClick = { onAddCard(front, back); showAddCard = false }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddCard = false }) { Text("Cancel") } }
        )
    }

    if (showRename) {
        var newTitle by remember(deck.title) { mutableStateOf(deck.title) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename Deck") },
            text = { OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }) },
            confirmButton = {
                TextButton(onClick = { onRenameDeck(newTitle); showRename = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } }
        )
    }
}
