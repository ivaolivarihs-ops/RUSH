package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.ui.components.DeckCard

@Composable
fun RecentlyStudiedScreen(
    recentDecks: List<DeckWithStats>,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit
) {
    if (recentDecks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("No study sessions recorded yet. Open any deck and tap Study to begin.")
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(recentDecks, key = { it.deck.id }) { item ->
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
