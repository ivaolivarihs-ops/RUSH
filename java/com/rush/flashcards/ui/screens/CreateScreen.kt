package com.rush.flashcards.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.components.RushModernCard

@Composable
fun CreateScreen(
    allDecks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    onCreateDeck: (title: String, description: String, categoryId: String?, parentDeckId: String?, isMainDeck: Boolean) -> Unit,
    onCreateCategory: (String) -> Unit
) {
    var deckTitle by remember { mutableStateOf("") }
    var deckDesc by remember { mutableStateOf("") }
    var isMainDeck by remember { mutableStateOf(true) }
    var selectedParentId by remember { mutableStateOf<String?>(null) }
    var selectedCatId by remember { mutableStateOf<String?>(null) }
    var showNewCatDialog by remember { mutableStateOf(false) }

    val allDeckEntities = remember(allDecks) { allDecks.map { it.deck } }
    val mainDecks = allDecks

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        RushModernCard(modifier = Modifier.fillMaxWidth()) {
            val chipColors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                labelColor = MaterialTheme.colorScheme.onSurface
            )
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "New Deck",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isMainDeck,
                        onClick = { isMainDeck = true; selectedParentId = null },
                        label = { Text("Main Deck") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = !isMainDeck && selectedParentId != null,
                        onClick = {
                            isMainDeck = false
                            if (selectedParentId == null) selectedParentId = mainDecks.firstOrNull()?.deck?.id
                        },
                        enabled = mainDecks.isNotEmpty(),
                        label = { Text("Subdeck") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = !isMainDeck && selectedParentId == null,
                        onClick = { isMainDeck = false; selectedParentId = null },
                        label = { Text("Standard") },
                        colors = chipColors
                    )
                }

                if (!isMainDeck && mainDecks.isNotEmpty()) {
                    Text(
                        text = selectedParentId?.let {
                            "Destination: ${DeckOrganizer.buildDeckPathLabel(it, allDeckEntities)}"
                        } ?: "Destination: Top-level",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = selectedParentId == null,
                            onClick = { selectedParentId = null },
                            label = { Text("No Parent") },
                            colors = chipColors
                        )
                        mainDecks.forEach { m ->
                            FilterChip(
                                selected = selectedParentId == m.deck.id,
                                onClick = { selectedParentId = m.deck.id },
                                label = { Text(DeckOrganizer.buildDeckPathLabel(m.deck.id, allDeckEntities)) },
                                colors = chipColors
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = deckTitle,
                    onValueChange = { deckTitle = it },
                    label = { Text(if (isMainDeck) "Main Deck Title" else "Deck Title") },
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
                        label = { Text("No Category") },
                        colors = chipColors
                    )
                    categories.forEach { cat ->
                        FilterChip(
                            selected = selectedCatId == cat.id,
                            onClick = { selectedCatId = cat.id },
                            label = { Text(cat.name) },
                            colors = chipColors
                        )
                    }
                    AssistChip(
                        onClick = { showNewCatDialog = true },
                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Category") },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            leadingIconContentColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                Button(
                    onClick = {
                        onCreateDeck(deckTitle, deckDesc, selectedCatId, selectedParentId, isMainDeck)
                        deckTitle = ""
                        deckDesc = ""
                    },
                    enabled = deckTitle.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                ) {
                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Create")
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
