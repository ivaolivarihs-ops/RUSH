package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity

@Composable
fun TrashScreen(
    deletedDecks: List<DeckEntity>,
    deletedCards: List<CardEntity>,
    deletedCategories: List<CategoryEntity>,
    onRestoreDeck: (String) -> Unit,
    onRestoreCard: (String) -> Unit,
    onRestoreCategory: (String) -> Unit,
    onPermanentDeleteDeck: (String) -> Unit,
    onPermanentDeleteCard: (String) -> Unit,
    onPermanentDeleteCategory: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (deletedDecks.isEmpty() && deletedCards.isEmpty() && deletedCategories.isEmpty()) {
            item { Text("Trash is empty.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(deletedDecks, key = { "td_${it.id}" }) { deck ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(deck.title, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreDeck(deck.id) }) { Text("Restore") }
                    TextButton(onClick = { onPermanentDeleteDeck(deck.id) }) { Text("Delete") }
                }
            }
        }
        items(deletedCards, key = { "tc_${it.id}" }) { card ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(card.front, maxLines = 1, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreCard(card.id) }) { Text("Restore") }
                    TextButton(onClick = { onPermanentDeleteCard(card.id) }) { Text("Delete") }
                }
            }
        }
        items(deletedCategories, key = { "tcat_${it.id}" }) { cat ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(cat.name, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreCategory(cat.id) }) { Text("Restore") }
                    TextButton(onClick = { onPermanentDeleteCategory(cat.id) }) { Text("Delete") }
                }
            }
        }
    }
}
