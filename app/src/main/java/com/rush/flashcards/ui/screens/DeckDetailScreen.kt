package com.rush.flashcards.ui.screens

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.ui.components.CardEditorDialog
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import java.io.File

@Composable
fun DeckDetailScreen(
    deck: DeckEntity?,
    subdecks: List<DeckWithStats>,
    cards: List<CardEntity>,
    allDecks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    onStudyDeck: () -> Unit,
    onStudyMainDeck: () -> Unit,
    onOpenSubdeck: (String) -> Unit,
    onStudySubdeck: (String) -> Unit,
    onCreateSubdeck: (title: String, description: String) -> Unit,
    onMoveSubdeck: (subdeckId: String, newParentId: String?) -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    onAddCardWithImages: (String, String, String, List<Uri>, List<Uri>) -> Unit,
    onAutoSaveCard: (CardEntity, String, String, String, String, Boolean) -> Unit,
    onAttachImageToCard: (String, CardSide, Uri) -> Unit,
    onRemoveCardImage: (CardImageEntity) -> Unit,
    onDuplicateCard: (CardEntity) -> Unit,
    onToggleCardFavorite: (String, Boolean) -> Unit,
    onDeleteCard: (String) -> Unit,
    onRenameDeck: (String, String) -> Unit,
    onAssignCategory: (String?) -> Unit,
    onExportDeckFormat: (ExportFormat, String) -> Unit,
    onDeleteDeck: (String, Boolean) -> Unit
) {
    if (deck == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp)) { Text("Deck not found.") }
        return
    }

    var showNewCardEditor by remember { mutableStateOf(false) }
    var showNewSubdeckDialog by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<CardEntity?>(null) }
    var renamingDeckTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletingDeckTarget by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var movingSubdeckId by remember { mutableStateOf<String?>(null) }
    var showDeckMenu by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }

    val mainDecks = remember(allDecks) { allDecks.filter { it.deck.isMainDeck && it.deck.id != deck.id } }
    val combinedCardsCount = remember(subdecks) { subdecks.sumOf { it.totalCards } }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (deck.isMainDeck) showNewSubdeckDialog = true else showNewCardEditor = true
                }
            ) {
                Icon(Icons.Filled.Add, contentDescription = if (deck.isMainDeck) "Add Subdeck" else "Add Card")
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
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                if (deck.parentDeckId != null) {
                                    val parentName = allDecks.firstOrNull { it.deck.id == deck.parentDeckId }?.deck?.title
                                    if (!parentName.isNullOrBlank()) {
                                        Text(
                                            "Subdeck of $parentName",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Text(deck.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            }
                            Box {
                                IconButton(onClick = { showDeckMenu = true }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "Deck Menu")
                                }
                                DropdownMenu(expanded = showDeckMenu, onDismissRequest = { showDeckMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Edit / Rename") },
                                        onClick = {
                                            showDeckMenu = false
                                            renamingDeckTarget = deck.id to deck.title
                                        }
                                    )
                                    if (!deck.isMainDeck && mainDecks.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Move to Main Deck") },
                                            onClick = {
                                                showDeckMenu = false
                                                movingSubdeckId = deck.id
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Export") },
                                        onClick = {
                                            showDeckMenu = false
                                            showExportMenu = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            showDeckMenu = false
                                            deletingDeckTarget = Triple(deck.id, deck.title, deck.isMainDeck)
                                        }
                                    )
                                }
                                DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                                    ExportFormat.entries.forEach { fmt ->
                                        DropdownMenuItem(
                                            text = { Text(fmt.label) },
                                            onClick = {
                                                showExportMenu = false
                                                val safeName = deck.title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                                onExportDeckFormat(fmt, "$safeName.${fmt.extension}")
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (deck.description.isNotBlank()) {
                            Text(deck.description, style = MaterialTheme.typography.bodyMedium)
                        }

                        if (deck.isMainDeck) {
                            Text(
                                "${subdecks.size} subdecks • $combinedCardsCount total flashcards",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onStudyMainDeck,
                                enabled = combinedCardsCount > 0,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Study All (Random)")
                            }
                        } else {
                            Button(
                                onClick = onStudyDeck,
                                enabled = cards.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Study (${cards.size})")
                            }
                        }

                        if (categories.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            ) {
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
                    }
                }
            }

            if (deck.isMainDeck) {
                if (subdecks.isEmpty()) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("No subdecks yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("Tap + to add subdecks under ${deck.title}.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else {
                    items(subdecks, key = { it.deck.id }) { sub ->
                        DeckCard(
                            item = sub,
                            onOpenDeck = { onOpenSubdeck(sub.deck.id) },
                            onStudyDeck = { onStudySubdeck(sub.deck.id) },
                            onToggleFavorite = { onToggleDeckFavorite(sub.deck.id, sub.deck.isFavorite) },
                            onEditDeck = { renamingDeckTarget = sub.deck.id to sub.deck.title },
                            onMoveDeck = { movingSubdeckId = sub.deck.id },
                            onDeleteDeck = { deletingDeckTarget = Triple(sub.deck.id, sub.deck.title, false) }
                        )
                    }
                }
            } else {
                items(cards, key = { it.id }) { card ->
                    val imgs = imagesByCard[card.id].orEmpty()
                    val frontFiles = imgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
                    val backFiles = imgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingCard = card }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FormattedCardText(
                                text = card.front,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            if (frontFiles.isNotEmpty()) {
                                LocalCardImageRow(files = frontFiles)
                            }
                            HorizontalDivider()
                            FormattedCardText(
                                text = card.back,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (backFiles.isNotEmpty()) {
                                LocalCardImageRow(files = backFiles)
                            }
                            if (card.notes.isNotBlank()) {
                                Text(
                                    card.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "${card.status.name} • ${card.reviewCount} reviews",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row {
                                    IconButton(onClick = { editingCard = card }) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Edit")
                                    }
                                    IconButton(onClick = { onDuplicateCard(card) }) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate")
                                    }
                                    IconButton(onClick = { onToggleCardFavorite(card.id, card.isFavorite) }) {
                                        Icon(
                                            if (card.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                            contentDescription = "Favorite",
                                            tint = if (card.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onDeleteCard(card.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewCardEditor) {
        CardEditorDialog(
            existingCard = null,
            currentDeckId = deck.id,
            allDecks = allDecks.filter { !it.deck.isMainDeck },
            cardImages = emptyList(),
            imageFileProvider = imageFileProvider,
            onSaveNew = { f, b, n, fUris, bUris -> onAddCardWithImages(f, b, n, fUris, bUris) },
            onAutoSaveExisting = { _, _, _, _, _, _ -> },
            onAttachImageToExisting = { _, _, _ -> },
            onRemoveExistingImage = {},
            onDismiss = { showNewCardEditor = false }
        )
    }

    if (showNewSubdeckDialog) {
        var subTitle by remember { mutableStateOf("") }
        var subDesc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewSubdeckDialog = false },
            title = { Text("New Subdeck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subTitle,
                        onValueChange = { subTitle = it },
                        label = { Text("Subdeck Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = subDesc,
                        onValueChange = { subDesc = it },
                        label = { Text("Description (optional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreateSubdeck(subTitle, subDesc)
                        showNewSubdeckDialog = false
                    },
                    enabled = subTitle.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewSubdeckDialog = false }) { Text("Cancel") }
            }
        )
    }

    editingCard?.let { card ->
        val liveCard = cards.firstOrNull { it.id == card.id } ?: card
        CardEditorDialog(
            existingCard = liveCard,
            currentDeckId = deck.id,
            allDecks = allDecks.filter { !it.deck.isMainDeck },
            cardImages = imagesByCard[liveCard.id].orEmpty(),
            imageFileProvider = imageFileProvider,
            onSaveNew = { _, _, _, _, _ -> },
            onAutoSaveExisting = onAutoSaveCard,
            onAttachImageToExisting = onAttachImageToCard,
            onRemoveExistingImage = onRemoveCardImage,
            onDismiss = { editingCard = null }
        )
    }

    renamingDeckTarget?.let { (targetId, initialTitle) ->
        var newTitle by remember(targetId) { mutableStateOf(initialTitle) }
        AlertDialog(
            onDismissRequest = { renamingDeckTarget = null },
            title = { Text("Rename Deck") },
            text = { OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    onClick = { onRenameDeck(targetId, newTitle); renamingDeckTarget = null },
                    enabled = newTitle.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renamingDeckTarget = null }) { Text("Cancel") } }
        )
    }

    deletingDeckTarget?.let { (targetId, targetTitle, isMain) ->
        val message = if (isMain) {
            "Deleting main deck '$targetTitle' will also move its subdecks and all their flashcards to Trash."
        } else {
            "Move '$targetTitle' and its flashcards to Trash?"
        }
        AlertDialog(
            onDismissRequest = { deletingDeckTarget = null },
            title = { Text("Delete Deck?") },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingDeckTarget = null
                        onDeleteDeck(targetId, targetId == deck.id)
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingDeckTarget = null }) { Text("Cancel") }
            }
        )
    }

    movingSubdeckId?.let { subId ->
        val candidates = allDecks.filter { it.deck.isMainDeck }
        AlertDialog(
            onDismissRequest = { movingSubdeckId = null },
            title = { Text("Move Subdeck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onMoveSubdeck(subId, null); movingSubdeckId = null }) {
                        Text("Top-level (Standalone)")
                    }
                    candidates.forEach { m ->
                        TextButton(onClick = { onMoveSubdeck(subId, m.deck.id); movingSubdeckId = null }) {
                            Text(m.deck.title)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { movingSubdeckId = null }) { Text("Cancel") }
            }
        )
    }
}
