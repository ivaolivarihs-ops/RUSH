package com.rush.flashcards.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.components.CardEditorDialog
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.ui.components.DifficultyIndicatorBar
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import java.io.File

@Composable
fun DeckDetailScreen(
    deck: DeckEntity?,
    subdecks: List<DeckWithStats>,
    cards: List<CardEntity>,
    allDecks: List<DeckWithStats>,
    allCards: List<CardEntity>,
    categories: List<CategoryEntity>,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    onNavigateHome: () -> Unit,
    onStudyRecall: () -> Unit,
    onStudyCram: (CramDifficulty?) -> Unit,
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
    onDeleteDeck: (String, Boolean) -> Unit,
    onReorderSubdecks: (List<String>) -> Unit = {},
    onSwapCardImages: (String) -> Unit = {},
    onBulkSwapCards: (List<String>) -> Unit = {},
    onBulkSwapDeckTree: (String) -> Unit = {}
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
    var selectedStudyMode by remember { mutableStateOf<StudyMode?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedCardIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingBulkSwapIds by remember { mutableStateOf<List<String>?>(null) }
    var showTreeSwapConfirm by remember { mutableStateOf(false) }
    var localSubdecks by remember(subdecks) { mutableStateOf(subdecks) }
    var draggingSubdeckId by remember { mutableStateOf<String?>(null) }
    var subdeckDragY by remember { mutableFloatStateOf(0f) }

    val allDeckEntities = remember(allDecks) { allDecks.map { it.deck } }
    val breadcrumbs = remember(deck.id, allDeckEntities) {
        DeckOrganizer.buildBreadcrumbs(deck.id, allDeckEntities)
    }
    val modeStats = remember(deck.id, allDeckEntities, allCards) {
        DeckOrganizer.computeDeckModeStats(deck.id, allDeckEntities, allCards)
    }

    Scaffold(
        floatingActionButton = {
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
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            // Breadcrumb Navigation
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

            // Deck Header + Study Modes Container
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
                                    tint = Color(0xFFD6A441),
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
                                    Text(
                                        "${modeStats.childDeckCount} subdecks • ${modeStats.totalCards} flashcards",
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
                                            movingSubdeckId = deck.id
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
                                                onExportDeckFormat(fmt, "$safeName.${fmt.extension}")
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

                        // Main Decks function exclusively as folders/organizers; users open a subdeck to study flashcards
                        if (deck.isMainDeck) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "Main Deck folder • Open a subdeck below to view and study its flashcards.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        } else {
                        // Study Modes: Minimal [ RECALL ] [ CRAM ] buttons; categories appear only when selected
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
                                    .clickable(enabled = modeStats.totalCards > 0) {
                                        selectedStudyMode = if (recallSelected) null else StudyMode.RECALL
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)
                                ) {
                                    val tint = if (recallSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                                    Icon(
                                        Icons.Filled.Psychology,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "RECALL",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = tint
                                    )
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
                                    .clickable(enabled = modeStats.totalCards > 0) {
                                        selectedStudyMode = if (cramSelected) null else StudyMode.CRAM
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)
                                ) {
                                    val tint = if (cramSelected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSecondaryContainer
                                    Icon(
                                        Icons.Filled.Bolt,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "CRAM",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = tint
                                    )
                                }
                            }
                        }

                        if (selectedStudyMode == StudyMode.RECALL && modeStats.totalCards > 0) {
                            val scheduledLaterCount = (modeStats.totalCards - modeStats.dueCards - modeStats.newCards).coerceAtLeast(0)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    StudyCategoryPill(
                                        label = "Due (${modeStats.dueCards})",
                                        color = CramColors.Difficult,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StudyCategoryPill(
                                        label = "New (${modeStats.newCards})",
                                        color = Color(0xFF1E88E5),
                                        modifier = Modifier.weight(1f)
                                    )
                                    StudyCategoryPill(
                                        label = "Scheduled ($scheduledLaterCount)",
                                        color = CramColors.Easy,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Button(
                                    onClick = onStudyRecall,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Start RECALL (${modeStats.dueCards + modeStats.newCards} due/new)")
                                }
                            }
                        }

                        if (selectedStudyMode == StudyMode.CRAM && modeStats.totalCards > 0) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    CramCategoryButton(
                                        label = "Difficult (${modeStats.difficultCount})",
                                        color = CramColors.Difficult,
                                        enabled = modeStats.difficultCount > 0,
                                        onClick = { onStudyCram(CramDifficulty.DIFFICULT) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CramCategoryButton(
                                        label = "Moderate (${modeStats.moderateCount})",
                                        color = CramColors.Moderate,
                                        enabled = modeStats.moderateCount > 0,
                                        onClick = { onStudyCram(CramDifficulty.MODERATE) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    CramCategoryButton(
                                        label = "Easy (${modeStats.easyCount})",
                                        color = CramColors.Easy,
                                        enabled = modeStats.easyCount > 0,
                                        onClick = { onStudyCram(CramDifficulty.EASY) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = { onStudyCram(null) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("All (${modeStats.totalCards})", maxLines = 1)
                                    }
                                }
                            }
                        }
                        } // end !deck.isMainDeck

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

            // Subdecks Section (unlimited nesting)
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
                            Text(
                                "Tap New Subdeck to create a subdeck. Flashcards are organized and studied inside subdecks.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (localSubdecks.isNotEmpty()) {
                items(localSubdecks, key = { it.deck.id }) { sub ->
                    val subStats = remember(sub.deck.id, allDeckEntities, allCards) {
                        DeckOrganizer.computeDeckModeStats(sub.deck.id, allDeckEntities, allCards)
                    }
                    val enrichedSub = sub.copy(
                        totalCards = subStats.totalCards,
                        subdeckCount = subStats.childDeckCount
                    )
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
                            .pointerInput(sub.deck.id, localSubdecks.size) {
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
                        DeckCard(
                            item = enrichedSub,
                            onOpenDeck = { onOpenSubdeck(sub.deck.id) },
                            onStudyDeck = { onStudySubdeck(sub.deck.id) },
                            onToggleFavorite = { onToggleDeckFavorite(sub.deck.id, sub.deck.isFavorite) },
                            onEditDeck = { renamingDeckTarget = sub.deck.id to sub.deck.title },
                            onMoveDeck = { movingSubdeckId = sub.deck.id },
                            onDeleteDeck = { deletingDeckTarget = Triple(sub.deck.id, sub.deck.title, subStats.childDeckCount > 0) }
                        )
                    }
                }
            }

            // Flashcards directly inside this deck level (only for Subdecks / standard decks, never Main Decks)
            if (!deck.isMainDeck) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Flashcards (${cards.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (cards.isNotEmpty()) {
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

            if (cards.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "No flashcards directly in ${deck.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "Tap + to add flashcards here, or organize them inside subdecks.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                val allSel = selectedCardIds.size == cards.size && cards.isNotEmpty()
                                TextButton(onClick = {
                                    selectedCardIds = if (allSel) emptySet() else cards.map { it.id }.toSet()
                                }) {
                                    Text(if (allSel) "Clear" else "Select All")
                                }
                                FilledTonalButton(
                                    onClick = { pendingBulkSwapIds = selectedCardIds.toList() },
                                    enabled = selectedCardIds.isNotEmpty()
                                ) {
                                    Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Swap Front/Back (${selectedCardIds.size})")
                                }
                            }
                        }
                    }
                }
                items(cards, key = { it.id }) { card ->
                    val imgs = imagesByCard[card.id].orEmpty()
                    val frontFiles = imgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
                    val backFiles = imgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }
                    val isSelected = card.id in selectedCardIds

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isSelectionMode) {
                                    selectedCardIds = if (isSelected) selectedCardIds - card.id else selectedCardIds + card.id
                                } else {
                                    editingCard = card
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DifficultyIndicatorBar(
                                difficulty = card.cramDifficulty,
                                interactive = false
                            )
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
            } // end if (!deck.isMainDeck)
        }
    }

    if (showNewCardEditor) {
        CardEditorDialog(
            existingCard = null,
            currentDeckId = deck.id,
            allDecks = allDecks,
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
                        label = { Text("Deck Name") },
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
            allDecks = allDecks,
            cardImages = imagesByCard[liveCard.id].orEmpty(),
            imageFileProvider = imageFileProvider,
            onSaveNew = { _, _, _, _, _ -> },
            onAutoSaveExisting = onAutoSaveCard,
            onAttachImageToExisting = onAttachImageToCard,
            onRemoveExistingImage = onRemoveCardImage,
            onSwapExistingImages = { onSwapCardImages(liveCard.id) },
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

    deletingDeckTarget?.let { (targetId, targetTitle, hasChildren) ->
        val message = if (hasChildren) {
            "Deleting '$targetTitle' will also move all nested subdecks and their flashcards to Trash."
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

    movingSubdeckId?.let { movingId ->
        val validTargets = allDeckEntities.filter { candidate ->
            !DeckOrganizer.wouldCreateCycle(movingId, candidate.id, allDeckEntities)
        }
        AlertDialog(
            onDismissRequest = { movingSubdeckId = null },
            title = { Text("Move Deck To") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    TextButton(onClick = { onMoveSubdeck(movingId, null); movingSubdeckId = null }) {
                        Text("Top-level (Home)")
                    }
                    validTargets.forEach { target ->
                        val path = DeckOrganizer.buildDeckPathLabel(target.id, allDeckEntities)
                        TextButton(onClick = { onMoveSubdeck(movingId, target.id); movingSubdeckId = null }) {
                            Text(path)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { movingSubdeckId = null }) { Text("Cancel") }
            }
        )
    }

    pendingBulkSwapIds?.let { targetIds ->
        AlertDialog(
            onDismissRequest = { pendingBulkSwapIds = null },
            title = { Text("Swap Front & Back?") },
            text = {
                Text(
                    "Swap front and back text (and attached images) for ${targetIds.size} selected flashcard(s)? " +
                        "Card IDs, FSRS scheduling, Cram progress, and review history will be preserved."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onBulkSwapCards(targetIds)
                        pendingBulkSwapIds = null
                        selectedCardIds = emptySet()
                        isSelectionMode = false
                    }
                ) { Text("Swap") }
            },
            dismissButton = {
                TextButton(onClick = { pendingBulkSwapIds = null }) { Text("Cancel") }
            }
        )
    }

    if (showTreeSwapConfirm) {
        val scopeLabel = if (deck.isMainDeck) "Main Deck '${deck.title}' and all its subdecks" else "Subdeck '${deck.title}'"
        AlertDialog(
            onDismissRequest = { showTreeSwapConfirm = false },
            title = { Text("Swap All Front & Back?") },
            text = {
                Text(
                    "Swap front and back text (and attached images) for all ${modeStats.totalCards} flashcard(s) in $scopeLabel? " +
                        "Card IDs, FSRS scheduling, Cram progress, and review history will be preserved."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onBulkSwapDeckTree(deck.id)
                        showTreeSwapConfirm = false
                    }
                ) { Text("Swap All") }
            },
            dismissButton = {
                TextButton(onClick = { showTreeSwapConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StudyCategoryPill(label: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            label,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun CramCategoryButton(
    label: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
