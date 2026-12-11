package com.rush.flashcards.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.components.DeckCard

@Composable
fun AllDecksScreen(
    decks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    onCreateDeck: (String, String, String?) -> Unit,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(DeckOrganizer.DeckSortMode.PINNED_AND_FAVORITES) }
    val sortedDecks = remember(decks, sortMode) { DeckOrganizer.sortDecks(decks, sortMode) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Create Deck")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                DeckOrganizer.DeckSortMode.entries.forEach { mode ->
                    FilterChip(
                        selected = sortMode == mode,
                        onClick = { sortMode = mode },
                        label = {
                            Text(
                                when (mode) {
                                    DeckOrganizer.DeckSortMode.PINNED_AND_FAVORITES -> "Pinned"
                                    DeckOrganizer.DeckSortMode.TITLE_ASC -> "A-Z"
                                    DeckOrganizer.DeckSortMode.RECENTLY_STUDIED -> "Recent"
                                    DeckOrganizer.DeckSortMode.CREATED_DESC -> "Created"
                                    DeckOrganizer.DeckSortMode.CARD_COUNT_DESC -> "Cards"
                                    DeckOrganizer.DeckSortMode.DUE_COUNT_DESC -> "Due"
                                }
                            )
                        }
                    )
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(sortedDecks, key = { it.deck.id }) { item ->
                    DeckCard(
                        item = item,
                        onOpenDeck = { onOpenDeck(item.deck.id) },
                        onStudyDeck = { onStudyDeck(item.deck.id) },
                        onToggleFavorite = { onToggleFavorite(item.deck.id, item.deck.isFavorite) }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var selectedCatId by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New Deck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") })
                    if (categories.isNotEmpty()) {
                        categories.forEach { cat ->
                            Row {
                                RadioButton(selected = selectedCatId == cat.id, onClick = { selectedCatId = cat.id })
                                Text(cat.name, modifier = Modifier.padding(top = 12.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { if (title.isNotBlank()) { onCreateDeck(title, desc, selectedCatId); showCreateDialog = false } }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }
}
