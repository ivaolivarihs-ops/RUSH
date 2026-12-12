package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.ui.components.DeckCard

@Composable
fun HomeScreen(
    allDecks: List<DeckWithStats>,
    favoriteDecks: List<DeckWithStats>,
    recentDecks: List<DeckWithStats>,
    totalReviews: Int,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    onNavigateImport: () -> Unit,
    onNavigateCreate: () -> Unit,
    onNavigateExport: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column {
                            Text("${allDecks.size}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("Decks", style = MaterialTheme.typography.bodySmall)
                        }
                        Column {
                            Text("${allDecks.sumOf { it.totalCards }}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("Cards", style = MaterialTheme.typography.bodySmall)
                        }
                        Column {
                            Text("$totalReviews", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("Reviews", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onNavigateImport, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import")
                        }
                        FilledTonalButton(onClick = onNavigateCreate, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Create")
                        }
                        OutlinedButton(onClick = onNavigateExport, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Export")
                        }
                    }
                }
            }
        }

        if (favoriteDecks.isNotEmpty()) {
            item { Text("Favorites", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(favoriteDecks, key = { "fav_${it.deck.id}" }) { item ->
                DeckCard(
                    item = item,
                    onOpenDeck = { onOpenDeck(item.deck.id) },
                    onStudyDeck = { onStudyDeck(item.deck.id) },
                    onToggleFavorite = { onToggleFavorite(item.deck.id, item.deck.isFavorite) }
                )
            }
        }

        if (recentDecks.isNotEmpty()) {
            item { Text("Recent", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(recentDecks.take(5), key = { "rec_${it.deck.id}" }) { item ->
                DeckCard(
                    item = item,
                    onOpenDeck = { onOpenDeck(item.deck.id) },
                    onStudyDeck = { onStudyDeck(item.deck.id) },
                    onToggleFavorite = { onToggleFavorite(item.deck.id, item.deck.isFavorite) }
                )
            }
        }

        if (allDecks.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("Welcome to RUSH", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("Tap Import or Create to start studying offline.")
                    }
                }
            }
        }
    }
}
