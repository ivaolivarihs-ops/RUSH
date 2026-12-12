package com.rush.flashcards.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.ui.components.MainDeckGridTile
import com.rush.flashcards.ui.components.StudyHeatmap
import java.time.LocalDate

@Composable
fun HomeScreen(
    topLevelDecks: List<DeckWithStats>,
    favoriteDecks: List<DeckWithStats>,
    favoriteCardsCount: Int,
    heatmapCounts: Map<LocalDate, Int>,
    totalCardsCount: Int,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (DeckWithStats) -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    onRenameDeck: (String, String) -> Unit,
    onDeleteDeck: (String) -> Unit,
    onNavigateFavorites: () -> Unit,
    onStudyFavoriteCards: () -> Unit,
    onNavigateImport: () -> Unit,
    onNavigateCreate: () -> Unit,
    onNavigateExport: () -> Unit,
    onReorderDecks: (List<String>) -> Unit = {}
) {
    var editingDeck by remember { mutableStateOf<DeckWithStats?>(null) }
    var deletingDeck by remember { mutableStateOf<DeckWithStats?>(null) }

    var localOrderedDecks by remember(topLevelDecks) { mutableStateOf(topLevelDecks) }
    var draggingDeckId by remember { mutableStateOf<String?>(null) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val gridRows = remember(localOrderedDecks) { localOrderedDecks.chunked(2) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Yearly Study Heatmap at the top
        item {
            StudyHeatmap(
                dailyCounts = heatmapCounts,
                totalCardsInCollection = totalCardsCount
            )
        }

        // 2. Favorites directly below the Heatmap
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Text("Favorites", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = onNavigateFavorites) {
                            Text("View All")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onStudyFavoriteCards,
                            enabled = favoriteCardsCount > 0,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Favorite Cards ($favoriteCardsCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (favoriteDecks.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        ) {
                            favoriteDecks.forEach { fav ->
                                ElevatedSuggestionChip(
                                    onClick = { onOpenDeck(fav.deck.id) },
                                    icon = {
                                        Icon(
                                            if (fav.deck.isMainDeck) Icons.Filled.Folder else Icons.Filled.Star,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        val suffix = if (fav.deck.isMainDeck) "${fav.subdeckCount} subdecks" else "${fav.totalCards} cards"
                                        Text("${fav.deck.title} ($suffix)")
                                    }
                                )
                            }
                        }
                    } else {
                        Text(
                            "Tap the star on any main deck or subdeck to pin it here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Compact Action Bar (Import / Create / Export)
        item {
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

        // 4. Main Decks Grid (2-column compact boxes, press-and-hold to reorder)
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Decks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (localOrderedDecks.size > 1) {
                    Text(
                        "Hold & drag to reorder",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (topLevelDecks.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("No decks yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("Tap Create to make a Main Deck or Import a Quizlet set or folder.")
                    }
                }
            }
        } else {
            items(gridRows.size) { rowIdx ->
                val rowItems = gridRows[rowIdx]
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowItems.forEachIndexed { colIdx, item ->
                        val flatIdx = rowIdx * 2 + colIdx
                        val isDragging = draggingDeckId == item.deck.id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationX = dragOffsetX
                                        translationY = dragOffsetY
                                        scaleX = 1.04f
                                        scaleY = 1.04f
                                    }
                                }
                                .then(
                                    if (isDragging) {
                                        Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)
                                    } else Modifier
                                )
                                .pointerInput(item.deck.id, localOrderedDecks.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingDeckId = item.deck.id
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetX += dragAmount.x
                                            dragOffsetY += dragAmount.y
                                            val colShift = when {
                                                dragOffsetX > 140f -> 1
                                                dragOffsetX < -140f -> -1
                                                else -> 0
                                            }
                                            val rowShift = when {
                                                dragOffsetY > 120f -> 1
                                                dragOffsetY < -120f -> -1
                                                else -> 0
                                            }
                                            val currentIdx = localOrderedDecks.indexOfFirst { it.deck.id == item.deck.id }
                                            if (currentIdx >= 0 && (colShift != 0 || rowShift != 0)) {
                                                val targetIdx = (currentIdx + colShift + rowShift * 2)
                                                    .coerceIn(0, localOrderedDecks.lastIndex)
                                                if (targetIdx != currentIdx) {
                                                    val mutable = localOrderedDecks.toMutableList()
                                                    val moved = mutable.removeAt(currentIdx)
                                                    mutable.add(targetIdx, moved)
                                                    localOrderedDecks = mutable
                                                    dragOffsetX = 0f
                                                    dragOffsetY = 0f
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            draggingDeckId = null
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                            onReorderDecks(localOrderedDecks.map { it.deck.id })
                                        },
                                        onDragCancel = {
                                            draggingDeckId = null
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                            localOrderedDecks = topLevelDecks
                                        }
                                    )
                                }
                        ) {
                            MainDeckGridTile(
                                item = item,
                                onOpenDeck = { onOpenDeck(item.deck.id) },
                                onStudyDeck = { onStudyDeck(item) },
                                onToggleFavorite = { onToggleDeckFavorite(item.deck.id, item.deck.isFavorite) },
                                onEditDeck = { editingDeck = item },
                                onDeleteDeck = { deletingDeck = item },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    editingDeck?.let { target ->
        var newTitle by remember(target.deck.id) { mutableStateOf(target.deck.title) }
        AlertDialog(
            onDismissRequest = { editingDeck = null },
            title = { Text("Edit Deck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Deck Title") },
                        singleLine = true
                    )
                    TextButton(onClick = {
                        editingDeck = null
                        onOpenDeck(target.deck.id)
                    }) {
                        Text(if (target.deck.isMainDeck) "Manage Subdecks" else "Manage Flashcards")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameDeck(target.deck.id, newTitle)
                        editingDeck = null
                    },
                    enabled = newTitle.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingDeck = null }) { Text("Cancel") }
            }
        )
    }

    deletingDeck?.let { target ->
        val warning = if (target.deck.isMainDeck) {
            "Deleting main deck '${target.deck.title}' will also move its ${target.subdeckCount} subdeck(s) and ${target.totalCards} flashcard(s) to Trash."
        } else {
            "Move '${target.deck.title}' and its ${target.totalCards} flashcard(s) to Trash?"
        }
        AlertDialog(
            onDismissRequest = { deletingDeck = null },
            title = { Text("Delete Deck?") },
            text = { Text(warning) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDeck(target.deck.id)
                        deletingDeck = null
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingDeck = null }) { Text("Cancel") }
            }
        )
    }
}
