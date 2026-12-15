package com.rush.flashcards.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rush.flashcards.RushApplication
import com.rush.flashcards.data.drive.DriveBackupFile
import com.rush.flashcards.data.drive.DriveBackupStatus
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.importer.*
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.data.repository.ApkgDuplicatePreview
import com.rush.flashcards.data.repository.ApkgDuplicateStrategy
import com.rush.flashcards.data.repository.ApkgImportSummary
import com.rush.flashcards.data.repository.GlobalSearchResults
import com.rush.flashcards.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate


data class QuizletBatchDraftItem(
    val id: String,
    val url: String,
    val setId: String?,
    val subdeckTitle: String,
    val isValid: Boolean,
    val isDuplicateInBatch: Boolean,
    val existingDeckTitle: String? = null,
    val selected: Boolean = true
)

enum class QuizletBatchItemStatus {
    SUCCESS,
    AUTH_REQUIRED,
    FAILED,
    SKIPPED_DUPLICATE
}

data class QuizletBatchItemResult(
    val url: String,
    val setId: String?,
    val subdeckTitle: String,
    val status: QuizletBatchItemStatus,
    val cardCount: Int = 0,
    val createdDeckId: String? = null,
    val message: String = ""
)

data class QuizletBulkImportState(
    val drafts: List<QuizletBatchDraftItem> = emptyList(),
    val destinationMainDeckId: String? = null,
    val isRunning: Boolean = false,
    val currentIndex: Int = 0,
    val totalToImport: Int = 0,
    val currentTitle: String = "",
    val results: List<QuizletBatchItemResult> = emptyList()
)

data class QuizletFolderSetDraft(
    val url: String,
    val setId: String,
    val title: String,
    val cardCount: Int? = null,
    val existingDeckTitle: String? = null,
    val selected: Boolean = true
)

data class QuizletFolderImportState(
    val folderUrl: String = "",
    val folderTitle: String = "",
    val sets: List<QuizletFolderSetDraft> = emptyList(),
    val createdMainDeckId: String? = null,
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val currentIndex: Int = 0,
    val totalToImport: Int = 0,
    val currentTitle: String = "",
    val results: List<QuizletBatchItemResult> = emptyList()
)

data class DeckCardsPagingState(
    val deckId: String,
    val cards: List<CardEntity> = emptyList(),
    val totalCount: Int = 0,
    val imagesByCard: Map<String, List<CardImageEntity>> = emptyMap(),
    val isInitialLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false
)

data class PendingApkgImport(
    val uri: Uri,
    val fileName: String,
    val preview: ApkgDuplicatePreview? = null,
    val isScanning: Boolean = false
)

class RushViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = (application as RushApplication).repository
    private val driveCoordinator = (application as RushApplication).driveBackupCoordinator
    val driveBackupStatus: StateFlow<DriveBackupStatus> = driveCoordinator.status
    private val quizletImporter = QuizletImporter()
    private val bulkImporter = BulkImporter()
    private val undoRedoManager = UndoRedoManager()

    val destinationSearchIndex: StateFlow<DestinationSearchIndex> = repo.observeDestinationSearchIndex()
        .stateIn(viewModelScope, SharingStarted.Eagerly, DestinationSearchIndex.EMPTY)

    private val _activeMoveSession = MutableStateFlow<InteractiveMoveSession?>(null)
    val activeMoveSession: StateFlow<InteractiveMoveSession?> = _activeMoveSession.asStateFlow()

    private val _isExecutingMove = MutableStateFlow(false)
    val isExecutingMove: StateFlow<Boolean> = _isExecutingMove.asStateFlow()

    val blockedDeckIdsInMove: StateFlow<Set<String>> =
        combine(activeMoveSession, destinationSearchIndex) { session, index ->
            InteractiveMoveValidator.computeBlockedDeckIds(session, index)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val currentMoveValidation: StateFlow<MoveDestinationValidation> =
        combine(activeMoveSession, destinationSearchIndex) { session, index ->
            if (session == null) {
                MoveDestinationValidation(canMoveHere = false)
            } else {
                InteractiveMoveValidator.validateMoveDestination(
                    session = session,
                    targetDeckId = session.currentBrowsingDeckId,
                    searchIndex = index
                )
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, MoveDestinationValidation(canMoveHere = false))

    val currentMoveLocationTitle: StateFlow<String> =
        combine(activeMoveSession, destinationSearchIndex) { session, index ->
            val browsingId = session?.currentBrowsingDeckId
            if (browsingId == null) {
                "Home"
            } else {
                index.entriesById[browsingId]?.title ?: "Selected Deck"
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, "Home")

    fun startMoveDecks(deckIds: Set<String>, initialBrowsingDeckId: String? = null) {
        if (deckIds.isEmpty()) return
        _activeMoveSession.value = InteractiveMoveSession(
            itemType = MoveItemType.DECKS,
            selectedIds = deckIds,
            sourceDeckId = initialBrowsingDeckId,
            currentBrowsingDeckId = initialBrowsingDeckId
        )
    }

    fun startMoveCards(
        cardIds: Set<String>,
        sourceDeckId: String? = null,
        initialBrowsingDeckId: String? = sourceDeckId
    ) {
        if (cardIds.isEmpty()) return
        _activeMoveSession.value = InteractiveMoveSession(
            itemType = MoveItemType.CARDS,
            selectedIds = cardIds,
            sourceDeckId = sourceDeckId,
            currentBrowsingDeckId = initialBrowsingDeckId
        )
    }

    fun updateMoveBrowsingLocation(deckId: String?) {
        val current = _activeMoveSession.value ?: return
        if (current.currentBrowsingDeckId != deckId) {
            _activeMoveSession.value = current.copy(currentBrowsingDeckId = deckId)
        }
    }

    fun cancelMoveSession() {
        if (!_isExecutingMove.value) {
            _activeMoveSession.value = null
        }
    }

    fun confirmMoveToCurrentLocation(onSuccess: (() -> Unit)? = null) {
        val session = _activeMoveSession.value ?: return
        if (_isExecutingMove.value) return
        val validation = InteractiveMoveValidator.validateMoveDestination(
            session = session,
            targetDeckId = session.currentBrowsingDeckId,
            searchIndex = destinationSearchIndex.value
        )
        if (!validation.canMoveHere) {
            _statusMessage.value = validation.reason ?: "Open a valid destination deck"
            return
        }
        viewModelScope.launch {
            _isExecutingMove.value = true
            try {
                when (session.itemType) {
                    MoveItemType.DECKS -> {
                        val capture = repo.moveDecksToParentUndoable(
                            deckIds = session.selectedIds.toList(),
                            newParentDeckId = session.currentBrowsingDeckId
                        )
                        val movedCount = capture.result
                        recordUndo(capture.action)
                        if (movedCount > 0) {
                            _statusMessage.value = "Moved $movedCount deck${if (movedCount == 1) "" else "s"}"
                        } else {
                            _statusMessage.value = "Cannot move a deck into itself or its subdeck"
                        }
                    }
                    MoveItemType.CARDS -> {
                        val targetDeckId = session.currentBrowsingDeckId ?: return@launch
                        val count = session.selectedIds.size
                        recordUndo(
                            repo.moveCardsToDeckUndoable(
                                cardIds = session.selectedIds.toList(),
                                targetDeckId = targetDeckId
                            )
                        )
                        _statusMessage.value = "Moved $count flashcard${if (count == 1) "" else "s"}"
                    }
                }
                _activeMoveSession.value = null
                onSuccess?.invoke()
            } finally {
                _isExecutingMove.value = false
            }
        }
    }

    val allDecks: StateFlow<List<DeckWithStats>> = repo.observeAllDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val totalCardCount: StateFlow<Int> = repo.observeTotalCardCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _analyticsDashboard = MutableStateFlow<StudyAnalyticsDashboard?>(null)
    val analyticsDashboard: StateFlow<StudyAnalyticsDashboard?> = _analyticsDashboard.asStateFlow()
    private var analyticsDirty: Boolean = true

    private val _selectedDeckAnalytics = MutableStateFlow<DeckDetailAnalytics?>(null)
    val selectedDeckAnalytics: StateFlow<DeckDetailAnalytics?> = _selectedDeckAnalytics.asStateFlow()

    val allCards: StateFlow<List<CardEntity>> = repo.observeAllCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val topLevelDecks: StateFlow<List<DeckWithStats>> = repo.observeTopLevelDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val favoriteDecks: StateFlow<List<DeckWithStats>> = repo.observeFavoriteDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recentlyStudied: StateFlow<List<DeckWithStats>> = repo.observeRecentlyStudied()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val categories: StateFlow<List<CategoryEntity>> = repo.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val allCardImages: StateFlow<Map<String, List<CardImageEntity>>> = repo.observeAllCardImages()
        .map { list -> list.groupBy { it.cardId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val recentHistory: StateFlow<List<ReviewHistoryItem>> = repo.observeRecentHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val allHistory: StateFlow<List<ReviewHistoryEntity>> = repo.observeAllHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recentlyAddedCards: StateFlow<List<CardEntity>> = repo.observeRecentlyAddedCards(200)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activityLogs: StateFlow<List<ActivityLogEntity>> = repo.observeActivityLogs(150)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val heatmapCounts: StateFlow<Map<LocalDate, Int>> = repo.observeHeatmapTimestamps()
        .map { timestamps -> DeckOrganizer.buildHeatmapCounts(timestamps) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val totalReviews: StateFlow<Int> = repo.observeTotalReviews()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val knownReviews: StateFlow<Int> = repo.observeKnownReviews()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val deletedDecks: StateFlow<List<DeckEntity>> = repo.observeDeletedDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deletedCards: StateFlow<List<CardEntity>> = repo.observeDeletedCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deletedCategories: StateFlow<List<CategoryEntity>> = repo.observeDeletedCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val themeMode: StateFlow<String> = repo.observeSettings()
        .map { list -> list.firstOrNull { it.key == "theme_mode" }?.value ?: "system" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "system")
    val textScale: StateFlow<Float> = repo.observeSettings()
        .map { list ->
            list.firstOrNull { it.key == "text_scale" }?.value?.toFloatOrNull()?.coerceIn(0.85f, 1.35f) ?: 1.0f
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1.0f)
    val timerEnabled: StateFlow<Boolean> = repo.observeSettings()
        .map { list -> list.firstOrNull { it.key == "timer_enabled" }?.value == "true" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val timerDurationSec: StateFlow<Int> = repo.observeSettings()
        .map { list -> list.firstOrNull { it.key == "timer_seconds" }?.value?.toIntOrNull()?.takeIf { it in listOf(10, 15, 20, 30, 40) } ?: 20 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 20)

    private val _schedulingSettings = MutableStateFlow(SchedulingSettings())
    val schedulingSettings: StateFlow<SchedulingSettings> = _schedulingSettings.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val deckCardsCache = object : LinkedHashMap<String, DeckCardsPagingState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DeckCardsPagingState>?): Boolean = size > 8
    }
    private val staleDeckIds = mutableSetOf<String>()
    private val _activeDeckCards = MutableStateFlow(DeckCardsPagingState(deckId = ""))
    val activeDeckCards: StateFlow<DeckCardsPagingState> = _activeDeckCards.asStateFlow()

    init {
        val prevMutated = repo.onDataMutated
        repo.onDataMutated = {
            analyticsDirty = true
            synchronized(deckCardsCache) {
                staleDeckIds.addAll(deckCardsCache.keys)
            }
            val activeId = _activeDeckCards.value.deckId
            if (activeId.isNotBlank()) {
                refreshActiveDeckCards(activeId)
            }
            prevMutated?.invoke()
        }
        viewModelScope.launch {
            driveCoordinator.events.collect { msg ->
                if (msg != null) {
                    _statusMessage.value = msg
                    driveCoordinator.clearEvent()
                }
            }
        }
    }
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow(GlobalSearchResults())
    val searchResults: StateFlow<GlobalSearchResults> = _searchResults.asStateFlow()
    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _quizletWebViewRequest = MutableStateFlow<ImportResult.RequiresWebView?>(null)
    val quizletWebViewRequest: StateFlow<ImportResult.RequiresWebView?> = _quizletWebViewRequest.asStateFlow()

    private val _quizletFolderWebViewRequest = MutableStateFlow<QuizletFolderResult.RequiresWebView?>(null)
    val quizletFolderWebViewRequest: StateFlow<QuizletFolderResult.RequiresWebView?> = _quizletFolderWebViewRequest.asStateFlow()

    private val _quizletFolderState = MutableStateFlow(QuizletFolderImportState())
    val quizletFolderState: StateFlow<QuizletFolderImportState> = _quizletFolderState.asStateFlow()

    private val _quizletBulkState = MutableStateFlow(QuizletBulkImportState())
    val quizletBulkState: StateFlow<QuizletBulkImportState> = _quizletBulkState.asStateFlow()
    private var quizletWebViewParentDeckId: String? = null

    private val _bulkRawText = MutableStateFlow("")
    val bulkRawText: StateFlow<String> = _bulkRawText.asStateFlow()
    private val _bulkFileName = MutableStateFlow<String?>(null)
    val bulkFileName: StateFlow<String?> = _bulkFileName.asStateFlow()
    private val _bulkParseResult = MutableStateFlow<BulkParseResult?>(null)
    val bulkParseResult: StateFlow<BulkParseResult?> = _bulkParseResult.asStateFlow()

    private val _pendingApkgImport = MutableStateFlow<PendingApkgImport?>(null)
    val pendingApkgImport: StateFlow<PendingApkgImport?> = _pendingApkgImport.asStateFlow()
    val pendingApkgFileName: StateFlow<String?> = _pendingApkgImport
        .map { it?.fileName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val _apkgImportSummary = MutableStateFlow<ApkgImportSummary?>(null)
    val apkgImportSummary: StateFlow<ApkgImportSummary?> = _apkgImportSummary.asStateFlow()

    fun clearStatusMessage() { _statusMessage.value = null }
    fun getImageFile(fileName: String): File? = repo.getImageFile(fileName)

    private fun syncUndoState() {
        _canUndo.value = undoRedoManager.canUndo
        _canRedo.value = undoRedoManager.canRedo
    }

    fun observeDeck(deckId: String): Flow<DeckEntity?> = repo.observeDeck(deckId)
    fun observeDeckModeStats(deckId: String): Flow<DeckModeStats> = repo.observeDeckModeStats(deckId)
    fun observeImagesByDeck(deckId: String): Flow<Map<String, List<CardImageEntity>>> = repo.observeImagesByDeck(deckId)
    suspend fun loadImagesForCards(cards: List<CardEntity>): Map<String, List<CardImageEntity>> =
        repo.getImagesForCardIds(cards.map { it.id })

    fun ensureDeckCardsLoaded(deckId: String, pageSize: Int = 60) {
        val cached = synchronized(deckCardsCache) {
            val isStale = deckId in staleDeckIds
            if (!isStale) deckCardsCache[deckId] else null
        }
        if (cached != null) {
            _activeDeckCards.value = cached
            return
        }
        if (_activeDeckCards.value.deckId == deckId && _activeDeckCards.value.isInitialLoading) return
        _activeDeckCards.value = DeckCardsPagingState(deckId = deckId, isInitialLoading = true)
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val total = repo.getDeckCardCountOnce(deckId)
                val firstPage = repo.getDeckCardsPage(deckId, limit = pageSize, offset = 0)
                val images = repo.getImagesForCardIds(firstPage.map { it.id })
                DeckCardsPagingState(
                    deckId = deckId,
                    cards = firstPage,
                    totalCount = total,
                    imagesByCard = images,
                    isInitialLoading = false,
                    isLoadingMore = false,
                    hasMore = firstPage.size < total
                )
            }
            synchronized(deckCardsCache) {
                staleDeckIds.remove(deckId)
                deckCardsCache[deckId] = loaded
            }
            if (_activeDeckCards.value.deckId == deckId) {
                _activeDeckCards.value = loaded
            }
        }
    }

    private fun refreshActiveDeckCards(deckId: String) {
        val currentCount = _activeDeckCards.value.takeIf { it.deckId == deckId }?.cards?.size ?: 60
        val limit = maxOf(60, currentCount)
        viewModelScope.launch {
            val refreshed = withContext(Dispatchers.IO) {
                val total = repo.getDeckCardCountOnce(deckId)
                val page = repo.getDeckCardsPage(deckId, limit = limit, offset = 0)
                val images = repo.getImagesForCardIds(page.map { it.id })
                DeckCardsPagingState(
                    deckId = deckId,
                    cards = page,
                    totalCount = total,
                    imagesByCard = images,
                    isInitialLoading = false,
                    isLoadingMore = false,
                    hasMore = page.size < total
                )
            }
            synchronized(deckCardsCache) {
                staleDeckIds.remove(deckId)
                deckCardsCache[deckId] = refreshed
            }
            if (_activeDeckCards.value.deckId == deckId) {
                _activeDeckCards.value = refreshed
            }
        }
    }

    fun loadMoreDeckCards(deckId: String, pageSize: Int = 60) {
        val current = _activeDeckCards.value
        if (current.deckId != deckId || current.isInitialLoading || current.isLoadingMore || !current.hasMore) return
        _activeDeckCards.value = current.copy(isLoadingMore = true)
        viewModelScope.launch {
            val nextState = withContext(Dispatchers.IO) {
                val offset = current.cards.size
                val nextPage = repo.getDeckCardsPage(deckId, limit = pageSize, offset = offset)
                val nextImages = repo.getImagesForCardIds(nextPage.map { it.id })
                val mergedCards = current.cards + nextPage
                val mergedImages = current.imagesByCard + nextImages
                val total = maxOf(current.totalCount, mergedCards.size)
                current.copy(
                    cards = mergedCards,
                    totalCount = total,
                    imagesByCard = mergedImages,
                    isLoadingMore = false,
                    hasMore = nextPage.size == pageSize && mergedCards.size < total
                )
            }
            synchronized(deckCardsCache) {
                deckCardsCache[deckId] = nextState
            }
            if (_activeDeckCards.value.deckId == deckId) {
                _activeDeckCards.value = nextState
            }
        }
    }

    suspend fun getAllCardIdsInDeck(deckId: String): List<String> = repo.getDeckCardIdsOnce(deckId)

    fun refreshAnalyticsDashboardIfNeeded(force: Boolean = false) {
        if (!force && !analyticsDirty && _analyticsDashboard.value != null) return
        viewModelScope.launch {
            val built = repo.loadAnalyticsDashboard()
            _analyticsDashboard.value = built
            analyticsDirty = false
        }
    }

    fun loadDeckDetailAnalytics(deckId: String?) {
        if (deckId == null) {
            _selectedDeckAnalytics.value = null
            return
        }
        viewModelScope.launch {
            _selectedDeckAnalytics.value = repo.loadDeckDetailAnalytics(deckId)
        }
    }

    fun observeSubdecks(parentDeckId: String): Flow<List<DeckWithStats>> = repo.observeSubdecks(parentDeckId)
    fun observeCards(deckId: String): Flow<List<CardEntity>> = repo.observeCards(deckId)
    fun observeDecksByCategory(categoryId: String): Flow<List<DeckWithStats>> = repo.observeDecksByCategory(categoryId)
    fun observeFavoriteCards(query: String): Flow<List<CardSearchHit>> = repo.observeFavoriteCards(query)

    suspend fun loadCombinedMainDeckQueue(mainDeckId: String): List<CardEntity> {
        return withContext(Dispatchers.IO) {
            val cardsBySub = repo.getCardsBySubdeckForMainDeck(mainDeckId)
            DeckOrganizer.buildCombinedMainDeckQueue(cardsBySub)
        }
    }

    suspend fun loadCombinedMainDeckQueueWithNextDue(
        mainDeckId: String,
        typeFilter: StudyContentType? = null
    ): Pair<List<CardEntity>, Long?> {
        return withContext(Dispatchers.IO) {
            val cardsBySub = repo.getCardsBySubdeckForMainDeck(mainDeckId)
            val recall = StudyQueues.recall(cardsBySub, typeFilter)
            recall.cards to recall.nextDueAtMs
        }
    }

    /** What the Flashcards/MCQ selection screen shows: per available type, counts that match the real queues. */
    suspend fun loadStudyTypeOptions(rootDeckId: String, cramDifficulties: Set<CramDifficulty>): List<StudyTypeOption> =
        withContext(Dispatchers.IO) {
            StudyTypeFilter.buildOptions(repo.getAllCardsInScope(rootDeckId), cramDifficulties = cramDifficulties)
        }

    fun moveCardsToDeck(cardIds: List<String>, targetDeckId: String) {
        if (cardIds.isEmpty() || _isExecutingMove.value) return
        viewModelScope.launch {
            _isExecutingMove.value = true
            try {
                recordUndo(repo.moveCardsToDeckUndoable(cardIds, targetDeckId))
                _statusMessage.value = "Moved ${cardIds.size} card(s)"
            } finally {
                _isExecutingMove.value = false
            }
        }
    }

    fun softDeleteCards(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        viewModelScope.launch {
            recordUndo(repo.softDeleteCardsUndoable(cardIds))
            _statusMessage.value = "Moved ${cardIds.size} card(s) to Trash"
        }
    }

    suspend fun loadCombinedCramQueue(rootDeckId: String, filterDifficulty: CramDifficulty?): List<CardEntity> =
        loadCombinedCramQueue(rootDeckId, if (filterDifficulty != null) setOf(filterDifficulty) else emptySet())

    suspend fun loadCombinedCramQueue(
        rootDeckId: String,
        filterDifficulties: Set<CramDifficulty>,
        typeFilter: StudyContentType? = null
    ): List<CardEntity> {
        return withContext(Dispatchers.IO) {
            val cards = repo.getAllCardsInScope(rootDeckId)
            StudyQueues.cram(cards, typeFilter, filterDifficulties)
        }
    }

    fun createDeck(
        title: String,
        description: String = "",
        categoryId: String? = null,
        parentDeckId: String? = null,
        isMainDeck: Boolean = false
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repo.createDeck(
                title = title,
                description = description,
                categoryId = categoryId,
                parentDeckId = parentDeckId,
                isMainDeck = isMainDeck
            )
            _statusMessage.value = "Created '$title'"
        }
    }

    fun createDeckAndOpen(
        title: String,
        description: String = "",
        categoryId: String? = null,
        parentDeckId: String? = null,
        isMainDeck: Boolean = false,
        onCreated: (String) -> Unit
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val deck = repo.createDeck(
                title = title,
                description = description,
                categoryId = categoryId,
                parentDeckId = parentDeckId,
                isMainDeck = isMainDeck
            )
            _statusMessage.value = "Created '${deck.title}'"
            onCreated(deck.id)
        }
    }

    fun moveSubdeck(deckId: String, newParentDeckId: String?) {
        viewModelScope.launch {
            val capture = repo.moveSubdeckUndoable(deckId, newParentDeckId)
            val moved = capture.result
            recordUndo(capture.action)
            _statusMessage.value = if (moved) "Moved deck" else "Cannot move a deck into itself or its subdeck"
        }
    }

    fun moveDecksToParent(deckIds: List<String>, newParentDeckId: String?) {
        if (deckIds.isEmpty() || _isExecutingMove.value) return
        viewModelScope.launch {
            _isExecutingMove.value = true
            try {
                val capture = repo.moveDecksToParentUndoable(deckIds, newParentDeckId)
                val movedCount = capture.result
                recordUndo(capture.action)
                if (movedCount > 0) {
                    _statusMessage.value = "Moved $movedCount deck(s)"
                } else {
                    _statusMessage.value = "Cannot move a deck into itself or its subdeck"
                }
            } finally {
                _isExecutingMove.value = false
            }
        }
    }

    fun deleteDecksBatch(deckIds: List<String>) {
        if (deckIds.isEmpty()) return
        viewModelScope.launch {
            // One undo step for the whole bulk delete.
            recordUndo(repo.softDeleteDecksUndoable(deckIds))
            _statusMessage.value = "Moved ${deckIds.distinct().size} deck(s) to Trash"
        }
    }

    fun deleteCardsBatch(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        viewModelScope.launch {
            // One undo step for the whole bulk delete.
            recordUndo(repo.softDeleteCardsUndoable(cardIds))
            _statusMessage.value = "Moved ${cardIds.distinct().size} card(s) to Trash"
        }
    }

    fun reorderDecks(orderedDeckIds: List<String>) {
        if (orderedDeckIds.isEmpty()) return
        viewModelScope.launch {
            recordUndo(repo.updateDeckOrdersUndoable(orderedDeckIds))
        }
    }

    fun clearStudyActivity() {
        viewModelScope.launch {
            repo.clearStudyActivityDisplay()
            _statusMessage.value = "Recent study activity cleared (statistics preserved)"
        }
    }

    fun swapCardImages(cardId: String) {
        viewModelScope.launch {
            recordUndo(repo.swapCardImagesSideUndoable(cardId))
        }
    }

    fun swapCardsFrontAndBack(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        viewModelScope.launch {
            val capture = repo.swapCardsFrontAndBackUndoable(cardIds)
            val count = capture.result
            recordUndo(capture.action)
            _statusMessage.value = "Swapped front & back for $count card(s)"
        }
    }

    fun swapDeckTreeFrontAndBack(rootDeckId: String) {
        viewModelScope.launch {
            val capture = repo.swapDeckTreeFrontAndBackUndoable(rootDeckId)
            val count = capture.result
            recordUndo(capture.action)
            _statusMessage.value = "Swapped front & back for $count card(s)"
        }
    }

    fun renameDeck(deckId: String, newTitle: String) {
        viewModelScope.launch { recordUndo(repo.renameDeckUndoable(deckId, newTitle)) }
    }

    fun toggleDeckFavorite(deckId: String, current: Boolean) {
        viewModelScope.launch {
            repo.toggleDeckFavorite(deckId, !current)
            undoRedoManager.record(UndoableAction.ToggleDeckFavorite(deckId, current))
            syncUndoState()
        }
    }

    fun assignDeckCategory(deckId: String, categoryId: String?) {
        viewModelScope.launch { recordUndo(repo.assignDeckCategoryUndoable(deckId, categoryId)) }
    }

    fun deleteDeck(deckId: String) {
        viewModelScope.launch {
            recordUndo(repo.softDeleteDecksUndoable(listOf(deckId)))
            _statusMessage.value = "Moved to Trash"
        }
    }

    fun addCard(
        deckId: String,
        front: String,
        back: String,
        notes: String = "",
        explicitCardType: CardType? = null,
        manualOverride: Boolean = false,
        mcqMetadata: McqMetadata? = null
    ) {
        if (front.isBlank() || (back.isBlank() && !ClozeParser.hasClozeSyntax(front))) return
        viewModelScope.launch {
            repo.addCard(deckId, front, back, notes, explicitCardType, manualOverride, mcqMetadata)
        }
    }

    fun addCardWithImages(
        deckId: String,
        front: String,
        back: String,
        notes: String,
        frontImgUris: List<Uri>,
        backImgUris: List<Uri>,
        explicitCardType: CardType? = null,
        manualOverride: Boolean = false,
        mcqMetadata: McqMetadata? = null
    ) {
        if (front.isBlank() || (back.isBlank() && !ClozeParser.hasClozeSyntax(front))) return
        viewModelScope.launch {
            val card = repo.addCard(deckId, front, back, notes, explicitCardType, manualOverride, mcqMetadata)
            withContext(Dispatchers.IO) {
                frontImgUris.forEach { uri -> runCatching { repo.attachImageToCard(card.id, CardSide.FRONT, uri) } }
                backImgUris.forEach { uri -> runCatching { repo.attachImageToCard(card.id, CardSide.BACK, uri) } }
            }
            _statusMessage.value = "Card added"
        }
    }

    fun updateCardContent(
        card: CardEntity,
        newFront: String,
        newBack: String,
        newNotes: String,
        newDeckId: String,
        resetScheduling: Boolean,
        explicitCardType: CardType? = null,
        manualOverride: Boolean? = null,
        mcqMetadata: McqMetadata? = null
    ) {
        if (newFront.isBlank() || (newBack.isBlank() && !ClozeParser.hasClozeSyntax(newFront))) return
        viewModelScope.launch {
            val action = repo.updateCardContentUndoable(
                card = card,
                newFront = newFront,
                newBack = newBack,
                newNotes = newNotes,
                newDeckId = newDeckId,
                resetScheduling = resetScheduling,
                explicitCardType = explicitCardType,
                manualOverride = manualOverride,
                mcqMetadata = mcqMetadata
            )
            // Editor autosaves fire repeatedly while typing; consecutive saves of the same card are one undo step.
            if (action is UndoableAction.DataChange) {
                undoRedoManager.recordCoalescing(action, "card:${card.id}")
                syncUndoState()
            } else {
                recordUndo(action)
            }
        }
    }

    fun duplicateCard(card: CardEntity) {
        viewModelScope.launch {
            repo.duplicateCard(card)
            _statusMessage.value = "Card duplicated"
        }
    }

    fun attachImageToCard(cardId: String, side: CardSide, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { repo.attachImageToCard(cardId, side, uri) }
            }.onFailure { e ->
                _statusMessage.value = "Image error: ${e.localizedMessage}"
            }
        }
    }

    fun removeCardImage(image: CardImageEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.removeCardImage(image) }
        }
    }

    fun recordCramPractice(cardId: String) {
        viewModelScope.launch {
            repo.recordCramPractice(cardId)
        }
    }

    fun toggleCardFavorite(cardId: String, current: Boolean) {
        viewModelScope.launch {
            repo.toggleCardFavorite(cardId, !current)
            undoRedoManager.record(UndoableAction.ToggleCardFavorite(cardId, current))
            syncUndoState()
        }
    }

    fun deleteCard(cardId: String) {
        viewModelScope.launch {
            recordUndo(repo.softDeleteCardsUndoable(listOf(cardId)))
        }
    }

    fun recordReview(card: CardEntity, rating: ReviewRating, sessionId: String) {
        viewModelScope.launch {
            val action = repo.recordReview(card, rating, _schedulingSettings.value, sessionId)
            undoRedoManager.record(action)
            syncUndoState()
        }
    }

    private val undoRedoMutex = Mutex()

    /** Records one undo step (no-op when [action] is null, i.e. nothing changed). */
    private fun recordUndo(action: UndoableAction?) {
        if (action == null) return
        undoRedoManager.record(action)
        syncUndoState()
    }

    fun undo() = runUndoRedo(isUndo = true)

    fun redo() = runUndoRedo(isUndo = false)

    private fun runUndoRedo(isUndo: Boolean) {
        viewModelScope.launch {
            // Serialized so rapid taps can never interleave two undo/redo operations.
            undoRedoMutex.withLock {
                // Move the entry to the opposite stack first (original behaviour), so an action recorded
                // while the database work is in flight can never be mistaken for this one.
                val action = (if (isUndo) undoRedoManager.popUndo() else undoRedoManager.popRedo()) ?: return@withLock
                val result = try {
                    if (isUndo) repo.applyUndo(action) else repo.applyRedo(action)
                } catch (e: Exception) {
                    // The database transaction was rolled back: nothing was applied.
                    UndoApplyResult.Failed(e.localizedMessage ?: "Unexpected error")
                }
                when (result) {
                    is UndoApplyResult.Applied ->
                        _statusMessage.value = (if (isUndo) "Undid: " else "Redid: ") + action.description
                    is UndoApplyResult.Failed -> {
                        // It can no longer be applied (e.g. a deck was permanently deleted), so drop it from
                        // the stack it was just moved to instead of leaving a dead entry that blocks the stack.
                        if (isUndo) undoRedoManager.discardRedo() else undoRedoManager.discardUndo()
                        _statusMessage.value = "Couldn't ${if (isUndo) "undo" else "redo"} \"${action.description}\": ${result.reason}"
                    }
                }
                syncUndoState()
            }
        }
    }

    /** Manually (re)classifies cards as Flashcards or MCQ; `null` re-runs automatic detection. One undo step. */
    fun classifyCards(cardIds: List<String>, target: StudyContentType?) {
        if (cardIds.isEmpty()) return
        viewModelScope.launch {
            val capture = repo.classifyCardsUndoable(cardIds, target)
            recordUndo(capture.action)
            _statusMessage.value = when {
                capture.result == 0 -> "No card type changes"
                target == null -> "Auto-detected type for ${capture.result} card(s)"
                else -> "Set ${capture.result} card(s) to ${target.label}"
            }
        }
    }

    fun previewIntervals(card: CardEntity): Map<ReviewRating, SchedulingOutcome> {
        return FsrsScheduler.previewAll(card, _schedulingSettings.value)
    }

    fun restoreDeck(deckId: String) { viewModelScope.launch { repo.restoreDeck(deckId) } }
    fun restoreCard(cardId: String) { viewModelScope.launch { repo.restoreCard(cardId) } }
    fun restoreCategory(categoryId: String) { viewModelScope.launch { repo.restoreCategory(categoryId) } }
    fun permanentlyDeleteDeck(deckId: String) { viewModelScope.launch { repo.permanentlyDeleteDeck(deckId) } }
    fun permanentlyDeleteCard(cardId: String) { viewModelScope.launch { repo.permanentlyDeleteCard(cardId) } }
    fun permanentlyDeleteCategory(categoryId: String) { viewModelScope.launch { repo.permanentlyDeleteCategory(categoryId) } }

    fun emptyTrash() {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { repo.emptyTrash() }
            val total = res.decksDeleted + res.cardsDeleted + res.categoriesDeleted
            _statusMessage.value = if (total > 0) {
                "Permanently deleted all items in Trash"
            } else {
                "Trash is already empty"
            }
        }
    }

    // --- Google Drive Backup & Sync ---
    fun connectGoogleDriveFolder(linkOrId: String) = driveCoordinator.connectFolder(linkOrId)
    fun disconnectGoogleDriveFolder() = driveCoordinator.disconnectFolder()
    fun backupToGoogleDriveNow() = driveCoordinator.backupNow()
    fun refreshGoogleDriveBackups() = driveCoordinator.refreshAvailableBackups()
    fun setGoogleDriveAutoSync(enabled: Boolean) = driveCoordinator.setAutoSyncEnabled(enabled)
    fun prepareGoogleDriveRestore(file: DriveBackupFile) = driveCoordinator.prepareRestoreFromDrive(file)
    fun massImportFromGoogleDrive(files: List<DriveBackupFile>) = driveCoordinator.massImportApkgFiles(files)
    fun confirmGoogleDriveRestore(replaceExisting: Boolean) = driveCoordinator.confirmRestoreConflict(replaceExisting)
    fun cancelGoogleDriveRestore() = driveCoordinator.cancelRestoreConflict()
    fun createGoogleAccountChooserIntent() = driveCoordinator.createChooseAccountIntent()
    fun onGoogleAccountSelected(accountName: String) = driveCoordinator.onAccountSelected(accountName)
    fun onGoogleConsentCompleted() = driveCoordinator.onConsentCompleted()
    fun consumeGoogleConsentIntent() = driveCoordinator.consumeConsentIntent()
    fun consumeGoogleAccountSelectionRequest() = driveCoordinator.consumeAccountSelectionRequest()
    fun clearHistory(retainScheduling: Boolean) { viewModelScope.launch { repo.clearReviewHistory(retainScheduling) } }

    fun createCategory(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repo.createCategory(name)
            _statusMessage.value = "Created category '$name'"
        }
    }

    fun renameCategory(categoryId: String, newName: String) {
        viewModelScope.launch { recordUndo(repo.renameCategoryUndoable(categoryId, newName)) }
    }

    fun deleteCategory(category: CategoryEntity) {
        viewModelScope.launch {
            recordUndo(repo.softDeleteCategoryUndoable(category.id))
            _statusMessage.value = "Deleted category '${category.name}'. Associated decks and cards were kept."
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        viewModelScope.launch { _searchResults.value = repo.searchAll(query) }
    }

    // --- Quizlet Import ---
    fun importQuizletUrl(url: String, customTitle: String?, onSuccess: (String) -> Unit) {
        viewModelScope.launch {
            _isImporting.value = true
            when (val res = quizletImporter.importFromUrl(url)) {
                is ImportResult.Success -> {
                    val deck = repo.saveImportedStudySet(res.studySet, customTitle, parentDeckId = quizletWebViewParentDeckId)
                    quizletWebViewParentDeckId = null
                    _statusMessage.value = "Imported '${deck.title}' (${res.studySet.cards.size} cards)"
                    onSuccess(deck.id)
                }
                is ImportResult.RequiresWebView -> {
                    _quizletWebViewRequest.value = res
                }
                is ImportResult.Error -> _statusMessage.value = res.message
            }
            _isImporting.value = false
        }
    }

    fun onQuizletWebViewExtracted(payloadJson: String, customTitle: String?, onSuccess: (String) -> Unit) {
        val req = _quizletWebViewRequest.value ?: return
        viewModelScope.launch {
            when (val res = quizletImporter.parseWebViewPayload(payloadJson, req.url, req.fallbackTitle)) {
                is ImportResult.Success -> {
                    _quizletWebViewRequest.value = null
                    val deck = repo.saveImportedStudySet(res.studySet, customTitle, parentDeckId = quizletWebViewParentDeckId)
                    quizletWebViewParentDeckId = null
                    _statusMessage.value = "Imported '${deck.title}' (${res.studySet.cards.size} cards)"
                    onSuccess(deck.id)
                }
                is ImportResult.Error -> {
                    _statusMessage.value = res.message
                }
                is ImportResult.RequiresWebView -> Unit
            }
        }
    }

    fun dismissQuizletWebView() { _quizletWebViewRequest.value = null }

    fun validateQuizletLinks(rawText: String) {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val existingBySetId = allDecks.value
            .mapNotNull { d ->
                val sid = d.deck.sourceUrl?.let { quizletImporter.extractSetId(it) }
                if (sid != null) sid to d.deck.title else null
            }
            .toMap()

        val seenSetIds = HashSet<String>()
        val drafts = lines.mapIndexed { idx, line ->
            val valid = quizletImporter.isValidQuizletUrl(line)
            val setId = if (valid) quizletImporter.extractSetId(line) else null
            val isDupInBatch = setId != null && !seenSetIds.add(setId)
            val existingTitle = setId?.let { existingBySetId[it] }
            val fallbackTitle = if (valid) quizletImporter.extractFallbackTitle(line) else "Invalid Link"
            QuizletBatchDraftItem(
                id = "${idx}_${setId ?: line.hashCode()}",
                url = line,
                setId = setId,
                subdeckTitle = fallbackTitle,
                isValid = valid,
                isDuplicateInBatch = isDupInBatch,
                existingDeckTitle = existingTitle,
                selected = valid && !isDupInBatch && existingTitle == null
            )
        }
        _quizletBulkState.update {
            it.copy(drafts = drafts, results = emptyList())
        }
    }

    fun toggleQuizletDraftSelected(id: String, selected: Boolean) {
        _quizletBulkState.update { st ->
            st.copy(drafts = st.drafts.map { if (it.id == id) it.copy(selected = selected) else it })
        }
    }

    fun renameQuizletDraft(id: String, newTitle: String) {
        _quizletBulkState.update { st ->
            st.copy(drafts = st.drafts.map { if (it.id == id) it.copy(subdeckTitle = newTitle) else it })
        }
    }

    fun setQuizletBulkDestination(mainDeckId: String?) {
        _quizletBulkState.update { it.copy(destinationMainDeckId = mainDeckId) }
    }

    fun clearQuizletBulkState() {
        _quizletBulkState.value = QuizletBulkImportState()
    }

    fun openQuizletWebViewForBlockedLink(url: String, customTitle: String?, parentDeckId: String?) {
        val setId = quizletImporter.extractSetId(url) ?: return
        quizletWebViewParentDeckId = parentDeckId
        _quizletWebViewRequest.value = ImportResult.RequiresWebView(
            url = url,
            setId = setId,
            fallbackTitle = customTitle ?: quizletImporter.extractFallbackTitle(url)
        )
    }

    fun startQuizletBulkImport() {
        val state = _quizletBulkState.value
        if (state.isRunning) return
        val selectedDrafts = state.drafts.filter { it.selected }
        if (selectedDrafts.isEmpty()) return

        viewModelScope.launch {
            val destParentId = state.destinationMainDeckId
            val results = mutableListOf<QuizletBatchItemResult>()

            // Mark skipped/duplicate unselected valid links clearly
            state.drafts.filter { !it.selected && it.isValid && (it.isDuplicateInBatch || it.existingDeckTitle != null) }
                .forEach { dup ->
                    results.add(
                        QuizletBatchItemResult(
                            url = dup.url,
                            setId = dup.setId,
                            subdeckTitle = dup.subdeckTitle,
                            status = QuizletBatchItemStatus.SKIPPED_DUPLICATE,
                            message = if (dup.isDuplicateInBatch) "Duplicate link in batch" else "Already imported as '${dup.existingDeckTitle}'"
                        )
                    )
                }

            _quizletBulkState.update {
                it.copy(
                    isRunning = true,
                    currentIndex = 0,
                    totalToImport = selectedDrafts.size,
                    results = results.toList()
                )
            }

            selectedDrafts.forEachIndexed { idx, draft ->
                _quizletBulkState.update {
                    it.copy(currentIndex = idx + 1, currentTitle = draft.subdeckTitle)
                }

                if (!draft.isValid) {
                    results.add(
                        QuizletBatchItemResult(
                            url = draft.url,
                            setId = null,
                            subdeckTitle = draft.subdeckTitle,
                            status = QuizletBatchItemStatus.FAILED,
                            message = "Invalid Quizlet URL"
                        )
                    )
                } else {
                    when (val res = quizletImporter.importFromUrl(draft.url)) {
                        is ImportResult.Success -> {
                            val defaultFallback = quizletImporter.extractFallbackTitle(draft.url)
                            val finalTitle = if (draft.subdeckTitle.isNotBlank() && draft.subdeckTitle != defaultFallback) {
                                draft.subdeckTitle.trim()
                            } else {
                                res.studySet.title.ifBlank { draft.subdeckTitle }
                            }
                            val savedDeck = repo.saveImportedStudySet(
                                studySet = res.studySet,
                                customTitle = finalTitle,
                                parentDeckId = destParentId
                            )
                            results.add(
                                QuizletBatchItemResult(
                                    url = draft.url,
                                    setId = draft.setId,
                                    subdeckTitle = savedDeck.title,
                                    status = QuizletBatchItemStatus.SUCCESS,
                                    cardCount = res.studySet.cards.size,
                                    createdDeckId = savedDeck.id,
                                    message = "Imported ${res.studySet.cards.size} cards"
                                )
                            )
                        }
                        is ImportResult.RequiresWebView -> {
                            results.add(
                                QuizletBatchItemResult(
                                    url = draft.url,
                                    setId = draft.setId,
                                    subdeckTitle = draft.subdeckTitle,
                                    status = QuizletBatchItemStatus.AUTH_REQUIRED,
                                    message = "Requires browser verification or Quizlet sign-in"
                                )
                            )
                        }
                        is ImportResult.Error -> {
                            results.add(
                                QuizletBatchItemResult(
                                    url = draft.url,
                                    setId = draft.setId,
                                    subdeckTitle = draft.subdeckTitle,
                                    status = if (res.isAccessRestricted) QuizletBatchItemStatus.AUTH_REQUIRED else QuizletBatchItemStatus.FAILED,
                                    message = res.message
                                )
                            )
                        }
                    }
                }
                _quizletBulkState.update { it.copy(results = results.toList()) }
            }

            val okCount = results.count { it.status == QuizletBatchItemStatus.SUCCESS }
            val failCount = results.count { it.status == QuizletBatchItemStatus.FAILED || it.status == QuizletBatchItemStatus.AUTH_REQUIRED }
            _quizletBulkState.update { it.copy(isRunning = false, currentTitle = "") }
            _statusMessage.value = "Bulk Quizlet import: $okCount succeeded, $failCount failed/blocked"
        }
    }


    // --- Quizlet Folder Import ---
    fun loadQuizletFolder(rawUrl: String) {
        val url = rawUrl.trim()
        if (url.isBlank()) return
        viewModelScope.launch {
            _quizletFolderState.update { it.copy(folderUrl = url, isLoading = true, results = emptyList()) }
            when (val res = quizletImporter.fetchFolderSets(url)) {
                is QuizletFolderResult.Success -> applyFolderResult(res)
                is QuizletFolderResult.RequiresWebView -> {
                    _quizletFolderState.update { it.copy(isLoading = false) }
                    _quizletFolderWebViewRequest.value = res
                }
                is QuizletFolderResult.Error -> {
                    _quizletFolderState.update { it.copy(isLoading = false) }
                    _statusMessage.value = res.message
                }
            }
        }
    }

    fun onQuizletFolderWebViewExtracted(payloadJson: String) {
        val req = _quizletFolderWebViewRequest.value ?: return
        viewModelScope.launch {
            when (val res = quizletImporter.parseFolderWebViewPayload(payloadJson, req.url, req.fallbackTitle)) {
                is QuizletFolderResult.Success -> {
                    _quizletFolderWebViewRequest.value = null
                    applyFolderResult(res)
                }
                is QuizletFolderResult.Error -> {
                    _statusMessage.value = res.message
                }
                is QuizletFolderResult.RequiresWebView -> Unit
            }
        }
    }

    private fun applyFolderResult(res: QuizletFolderResult.Success) {
        val existingBySetId = allDecks.value
            .mapNotNull { d ->
                val sid = d.deck.sourceUrl?.let { quizletImporter.extractSetId(it) }
                if (sid != null) sid to d.deck.title else null
            }
            .toMap()

        val drafts = res.sets.map { set ->
            val existingTitle = existingBySetId[set.setId]
            QuizletFolderSetDraft(
                url = set.url,
                setId = set.setId,
                title = set.title,
                cardCount = set.cardCount,
                existingDeckTitle = existingTitle,
                selected = existingTitle == null
            )
        }
        _quizletFolderState.value = QuizletFolderImportState(
            folderUrl = res.folderUrl,
            folderTitle = res.folderTitle,
            sets = drafts,
            isLoading = false
        )
    }

    fun dismissQuizletFolderWebView() {
        _quizletFolderWebViewRequest.value = null
        _quizletFolderState.update { it.copy(isLoading = false) }
    }

    fun updateQuizletFolderTitle(newTitle: String) {
        _quizletFolderState.update { it.copy(folderTitle = newTitle) }
    }

    fun toggleQuizletFolderSetSelected(setId: String, selected: Boolean) {
        _quizletFolderState.update { st ->
            st.copy(sets = st.sets.map { if (it.setId == setId) it.copy(selected = selected) else it })
        }
    }

    fun selectAllQuizletFolderSets(selected: Boolean) {
        _quizletFolderState.update { st ->
            st.copy(sets = st.sets.map { it.copy(selected = selected) })
        }
    }

    fun clearQuizletFolderState() {
        _quizletFolderState.value = QuizletFolderImportState()
    }

    fun startQuizletFolderImport() {
        val state = _quizletFolderState.value
        if (state.isImporting) return
        val selectedSets = state.sets.filter { it.selected }
        if (selectedSets.isEmpty()) return

        viewModelScope.launch {
            val folderName = state.folderTitle.trim().ifBlank { "Quizlet Folder" }
            val mainDeck = repo.createDeck(
                title = folderName,
                description = "Imported from Quizlet folder",
                isMainDeck = true
            )
            val results = mutableListOf<QuizletBatchItemResult>()

            state.sets.filter { !it.selected && it.existingDeckTitle != null }.forEach { dup ->
                results.add(
                    QuizletBatchItemResult(
                        url = dup.url,
                        setId = dup.setId,
                        subdeckTitle = dup.title,
                        status = QuizletBatchItemStatus.SKIPPED_DUPLICATE,
                        message = "Already imported as '${dup.existingDeckTitle}'"
                    )
                )
            }

            _quizletFolderState.update {
                it.copy(
                    createdMainDeckId = mainDeck.id,
                    isImporting = true,
                    currentIndex = 0,
                    totalToImport = selectedSets.size,
                    results = results.toList()
                )
            }

            selectedSets.forEachIndexed { idx, set ->
                _quizletFolderState.update {
                    it.copy(currentIndex = idx + 1, currentTitle = set.title)
                }
                when (val res = quizletImporter.importFromUrl(set.url)) {
                    is ImportResult.Success -> {
                        val finalTitle = set.title.ifBlank { res.studySet.title }
                        val savedSubdeck = repo.saveImportedStudySet(
                            studySet = res.studySet,
                            customTitle = finalTitle,
                            parentDeckId = mainDeck.id
                        )
                        results.add(
                            QuizletBatchItemResult(
                                url = set.url,
                                setId = set.setId,
                                subdeckTitle = savedSubdeck.title,
                                status = QuizletBatchItemStatus.SUCCESS,
                                cardCount = res.studySet.cards.size,
                                createdDeckId = savedSubdeck.id,
                                message = "Imported ${res.studySet.cards.size} cards"
                            )
                        )
                    }
                    is ImportResult.RequiresWebView -> {
                        results.add(
                            QuizletBatchItemResult(
                                url = set.url,
                                setId = set.setId,
                                subdeckTitle = set.title,
                                status = QuizletBatchItemStatus.AUTH_REQUIRED,
                                message = "Requires browser verification or Quizlet sign-in"
                            )
                        )
                    }
                    is ImportResult.Error -> {
                        results.add(
                            QuizletBatchItemResult(
                                url = set.url,
                                setId = set.setId,
                                subdeckTitle = set.title,
                                status = if (res.isAccessRestricted) QuizletBatchItemStatus.AUTH_REQUIRED else QuizletBatchItemStatus.FAILED,
                                message = res.message
                            )
                        )
                    }
                }
                _quizletFolderState.update { it.copy(results = results.toList()) }
            }

            val okCount = results.count { it.status == QuizletBatchItemStatus.SUCCESS }
            val failCount = results.count { it.status == QuizletBatchItemStatus.FAILED || it.status == QuizletBatchItemStatus.AUTH_REQUIRED }
            _quizletFolderState.update { it.copy(isImporting = false, currentTitle = "") }
            _statusMessage.value = "Folder '$folderName': $okCount set(s) imported, $failCount failed/blocked"
        }
    }

    // --- Text & Table File Import (CSV / TSV / TXT / JSON) ---
    fun handlePickedImportFile(uri: Uri, onComplete: () -> Unit = {}) {
        val name = queryDisplayName(uri)
        if (name?.endsWith(".apkg", ignoreCase = true) == true) {
            _pendingApkgImport.value = PendingApkgImport(uri = uri, fileName = name, isScanning = true)
            viewModelScope.launch {
                val preview = runCatching {
                    withContext(Dispatchers.IO) {
                        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                            repo.previewApkgDuplicates(input)
                        }
                    }
                }.getOrNull()
                if (_pendingApkgImport.value?.uri == uri) {
                    _pendingApkgImport.value = PendingApkgImport(
                        uri = uri,
                        fileName = name,
                        preview = preview,
                        isScanning = false
                    )
                }
            }
        } else {
            loadBulkFileUri(uri, name)
        }
    }

    fun confirmApkgImport(
        includeProgress: Boolean,
        duplicateStrategy: ApkgDuplicateStrategy = ApkgDuplicateStrategy.KEEP_EXISTING
    ) {
        val pending = _pendingApkgImport.value ?: return
        _pendingApkgImport.value = null
        viewModelScope.launch {
            _isImporting.value = true
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(pending.uri)?.use { input ->
                        repo.importApkg(
                            inputStream = input,
                            includeProgress = includeProgress,
                            duplicateStrategy = duplicateStrategy
                        )
                    } ?: error("Cannot open APKG file")
                }
            }.onSuccess { summary ->
                _apkgImportSummary.value = summary
                val parts = buildList {
                    if (summary.cardsAdded > 0) add("${summary.cardsAdded} added")
                    if (summary.cardsUpdated > 0) add("${summary.cardsUpdated} updated")
                    if (summary.duplicatesSkipped > 0) add("${summary.duplicatesSkipped} skipped")
                }.ifEmpty { listOf("0 cards added") }
                _statusMessage.value = "APKG imported: ${parts.joinToString(", ")}"
            }.onFailure { e ->
                _statusMessage.value = "APKG import failed: ${e.localizedMessage}"
            }
            _isImporting.value = false
        }
    }

    fun cancelApkgImport() { _pendingApkgImport.value = null }
    fun dismissApkgSummary() { _apkgImportSummary.value = null }

    fun loadBulkFileUri(uri: Uri, fileName: String?) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: error("Cannot read file")
                }
            }.onSuccess { text ->
                _bulkFileName.value = fileName
                _bulkRawText.value = text
                parseBulkText(text, fileName)
            }.onFailure { e ->
                _statusMessage.value = "File read failed: ${e.localizedMessage}"
            }
        }
    }

    fun parseBulkText(
        rawText: String,
        fileName: String? = _bulkFileName.value,
        format: BulkFormat = BulkFormat.AUTO,
        separator: SeparatorOption = SeparatorOption.AUTO,
        frontCol: Int = 0,
        backCol: Int = 1,
        notesCol: Int? = null,
        hasHeaderRow: Boolean = false,
        targetDeckId: String? = null
    ) {
        _bulkRawText.value = rawText
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.Default) {
                bulkImporter.parse(
                    rawContent = rawText,
                    fileName = fileName,
                    formatOverride = format,
                    separatorOverride = separator,
                    frontCol = frontCol,
                    backCol = backCol,
                    notesCol = notesCol,
                    hasHeaderRow = hasHeaderRow,
                    existingFronts = emptySet()
                )
            }
            _bulkParseResult.value = parsed
        }
    }

    fun confirmBulkImport(
        targetDeckId: String?,
        newDeckTitle: String,
        categoryId: String?,
        skipDuplicates: Boolean,
        onSuccess: (String) -> Unit
    ) {
        val result = _bulkParseResult.value ?: return
        if (result.previewCards.isEmpty()) return
        viewModelScope.launch {
            _isImporting.value = true
            val (deck, count) = repo.saveBulkImport(
                rows = result.previewCards,
                targetDeckId = targetDeckId,
                newDeckTitle = newDeckTitle.ifBlank {
                    _bulkFileName.value?.substringBeforeLast('.') ?: "Imported Deck"
                },
                categoryId = categoryId,
                skipDuplicates = skipDuplicates
            )
            _bulkParseResult.value = null
            _bulkRawText.value = ""
            _bulkFileName.value = null
            _isImporting.value = false
            _statusMessage.value = "Imported $count card(s) into '${deck.title}'"
            onSuccess(deck.id)
        }
    }

    fun clearBulkPreview() {
        _bulkParseResult.value = null
        _bulkRawText.value = ""
        _bulkFileName.value = null
    }

    // --- Export ---
    fun exportDecksToUri(format: ExportFormat, deckIds: Set<String>?, uri: Uri, includeProgress: Boolean = true) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        repo.exportDecks(format, deckIds, out, includeProgress = includeProgress)
                    } ?: error("Cannot open output file")
                }
            }.onSuccess { msg -> _statusMessage.value = msg }
                .onFailure { e -> _statusMessage.value = "Export failed: ${e.localizedMessage}" }
        }
    }

    fun setThemeMode(mode: String) { viewModelScope.launch { repo.setSetting("theme_mode", mode) } }
    fun setTextScale(scale: Float) { viewModelScope.launch { repo.setSetting("text_scale", scale.coerceIn(0.85f, 1.35f).toString()) } }
    fun setTimerEnabled(enabled: Boolean) { viewModelScope.launch { repo.setSetting("timer_enabled", enabled.toString()) } }
    fun setTimerDurationSec(seconds: Int) { viewModelScope.launch { repo.setSetting("timer_seconds", seconds.toString()) } }
    fun updateSchedulingSettings(updated: SchedulingSettings) { _schedulingSettings.value = updated }
    fun buildQueue(cards: List<CardEntity>): List<CardEntity> = DeckOrganizer.buildStudyQueue(cards)
    fun nextDueTimestamp(cards: List<CardEntity>): Long? = DeckOrganizer.nextDueTimestamp(cards)

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }
}
