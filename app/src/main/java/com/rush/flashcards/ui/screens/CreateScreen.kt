package com.rush.flashcards.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.domain.DeckOrganizer

@Composable
fun CreateScreen(
    allDecks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    onCreateDeck: (title: String, description: String, categoryId: String?, parentDeckId: String?, isMainDeck: Boolean) -> Unit,
    onCreateCategory: (String) -> Unit,
    onAddCardToDeck: (deckId: String, front: String, back: String, notes: String) -> Unit,
    onOpenDeck: (String) -> Unit
) {
    var deckTitle by remember { mutableStateOf("") }
    var deckDesc by remember { mutableStateOf("") }
    var isMainDeck by remember { mutableStateOf(true) }
    var selectedParentId by remember { mutableStateOf<String?>(null) }
    var selectedCatId by remember { mutableStateOf<String?>(null) }
    var showNewCatDialog by remember { mutableStateOf(false) }

    val allDeckEntities = remember(allDecks) { allDecks.map { it.deck } }
    val mainDecks = allDecks
    val cardDecks = remember(allDecks) { allDecks.filterNot { it.deck.isMainDeck } }

    var quickDeckId by remember(cardDecks) { mutableStateOf(cardDecks.firstOrNull()?.deck?.id) }
    var cardFront by remember { mutableStateOf("") }
    var cardBack by remember { mutableStateOf("") }
    var cardNotes by remember { mutableStateOf("") }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("New Deck", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isMainDeck,
                        onClick = { isMainDeck = true; selectedParentId = null },
                        label = { Text("Main Deck") }
                    )
                    FilterChip(
                        selected = !isMainDeck && selectedParentId != null,
                        onClick = {
                            isMainDeck = false
                            if (selectedParentId == null) selectedParentId = mainDecks.firstOrNull()?.deck?.id
                        },
                        enabled = mainDecks.isNotEmpty(),
                        label = { Text("Subdeck") }
                    )
                    FilterChip(
                        selected = !isMainDeck && selectedParentId == null,
                        onClick = { isMainDeck = false; selectedParentId = null },
                        label = { Text("Standard") }
                    )
                }

                if (!isMainDeck && mainDecks.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = selectedParentId == null,
                            onClick = { selectedParentId = null },
                            label = { Text("No Parent") }
                        )
                        mainDecks.forEach { m ->
                            FilterChip(
                                selected = selectedParentId == m.deck.id,
                                onClick = { selectedParentId = m.deck.id },
                                label = { Text(DeckOrganizer.buildDeckPathLabel(m.deck.id, allDeckEntities)) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = deckTitle,
                    onValueChange = { deckTitle = it },
                    label = { Text(if (isMainDeck) "Main Deck Title (e.g. NURSING)" else "Deck Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = deckDesc,
                    onValueChange = { deckDesc = it },
                    label = { Text("Description (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = selectedCatId == null,
                        onClick = { selectedCatId = null },
                        label = { Text("Uncategorized") }
                    )
                    categories.forEach { cat ->
                        FilterChip(
                            selected = selectedCatId == cat.id,
                            onClick = { selectedCatId = cat.id },
                            label = { Text(cat.name) }
                        )
                    }
                    AssistChip(
                        onClick = { showNewCatDialog = true },
                        leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Category") }
                    )
                }

                Button(
                    onClick = {
                        onCreateDeck(deckTitle, deckDesc, selectedCatId, selectedParentId, isMainDeck)
                        deckTitle = ""
                        deckDesc = ""
                    },
                    enabled = deckTitle.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Create")
                }
            }
        }

        if (cardDecks.isNotEmpty()) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick Add Card", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        cardDecks.forEach { d ->
                            FilterChip(
                                selected = quickDeckId == d.deck.id,
                                onClick = { quickDeckId = d.deck.id },
                                label = { Text(DeckOrganizer.buildDeckPathLabel(d.deck.id, allDeckEntities)) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = cardFront,
                        onValueChange = { cardFront = it },
                        label = { Text("Front (Question)") },
                        minLines = 2,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cardBack,
                        onValueChange = { cardBack = it },
                        label = { Text("Back (Answer)") },
                        minLines = 3,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cardNotes,
                        onValueChange = { cardNotes = it },
                        label = { Text("Notes (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val target = quickDeckId ?: return@Button
                                onAddCardToDeck(target, cardFront, cardBack, cardNotes)
                                cardFront = ""
                                cardBack = ""
                                cardNotes = ""
                            },
                            enabled = quickDeckId != null && cardFront.isNotBlank() && cardBack.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Card")
                        }
                        quickDeckId?.let { id ->
                            OutlinedButton(onClick = { onOpenDeck(id) }) {
                                Text("Open")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewCatDialog) {
        var catName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCatDialog = false },
            title = { Text("New Category") },
            text = {
                OutlinedTextField(
                    value = catName,
                    onValueChange = { catName = it },
                    label = { Text("Category Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { onCreateCategory(catName); showNewCatDialog = false },
                    enabled = catName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewCatDialog = false }) { Text("Cancel") }
            }
        )
    }
}
