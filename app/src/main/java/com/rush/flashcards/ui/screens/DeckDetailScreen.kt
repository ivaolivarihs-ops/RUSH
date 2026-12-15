package com.rush.flashcards.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.StudyCardFilter
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.domain.McqMetadata
import com.rush.flashcards.ui.components.CardEditorDialog
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.ui.components.DifficultyIndicatorBar
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import com.rush.flashcards.ui.components.RushIcons
import java.io.File

private val RushNonVioletIconColor = Color(0xFFD6A441)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeckDetailScreen(
    deck: DeckEntity?,
    subdecks: List<DeckWithStats>,
    cards: List<CardEntity>,
    allDecks: List<DeckWithStats>,
    modeStats: com.rush.flashcards.domain.DeckModeStats = com.rush.flashcards.domain.DeckModeStats(),
    totalCardCount: Int = cards.size,
    isInitialLoadingCards: Boolean = false,
    isLoadingMoreCards: Boolean = false,
    hasMoreCards: Boolean = false,
    onLoadMoreCards: () -> Unit = {},
    onLoadAllCardIds: (suspend () -> List<String>)? = null,
    categories: List<CategoryEntity>,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    onNavigateHome: () -> Unit,
    onStudyRecall: (StudyCardFilter?) -> Unit,
    onStudyCram: (Set<CramDifficulty>, StudyCardFilter?) -> Unit,
    onOpenSubdeck: (String) -> Unit,
    onStudySubdeck: (String) -> Unit,
    onCreateSubdeck: (title: String, description: String) -> Unit,
    onMoveSubdeck: (subdeckId: String, newParentId: String?) -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    onAddCardWithImages: (String, String, String, List<Uri>, List<Uri>, CardType?, Boolean, McqMetadata?) -> Unit,
    onAutoSaveCard: (CardEntity, String, String, String, String, Boolean, CardType?, Boolean?, McqMetadata?) -> Unit,
    onAttachImageToCard: (String, CardSide, Uri) -> Unit,
    onRemoveCardImage: (CardImageEntity) -> Unit,
    onDuplicateCard: (CardEntity) -> Unit,
    onDeleteCard: (String) -> Unit,
    onRenameDeck: (String, String) -> Unit,
    onAssignCategory: (String?) -> Unit,
    onCreateCategory: (String) -> Unit = {},
    onExportDeckFormat: (ExportFormat, String, Boolean) -> Unit,
    onDeleteDeck: (String, Boolean) -> Unit,
    onReorderSubdecks: (List<String>) -> Unit = {},
    onSwapCardImages: (String) -> Unit = {},
    onBulkSwapCards: (List<String>) -> Unit = {},
    onBulkSwapDeckTree: (String) -> Unit = {},
    onMoveDecksBatch: (List<String>, String?) -> Unit = { ids, dest -> ids.forEach { onMoveSubdeck(it, dest) } },
    onDeleteDecksBatch: (List<String>) -> Unit = { ids -> ids.forEach { id -> onDeleteDeck(id, id == deck?.id) } },
    onMoveCardsBatch: (List<String>, String) -> Unit = { _, _ -> },
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null,
    onStartMoveCards: ((Set<String>, String) -> Unit)? = null,
    onOpenMoveDecksPicker: ((Set<String>) -> Unit)? = null,
    onOpenMoveCardsPicker: ((Set<String>, String) -> Unit)? = null,
    onDeleteCardsBatch: (List<String>) -> Unit = { ids -> ids.forEach { onDeleteCard(it) } }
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
    var showCategoryDialog by remember { mutableStateOf(false) }
    var pendingApkgExportFileName by remember { mutableStateOf<String?>(null) }
    var showDeckMenu by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var selectedStudyMode by remember(deck.id) { mutableStateOf<StudyMode?>(null) }
    var selectedCardFilter by remember(deck.id) { mutableStateOf<StudyCardFilter?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedCardIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedSubdeckIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(isMoveModeActive) {
        if (isMoveModeActive) {
            selectedSubdeckIds = emptySet()
            selectedCardIds = emptySet()
            isSelectionMode = false
        }
    }
    val isSubdeckSelectionMode = !isMoveModeActive && selectedSubdeckIds.isNotEmpty()
    var showBulkSubdeckMoveDialog by remember { mutableStateOf(false) }
    var showBulkSubdeckDeleteDialog by remember { mutableStateOf(false) }
    var showBulkCardMoveDialog by remember { mutableStateOf(false) }
    var showBulkCardDeleteDialog by remember { mutableStateOf(false) }
    var pendingBulkSwapIds by remember { mutableStateOf<List<String>?>(null) }
    var showTreeSwapConfirm by remember { mutableStateOf(false) }
    var localSubdecks by remember(subdecks) { mutableStateOf(subdecks) }
    var draggingSubdeckId by remember { mutableStateOf<String?>(null) }
    var subdeckDragY by remember { mutableFloatStateOf(0f) }

    val allDeckEntities = remember(allDecks) { allDecks.map { it.deck } }
    val breadcrumbs = remember(deck.id, allDeckEntities) {
        DeckOrganizer.buildBreadcrumbs(deck.id, allDeckEntities)
    }

    val currentCategoryName = remember(deck.categoryId, categories) {
        categories.firstOrNull { it.id == deck.categoryId }?.name ?: "No category"
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(listState, cards.size, hasMoreCards, isLoadingMoreCards) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to layoutInfo.totalItemsCount
        }.collect { (lastVisible, totalItems) ->
            if (hasMoreCards && !isLoadingMoreCards && totalItems > 0 && lastVisible >= totalItems - 12) {
                onLoadMoreCards()
            }
        }
    }

    Scaffold(
        floatingActionButton = {
            if (!isMoveModeActive) {
                if (deck.isMainDeck) {
                    FloatingActionButton(onClick = { showNewSubdeckDialog = true }) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = "New Subdeck")
                    }
                } else {
                    FloatingActionButton(onClick = { showNewCardEditor = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add Flashcard")
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!isMoveModeActive && (isSubdeckSelectionMode || (isSelectionMode && selectedCardIds.isNotEmpty()))) {
                val activeCount = if (isSubdeckSelectionMode) selectedSubdeckIds.size else selectedCardIds.size
                Surface(
                    tonalElevation = 3.dp,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                selectedSubdeckIds = emptySet()
                                selectedCardIds = emptySet()
                                isSelectionMode = false
                            }) {
                                Icon(Icons.Filled.Close, contentDescription = "Cancel Selection")
                            }
                            Text(
                                "$activeCount selected",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                if (isSubdeckSelectionMode) {
                                    val chosen = selectedSubdeckIds
                                    selectedSubdeckIds = emptySet()
                                    val deckMoveHandler = onStartMoveDecks ?: onOpenMoveDecksPicker
                                    if (deckMoveHandler != null) deckMoveHandler(chosen)
                                    else showBulkSubdeckMoveDialog = true
                                } else {
                                    val chosen = selectedCardIds
                                    selectedCardIds = emptySet()
                                    isSelectionMode = false
                                    val cardMoveHandler = onStartMoveCards ?: onOpenMoveCardsPicker
                                    if (cardMoveHandler != null) cardMoveHandler(chosen, deck.id)
                                    else showBulkCardMoveDialog = true
                                }
                            }) {
                                Icon(Icons.Filled.DriveFileMove, contentDescription = "Move Selected")
                            }
                            IconButton(onClick = {
                                if (isSubdeckSelectionMode) showBulkSubdeckDeleteDialog = true
                                else showBulkCardDeleteDialog = true
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    TextButton(
                        onClick = onNavigateHome,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("Home", style = MaterialTheme.typography.labelMedium)
                    }
                    breadcrumbs.forEachIndexed { idx, crumb ->
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val isCurrent = idx == breadcrumbs.lastIndex
                        TextButton(
                            onClick = { if (!isCurrent) onOpenSubdeck(crumb.id) },
                            enabled = !isCurrent,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                crumb.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Filled.Folder,
                                    contentDescription = null,
                                    tint = RushNonVioletIconColor,
                                    modifier = Modifier.size(26.dp)
                                )
                                Column {
                                    Text(
                                        deck.title,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val cardBreakdownText = if (modeStats.hasMcq) {
                                        "${modeStats.flashcardCount} flashcards • ${modeStats.mcqCount} MCQ"
                                    } else {
                                        "${modeStats.totalCards} flashcards"
                                    }
                                    Text(
                                        "${modeStats.childDeckCount} subdecks • $cardBreakdownText",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onToggleDeckFavorite(deck.id, deck.isFavorite) }) {
                                    Icon(
                                        imageVector = if (deck.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                        contentDescription = "Favorite Deck",
                                        tint = if (deck.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Box {
                                    IconButton(onClick = { showDeckMenu = true }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "Deck Menu")
                                    }
                                    DropdownMenu(expanded = showDeckMenu, onDismissRequest = { showDeckMenu = false }) {
                                        DropdownMenuItem(
                                            text = { Text("Add Subdeck") },
                                            onClick = {
                                                showDeckMenu = false
                                                showNewSubdeckDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Edit / Rename") },
                                            onClick = {
                                                showDeckMenu = false
                                                renamingDeckTarget = deck.id to deck.title
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Move Deck") },
                                            onClick = {
                                                showDeckMenu = false
                                                val deckMoveHandler = onStartMoveDecks ?: onOpenMoveDecksPicker
                                                if (deckMoveHandler != null) {
                                                    deckMoveHandler(setOf(deck.id))
                                                    val parentId = deck.parentDeckId
                                                    if (parentId != null) onOpenSubdeck(parentId) else onNavigateHome()
                                                } else {
                                                    movingSubdeckId = deck.id
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Categorize") },
                                            onClick = {
                                                showDeckMenu = false
                                                showCategoryDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Swap Front & Back (${modeStats.totalCards})") },
                                            enabled = modeStats.totalCards > 0,
                                            onClick = {
                                                showDeckMenu = false
                                                showTreeSwapConfirm = true
                                            }
                                        )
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
                                                deletingDeckTarget = Triple(deck.id, deck.title, modeStats.childDeckCount > 0 || deck.isMainDeck)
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
                                                    val fileName = if (fmt == ExportFormat.APKG) {
                                                        GoogleDriveBackupCoordinator.buildStandardBackupFilename(System.currentTimeMillis())
                                                    } else {
                                                        "$safeName.${fmt.extension}"
                                                    }
                                                    if (fmt == ExportFormat.APKG) {
                                                        pendingApkgExportFileName = fileName
                                                    } else {
                                                        onExportDeckFormat(fmt, fileName, true)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (deck.description.isNotBlank()) {
                            Text(deck.description, style = MaterialTheme.typography.bodyMedium)
                        }

                        if (!deck.isMainDeck || modeStats.totalCards > 0) {
                            // Step 1: Show Flashcards and Multiple Choice (MCQ) buttons first
                            StudyFormatSelector(
                                modeStats = modeStats,
                                selectedFormat = selectedCardFilter,
                                onSelectFormat = { chosenFormat ->
                                    if (selectedCardFilter != chosenFormat) {
                                        selectedCardFilter = chosenFormat
                                        selectedStudyMode = null
                                    }
                                }
                            )

                            // Step 2: After selecting either format, display Recall and Cram mode options
                            selectedCardFilter?.let { activeFilter ->
                                val filteredTotal = modeStats.totalCardsFor(activeFilter)
                                val filteredDue = modeStats.dueCardsFor(activeFilter)
                                val filteredNew = modeStats.newCardsFor(activeFilter)
                                val filteredEasy = modeStats.easyCountFor(activeFilter)
                                val filteredModerate = modeStats.moderateCountFor(activeFilter)
                                val filteredDifficult = modeStats.difficultCountFor(activeFilter)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val recallSelected = selectedStudyMode == StudyMode.RECALL
                                    val cramSelected = selectedStudyMode == StudyMode.CRAM

                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (recallSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                                        border = if (recallSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(enabled = filteredTotal > 0) {
                                                selectedStudyMode = if (recallSelected) null else StudyMode.RECALL
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)
                                        ) {
                                            val textTint = if (recallSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                                            Icon(
                                                RushIcons.Recall,
                                                contentDescription = null,
                                                tint = if (recallSelected) textTint else RushNonVioletIconColor,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("RECALL", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = textTint)
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (cramSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.secondaryContainer,
                                        border = if (cramSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.secondary) else null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(enabled = filteredTotal > 0) {
                                                selectedStudyMode = if (cramSelected) null else StudyMode.CRAM
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)
                                        ) {
                                            val textTint = if (cramSelected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSecondaryContainer
                                            Icon(
                                                RushIcons.Cram,
                                                contentDescription = null,
                                                tint = if (cramSelected) textTint else RushNonVioletIconColor,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("CRAM", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = textTint)
                                        }
                                    }
                                }

                                if (filteredTotal == 0) {
                                    Text(
                                        text = if (activeFilter == StudyCardFilter.MCQ) {
                                            "No Multiple Choice cards in this deck yet."
                                        } else {
                                            "No Flashcards in this deck yet."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (selectedStudyMode == StudyMode.RECALL && filteredTotal > 0) {
                                    val scheduledLaterCount = (filteredTotal - filteredDue - filteredNew).coerceAtLeast(0)
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            StudyCategoryPill(label = "Due ($filteredDue)", color = CramColors.Difficult, modifier = Modifier.weight(1f))
                                            StudyCategoryPill(label = "New ($filteredNew)", color = Color(0xFF1E88E5), modifier = Modifier.weight(1f))
                                            StudyCategoryPill(label = "Scheduled ($scheduledLaterCount)", color = CramColors.Easy, modifier = Modifier.weight(1f))
                                        }
                                        Button(
                                            onClick = { onStudyRecall(activeFilter) },
                                            enabled = filteredTotal > 0,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            val startLabel = when (activeFilter) {
                                                StudyCardFilter.FLASHCARDS -> "START FLASHCARDS RECALL"
                                                StudyCardFilter.MCQ -> "START MULTIPLE CHOICE RECALL"
                                            }
                                            Text(startLabel, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                if (selectedStudyMode == StudyMode.CRAM && filteredTotal > 0) {
                                    var selectedCramDifficulties by remember(deck.id) { mutableStateOf<Set<CramDifficulty>>(emptySet()) }
                                    LaunchedEffect(activeFilter, filteredEasy, filteredModerate, filteredDifficult) {
                                        selectedCramDifficulties = selectedCramDifficulties.filter { diff ->
                                            when (diff) {
                                                CramDifficulty.EASY -> filteredEasy > 0
                                                CramDifficulty.MODERATE -> filteredModerate > 0
                                                CramDifficulty.DIFFICULT -> filteredDifficult > 0
                                                CramDifficulty.NONE -> false
                                            }
                                        }.toSet()
                                    }
                                    val isAllSelected = selectedCramDifficulties.isEmpty()
                                    val matchingCramCount = if (isAllSelected) {
                                        filteredTotal
                                    } else {
                                        (if (CramDifficulty.EASY in selectedCramDifficulties) filteredEasy else 0) +
                                            (if (CramDifficulty.MODERATE in selectedCramDifficulties) filteredModerate else 0) +
                                            (if (CramDifficulty.DIFFICULT in selectedCramDifficulties) filteredDifficult else 0)
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "Select difficulty:",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            CramSelectableOption(
                                                label = "Easy ($filteredEasy)",
                                                color = CramColors.Easy,
                                                selected = CramDifficulty.EASY in selectedCramDifficulties,
                                                enabled = filteredEasy > 0,
                                                onClick = {
                                                    selectedCramDifficulties = if (CramDifficulty.EASY in selectedCramDifficulties) {
                                                        selectedCramDifficulties - CramDifficulty.EASY
                                                    } else {
                                                        selectedCramDifficulties + CramDifficulty.EASY
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                            CramSelectableOption(
                                                label = "Moderate ($filteredModerate)",
                                                color = CramColors.Moderate,
                                                selected = CramDifficulty.MODERATE in selectedCramDifficulties,
                                                enabled = filteredModerate > 0,
                                                onClick = {
                                                    selectedCramDifficulties = if (CramDifficulty.MODERATE in selectedCramDifficulties) {
                                                        selectedCramDifficulties - CramDifficulty.MODERATE
                                                    } else {
                                                        selectedCramDifficulties + CramDifficulty.MODERATE
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            CramSelectableOption(
                                                label = "Difficult ($filteredDifficult)",
                                                color = CramColors.Difficult,
                                                selected = CramDifficulty.DIFFICULT in selectedCramDifficulties,
                                                enabled = filteredDifficult > 0,
                                                onClick = {
                                                    selectedCramDifficulties = if (CramDifficulty.DIFFICULT in selectedCramDifficulties) {
                                                        selectedCramDifficulties - CramDifficulty.DIFFICULT
                                                    } else {
                                                        selectedCramDifficulties + CramDifficulty.DIFFICULT
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                            CramSelectableOption(
                                                label = "ALL ($filteredTotal)",
                                                color = MaterialTheme.colorScheme.secondary,
                                                selected = isAllSelected,
                                                enabled = filteredTotal > 0,
                                                onClick = { selectedCramDifficulties = emptySet() },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Button(
                                            onClick = { onStudyCram(selectedCramDifficulties, activeFilter) },
                                            enabled = matchingCramCount > 0,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            val cramLabel = when (activeFilter) {
                                                StudyCardFilter.FLASHCARDS -> "START FLASHCARDS CRAM"
                                                StudyCardFilter.MCQ -> "START MULTIPLE CHOICE CRAM"
                                            }
                                            Text(cramLabel, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // Compact searchable category selector button
                        AssistChip(
                            onClick = { showCategoryDialog = true },
                            leadingIcon = { Icon(Icons.Filled.Category, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Category: $currentCategoryName") }
                        )
                    }
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Subdecks (${subdecks.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = { showNewSubdeckDialog = true }) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New Subdeck")
                    }
                }
            }

            if (subdecks.isEmpty() && deck.isMainDeck) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "No subdecks in ${deck.title} yet",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            } else if (localSubdecks.isNotEmpty()) {
                items(localSubdecks, key = { it.deck.id }) { sub ->
                    val enrichedSub = sub
                    val isDraggingSub = draggingSubdeckId == sub.deck.id
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDraggingSub) 10f else 0f)
                            .graphicsLayer {
                                if (isDraggingSub) {
                                    translationY = subdeckDragY
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                }
                            }
                            .then(
                                if (isDraggingSub) {
                                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)
                                } else Modifier
                            )
                            .pointerInput(sub.deck.id, localSubdecks.size, isSubdeckSelectionMode, isMoveModeActive) {
                                if (isSubdeckSelectionMode || isMoveModeActive) return@pointerInput
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingSubdeckId = sub.deck.id
                                        subdeckDragY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        subdeckDragY += dragAmount.y
                                        val step = when {
                                            subdeckDragY > 110f -> 1
                                            subdeckDragY < -110f -> -1
                                            else -> 0
                                        }
                                        val curIdx = localSubdecks.indexOfFirst { it.deck.id == sub.deck.id }
                                        if (curIdx >= 0 && step != 0) {
                                            val targetIdx = (curIdx + step).coerceIn(0, localSubdecks.lastIndex)
                                            if (targetIdx != curIdx) {
                                                val mutable = localSubdecks.toMutableList()
                                                val moved = mutable.removeAt(curIdx)
                                                mutable.add(targetIdx, moved)
                                                localSubdecks = mutable
                                                subdeckDragY = 0f
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        draggingSubdeckId = null
                                        subdeckDragY = 0f
                                        onReorderSubdecks(localSubdecks.map { it.deck.id })
                                    },
                                    onDragCancel = {
                                        draggingSubdeckId = null
                                        subdeckDragY = 0f
                                        localSubdecks = subdecks
                                    }
                                )
                            }
                    ) {
                        val isSubSelected = sub.deck.id in selectedSubdeckIds
                        val isSubBlocked = isMoveModeActive && sub.deck.id in blockedDeckIds
                        val deckMoveHandler = onStartMoveDecks ?: onOpenMoveDecksPicker
                        DeckCard(
                            item = enrichedSub,
                            onOpenDeck = {
                                if (isSubdeckSelectionMode) {
                                    selectedSubdeckIds = if (isSubSelected) selectedSubdeckIds - sub.deck.id else selectedSubdeckIds + sub.deck.id
                                } else {
                                    onOpenSubdeck(sub.deck.id)
                                }
                            },
                            onStudyDeck = { onStudySubdeck(sub.deck.id) },
                            onToggleFavorite = { onToggleDeckFavorite(sub.deck.id, sub.deck.isFavorite) },
                            onEditDeck = if (isMoveModeActive) null else { { renamingDeckTarget = sub.deck.id to sub.deck.title } },
                            onMoveDeck = if (!isMoveModeActive) {
                                {
                                    if (deckMoveHandler != null) deckMoveHandler(setOf(sub.deck.id))
                                    else movingSubdeckId = sub.deck.id
                                }
                            } else null,
                            onDeleteDeck = if (isMoveModeActive) null else { { deletingDeckTarget = Triple(sub.deck.id, sub.deck.title, sub.subdeckCount > 0) } },
                            isSelectionMode = isSubdeckSelectionMode,
                            isSelected = isSubSelected,
                            isMoveBlocked = isSubBlocked,
                            onLongPress = if (isMoveModeActive) null else {
                                { selectedSubdeckIds = if (isSubSelected) selectedSubdeckIds - sub.deck.id else selectedSubdeckIds + sub.deck.id }
                            }
                        )
                    }
                }
            }

            if (!deck.isMainDeck) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Flashcards ($totalCardCount)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (totalCardCount > 0 || cards.isNotEmpty()) {
                                TextButton(onClick = {
                                    isSelectionMode = !isSelectionMode
                                    if (!isSelectionMode) selectedCardIds = emptySet()
                                }) {
                                    Text(if (isSelectionMode) "Done" else "Select")
                                }
                            }
                            TextButton(onClick = { showNewCardEditor = true }) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add Card")
                            }
                        }
                    }
                }

                if (isInitialLoadingCards && cards.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (cards.isEmpty()) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    "No flashcards in ${deck.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                } else {
                    if (isSelectionMode) {
                        item {
                            Surface(
                                tonalElevation = 2.dp,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    val targetTotal = maxOf(totalCardCount, cards.size)
                                    val allSel = selectedCardIds.size >= targetTotal && targetTotal > 0
                                    TextButton(onClick = {
                                        if (allSel) {
                                            selectedCardIds = emptySet()
                                        } else if (onLoadAllCardIds != null && totalCardCount > cards.size) {
                                            coroutineScope.launch {
                                                selectedCardIds = onLoadAllCardIds().toSet()
                                            }
                                        } else {
                                            selectedCardIds = cards.map { it.id }.toSet()
                                        }
                                    }) {
                                        Text(if (allSel) "Clear" else "Select All")
                                    }
                                    FilledTonalButton(
                                        onClick = { pendingBulkSwapIds = selectedCardIds.toList() },
                                        enabled = selectedCardIds.isNotEmpty()
                                    ) {
                                        Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Swap (${selectedCardIds.size})")
                                    }
                                }
                            }
                        }
                    }
                    items(cards, key = { it.id }) { card ->
                        val imgs = imagesByCard[card.id].orEmpty()
                        val frontFiles = remember(card.id, imgs) {
                            imgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
                        }
                        val backFiles = remember(card.id, imgs) {
                            imgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }
                        }
                        val isSelected = card.id in selectedCardIds

                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isSelected) {
                                        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                                    } else Modifier
                                )
                                .combinedClickable(
                                    enabled = !isMoveModeActive,
                                    onClick = {
                                        if (isSelectionMode) {
                                            selectedCardIds = if (isSelected) selectedCardIds - card.id else selectedCardIds + card.id
                                        } else {
                                            editingCard = card
                                        }
                                    },
                                    onLongClick = if (isMoveModeActive) null else {
                                        {
                                            isSelectionMode = true
                                            selectedCardIds = if (isSelected) selectedCardIds - card.id else selectedCardIds + card.id
                                        }
                                    }
                                )
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
