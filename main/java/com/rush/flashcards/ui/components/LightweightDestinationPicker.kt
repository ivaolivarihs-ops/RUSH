package com.rush.flashcards.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.domain.DestinationIndexEntry
import com.rush.flashcards.domain.DestinationSearchIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

sealed interface MoveSelectionRequest {
    val itemCount: Int

    data class MoveDecks(
        val deckIds: Set<String>
    ) : MoveSelectionRequest {
        override val itemCount: Int get() = deckIds.size
    }

    data class MoveCards(
        val cardIds: Set<String>,
        val sourceDeckId: String? = null
    ) : MoveSelectionRequest {
        override val itemCount: Int get() = cardIds.size
    }
}

private enum class DestinationPickerMode {
    SEARCH,
    BROWSE_FOLDERS
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun LightweightDestinationPickerSheet(
    request: MoveSelectionRequest,
    searchIndex: DestinationSearchIndex,
    recentDestinationIds: List<String>,
    isExecutingMove: Boolean,
    onDismiss: () -> Unit,
    onConfirmMoveDecks: (deckIds: List<String>, targetParentId: String?) -> Unit,
    onConfirmMoveCards: (cardIds: List<String>, targetDeckId: String) -> Unit
) {
    val allowTopLevelHome = request is MoveSelectionRequest.MoveDecks

    val excludedIds = remember(request, searchIndex) {
        when (request) {
            is MoveSelectionRequest.MoveDecks -> {
                HashSet<String>(request.deckIds.size * 2).apply {
                    request.deckIds.forEach { id -> searchIndex.collectBlockedSubtree(id, this) }
                }
            }
            is MoveSelectionRequest.MoveCards -> {
                request.sourceDeckId?.let { setOf(it) } ?: emptySet()
            }
        }
    }

    val recentEntries = remember(recentDestinationIds, searchIndex, excludedIds) {
        recentDestinationIds.mapNotNull { id ->
            if (id in excludedIds) null else searchIndex.entriesById[id]
        }.take(5)
    }

    var pickerMode by remember { mutableStateOf(DestinationPickerMode.SEARCH) }
    var browsingParentId by remember { mutableStateOf<String?>(null) }
    var searchResults by remember(searchIndex, excludedIds) {
        mutableStateOf(searchIndex.search("", excludedIds))
    }
    var activeDebouncedQuery by remember { mutableStateOf("") }

    var hasPicked by remember { mutableStateOf(false) }
    var selectedTargetId by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = { if (!isExecutingMove) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                val label = when (request) {
                    is MoveSelectionRequest.MoveDecks -> "Move ${request.itemCount} Deck(s)"
                    is MoveSelectionRequest.MoveCards -> "Move ${request.itemCount} Flashcard(s)"
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = pickerMode == DestinationPickerMode.SEARCH,
                        onClick = { pickerMode = DestinationPickerMode.SEARCH },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = {}
                    ) { Text("Search") }
                    SegmentedButton(
                        selected = pickerMode == DestinationPickerMode.BROWSE_FOLDERS,
                        onClick = { pickerMode = DestinationPickerMode.BROWSE_FOLDERS },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = {}
                    ) { Text("Folders") }
                }
            }

