package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.ui.components.DeckCard

@Composable
fun FavoritesScreen(
    favoriteDecks: List<DeckWithStats>,
    favoriteCards: List<CardSearchHit>,
    cardQuery: String,
    onCardQueryChange: (String) -> Unit,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onStudyFavoriteCards: () -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    onToggleCardFavorite: (String, Boolean) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Favorite Cards (${favoriteCards.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Button(onClick = onStudyFavoriteCards, enabled = favoriteCards.isNotEmpty()) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Study Favorites")
                }
            }
        }
        item {
            OutlinedTextField(
                value = cardQuery,
                onValueChange = onCardQueryChange,
                label = { Text("Search favorite cards...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        items(favoriteCards, key = { "fc_${it.card.id}" }) { hit ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(14.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(hit.card.front, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(hit.card.back, style = MaterialTheme.typography.bodyMedium)
                        Text("Deck: ${hit.deckTitle}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onToggleCardFavorite(hit.card.id, hit.card.isFavorite) }) {
                        Icon(Icons.Filled.Star, contentDescription = "Unfavorite", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (favoriteDecks.isNotEmpty()) {
            item {
                Spacer(Modifier.height(8.dp))
                Text("Favorite Decks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(favoriteDecks, key = { "fd_${it.deck.id}" }) { item ->
                DeckCard(
                    item = item,
                    onOpenDeck = { onOpenDeck(item.deck.id) },
                    onStudyDeck = { onStudyDeck(item.deck.id) },
                    onToggleFavorite = { onToggleDeckFavorite(item.deck.id, item.deck.isFavorite) }
                )
            }
        }
    }
}
