package com.rush.flashcards.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.ui.components.DeckCard

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoriesScreen(
    categories: List<CategoryEntity>,
    selectedCategoryDecks: List<DeckWithStats>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    onCreateCategory: (String) -> Unit,
    onRenameCategory: (String, String) -> Unit,
    onDeleteCategory: (CategoryEntity) -> Unit,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    var menuCategoryId by remember { mutableStateOf<String?>(null) }
    var searchInput by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }

    LaunchedEffect(searchInput) {
        delay(200)
        debouncedQuery = searchInput.trim()
    }
    val visibleCategories = remember(categories, debouncedQuery) {
        if (debouncedQuery.isBlank()) categories
        else categories.filter { it.name.contains(debouncedQuery, ignoreCase = true) }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add Category")
            }
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            if (selectedCategoryId != null) {
                val activeCat = categories.firstOrNull { it.id == selectedCategoryId }
                item {
                    OutlinedButton(onClick = { onSelectCategory(null) }) {
                        Text("← All Major Categories")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            activeCat?.name ?: "Category",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        if (activeCat != null) {
                            IconButton(onClick = { renameTarget = activeCat }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Rename Category")
                            }
                            IconButton(onClick = { deleteTarget = activeCat }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Delete Category",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                items(selectedCategoryDecks, key = { it.deck.id }) { deck ->
                    DeckCard(
                        item = deck,
                        onOpenDeck = { onOpenDeck(deck.deck.id) },
                        onStudyDeck = { onStudyDeck(deck.deck.id) },
                        onToggleFavorite = { onToggleFavorite(deck.deck.id, deck.deck.isFavorite) }
                    )
                }
            } else {
                item {
                    OutlinedTextField(
                        value = searchInput,
                        onValueChange = { searchInput = it },
                        placeholder = { Text("Search categories...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                items(visibleCategories, key = { it.id }) { cat ->
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { onSelectCategory(cat.id) },
                                onLongClick = { menuCategoryId = cat.id }
                            )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp).fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text(cat.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Box {
                                IconButton(onClick = { menuCategoryId = cat.id }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "Category Options")
                                }
                                DropdownMenu(
                                    expanded = menuCategoryId == cat.id,
                                    onDismissRequest = { menuCategoryId = null }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Rename Category") },
                                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                        onClick = {
                                            menuCategoryId = null
                                            renameTarget = cat
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete Category", color = MaterialTheme.colorScheme.error) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = {
                                            menuCategoryId = null
                                            deleteTarget = cat
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Major Category") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Category Name") }) },
            confirmButton = {
                TextButton(onClick = { onCreateCategory(name); showCreate = false }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Category") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }) },
            confirmButton = {
                TextButton(onClick = { onRenameCategory(target.id, newName); renameTarget = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Category?") },
            text = {
                Text(
                    "Delete \"${target.name}\"? Your decks, subdecks, flashcards, and review history will NOT be deleted — any decks in this category will remain intact with no category assigned."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCategory(target)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}