            if (pickerMode == DestinationPickerMode.SEARCH) {
                IsolatedDestinationSearchInput(
                    searchIndex = searchIndex,
                    excludedIds = excludedIds,
                    onResultsReady = { query, results ->
                        activeDebouncedQuery = query
                        searchResults = results
                    }
                )
            } else {
                val currentFolder = browsingParentId?.let { searchIndex.entriesById[it] }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (browsingParentId != null) {
                        IconButton(
                            onClick = { browsingParentId = currentFolder?.parentDeckId }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Up one folder")
                        }
                    }
                    Text(
                        text = currentFolder?.path ?: "All Top-Level Folders",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 340.dp)
            ) {
                if (pickerMode == DestinationPickerMode.SEARCH) {
                    if (activeDebouncedQuery.isEmpty() && recentEntries.isNotEmpty()) {
                        item(key = "__recent_header__") {
                            Text(
                                "Recently Used",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        items(recentEntries, key = { "recent_${it.id}" }) { entry ->
                            DestinationRow(
                                title = entry.title,
                                subtitle = entry.path,
                                selected = hasPicked && selectedTargetId == entry.id,
                                onSelect = {
                                    selectedTargetId = entry.id
                                    hasPicked = true
                                }
                            )
                        }
                        item(key = "__all_header__") {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                "All Destinations",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                    }

                    if (allowTopLevelHome && (activeDebouncedQuery.isEmpty() || "top-level home".contains(activeDebouncedQuery))) {
                        item(key = "__top_level_home__") {
                            DestinationRow(
                                title = "Top-level (Home)",
                                subtitle = null,
                                selected = hasPicked && selectedTargetId == null,
                                onSelect = {
                                    selectedTargetId = null
                                    hasPicked = true
                                }
                            )
                        }
                    }

                    items(searchResults, key = { it.id }) { entry ->
                        DestinationRow(
                            title = entry.title,
                            subtitle = if (entry.path != entry.title) entry.path else null,
                            selected = hasPicked && selectedTargetId == entry.id,
                            onSelect = {
                                selectedTargetId = entry.id
                                hasPicked = true
                            }
                        )
                    }
                } else {
                    if (allowTopLevelHome && browsingParentId == null) {
                        item(key = "__browse_home__") {
                            DestinationRow(
                                title = "Top-level (Home)",
                                subtitle = null,
                                selected = hasPicked && selectedTargetId == null,
                                onSelect = {
                                    selectedTargetId = null
                                    hasPicked = true
                                }
                            )
                        }
                    }
                    val folderChildren = remember(browsingParentId, searchIndex, excludedIds) {
                        searchIndex.childrenByParent[browsingParentId].orEmpty()
                            .filter { it.id !in excludedIds }
                    }
                    items(folderChildren, key = { "folder_${it.id}" }) { entry ->
                        DestinationRow(
                            title = entry.title,
                            subtitle = null,
                            selected = hasPicked && selectedTargetId == entry.id,
                            onSelect = {
                                selectedTargetId = entry.id
                                hasPicked = true
                            },
                            onOpenFolder = if (entry.hasChildren) {
                                { browsingParentId = entry.id }
                            } else null
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    enabled = !isExecutingMove,
                    onClick = onDismiss
                ) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = hasPicked && !isExecutingMove,
                    onClick = {
                        when (request) {
                            is MoveSelectionRequest.MoveDecks -> {
                                onConfirmMoveDecks(request.deckIds.toList(), selectedTargetId)
                            }
                            is MoveSelectionRequest.MoveCards -> {
                                val target = selectedTargetId ?: return@Button
                                onConfirmMoveCards(request.cardIds.toList(), target)
                            }
                        }
                    }
                ) {
                    Text(if (isExecutingMove) "Moving..." else "Move Here")
                }
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun IsolatedDestinationSearchInput(
    searchIndex: DestinationSearchIndex,
    excludedIds: Set<String>,
    onResultsReady: (debouncedLowerQuery: String, results: List<DestinationIndexEntry>) -> Unit
) {
    var queryText by remember { mutableStateOf("") }

    LaunchedEffect(searchIndex, excludedIds) {
        snapshotFlow { queryText }
            .debounce(120L)
            .distinctUntilChanged()
            .collectLatest { raw ->
                val trimmed = raw.trim()
                val matches = withContext(Dispatchers.Default) {
                    searchIndex.search(trimmed, excludedIds)
                }
                onResultsReady(trimmed.lowercase(), matches)
            }
    }

    OutlinedTextField(
        value = queryText,
        onValueChange = { queryText = it },
        label = { Text("Search destination folder or deck") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (queryText.isNotEmpty()) {
                IconButton(onClick = { queryText = "" }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun DestinationRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onSelect: () -> Unit,
    onOpenFolder: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 4.dp)
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onOpenFolder != null) {
            IconButton(onClick = onOpenFolder) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Open subdecks"
                )
            }
        }
    }
}
