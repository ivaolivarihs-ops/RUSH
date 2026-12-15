package com.rush.flashcards.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.rush.flashcards.data.backup.*
import com.rush.flashcards.data.drive.RushSyncMetadata
import com.rush.flashcards.data.drive.RushSyncPayload
import com.rush.flashcards.data.export.ApkgArchiveInspection
import com.rush.flashcards.data.export.ApkgExportSummary
import com.rush.flashcards.data.export.ApkgPackageManager
import com.rush.flashcards.data.export.DeckExporter
import com.rush.flashcards.data.export.DetectedPackageType
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.importer.BulkRowPreview
import com.rush.flashcards.data.importer.ImportedStudySet
import com.rush.flashcards.data.local.CardImageStorage
import com.rush.flashcards.data.local.RushDatabase
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class ApkgDuplicateStrategy(val label: String, val description: String) {
    KEEP_EXISTING(
        "Keep Existing",
        "Skip duplicate cards and preserve your existing flashcards and study progress."
    ),
    IMPORT_SEPARATE(
        "Import as Separate Card",
        "Import duplicate cards as new separate flashcards alongside existing ones."
    ),
    UPDATE_EXISTING(
        "Update Existing Card",
        "Update existing card content and media while preserving any newer RUSH review history."
    )
}

data class ApkgDuplicatePreview(
    val totalCards: Int,
    val duplicateCount: Int,
    val deckCount: Int
)

data class ApkgImportSummary(
    val decksAdded: Int,
    val cardsAdded: Int,
    val duplicatesSkipped: Int,
    val reviewsImported: Int,
    val progressNote: String? = null,
    val cardsUpdated: Int = 0
)

private const val UNDO_CHUNK = 500

class RushRepository(
    private val db: RushDatabase,
    private val backupManager: ApkjBackupManager = ApkjBackupManager(),
    private val apkgManager: ApkgPackageManager = ApkgPackageManager(),
    private val deckExporter: DeckExporter = DeckExporter(),
    private val imageStorage: CardImageStorage? = null,
    private val cacheDir: File? = null,
    private val studyHook: StudyEventHook = NoOpStudyEventHook
) {
    private val categoryDao = db.categoryDao()
    private val deckDao = db.deckDao()
    private val cardDao = db.cardDao()
    private val cardImageDao = db.cardImageDao()
    private val historyDao = db.reviewHistoryDao()
    private val settingsDao = db.settingsDao()
    private val activityLogDao = db.activityLogDao()

    @Volatile
    var onDataMutated: (() -> Unit)? = null

    private fun notifyMutated() {
        onDataMutated?.invoke()
    }

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val hierarchicalDeckStatsFlow: Flow<Map<String, DeckWithStats>> = combine(
        deckDao.observeAllNonDeletedRaw(),
        cardDao.observeDeckCardAggregates(),
        categoryDao.observeAll()
    ) { allDecks, aggregates, allCategories ->
        DeckOrganizer.computeHierarchicalDeckStatsFromAggregates(allDecks, aggregates, allCategories)
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .shareIn(repoScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    fun observeTotalCardCount(): Flow<Int> = cardDao.observeTotalCount()

    fun observeDeckCardCount(deckId: String): Flow<Int> = cardDao.observeCountByDeck(deckId)

    suspend fun getDeckCardCountOnce(deckId: String): Int = withContext(Dispatchers.IO) {
        cardDao.getCountByDeckOnce(deckId)
    }

    suspend fun getDeckCardsPage(deckId: String, limit: Int, offset: Int): List<CardEntity> = withContext(Dispatchers.IO) {
        cardDao.getByDeckPagedOnce(deckId, limit, offset)
    }

    suspend fun getDeckCardIdsOnce(deckId: String): List<String> = withContext(Dispatchers.IO) {
        cardDao.getCardIdsByDeckOnce(deckId)
    }

    fun observeDeckModeStats(deckId: String): Flow<DeckModeStats> = combine(
        deckDao.observeAllNonDeletedRaw(),
        cardDao.observeDeckCardAggregates()
    ) { allDecks, aggregates ->
        DeckOrganizer.computeDeckModeStatsFromAggregates(deckId, allDecks, aggregates)
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()

    fun observeImagesByDeck(deckId: String): Flow<Map<String, List<CardImageEntity>>> =
        cardImageDao.observeByDeck(deckId).map { list -> list.groupBy { it.cardId } }

    suspend fun getImagesForCardIds(cardIds: List<String>): Map<String, List<CardImageEntity>> {
        if (cardIds.isEmpty()) return emptyMap()
        val result = mutableListOf<CardImageEntity>()
        cardIds.distinct().chunked(900).forEach { chunk ->
            result.addAll(cardImageDao.getByCardIdsOnce(chunk))
        }
        return result.groupBy { it.cardId }
    }

    suspend fun loadAnalyticsDashboard(): StudyAnalyticsDashboard = withContext(Dispatchers.Default) {
        val decks = deckDao.getAllOnce()
        val cards = cardDao.getAllOnce()
        val history = historyDao.getAllOnce()
        val categories = categoryDao.getAllOnce()
        AnalyticsEngine.buildDashboard(
            decks = decks,
            cards = cards,
            history = history,
            categories = categories
        )
    }

    suspend fun loadDeckDetailAnalytics(deckId: String): DeckDetailAnalytics? = withContext(Dispatchers.Default) {
        val decks = deckDao.getAllOnce()
        val scopeIds = DeckOrganizer.collectDescendantDeckIds(deckId, decks)
        if (scopeIds.isEmpty()) return@withContext null
        val scopedCards = scopeIds.chunked(900).flatMap { cardDao.getByDeckIdsOnce(it) }
        val scopedHistory = scopeIds.chunked(900).flatMap { historyDao.getByDeckIdsOnce(it) }
        AnalyticsEngine.buildDeckDetailAnalytics(deckId, decks, scopedCards, scopedHistory)
    }

    fun observeDestinationSearchIndex(): Flow<DestinationSearchIndex> =
        deckDao.observeAllNonDeletedRaw()
            .map { decks -> DestinationSearchIndex.buildFromDecks(decks) }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    fun observeAllDecks(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { !it.deck.isArchived }
            .sortedWith(
                compareByDescending<DeckWithStats> { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenByDescending { it.deck.updatedAt }
            )
    }.flowOn(Dispatchers.Default)

    fun observeTopLevelDecks(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { !it.deck.isArchived && it.deck.parentDeckId == null }
            .sortedWith(
                compareBy<DeckWithStats> { it.deck.sortOrder }
                    .thenByDescending { it.deck.isMainDeck }
                    .thenByDescending { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenByDescending { it.deck.updatedAt }
            )
    }.flowOn(Dispatchers.Default)

    fun observeSubdecks(parentDeckId: String): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { !it.deck.isArchived && it.deck.parentDeckId == parentDeckId }
            .sortedWith(
                compareBy<DeckWithStats> { it.deck.sortOrder }
                    .thenByDescending { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenBy { it.deck.title.lowercase() }
            )
    }.flowOn(Dispatchers.Default)

    fun observeFavoriteDecks(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { it.deck.isFavorite }
            .sortedByDescending { it.deck.updatedAt }
    }.flowOn(Dispatchers.Default)

    fun observeRecentlyStudied(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter {
                val studiedAt = it.deck.lastStudiedAt
                studiedAt != null && (it.deck.activityClearedAt == null || studiedAt > it.deck.activityClearedAt)
            }
            .sortedByDescending { it.deck.lastStudiedAt ?: 0L }
            .take(20)
    }.flowOn(Dispatchers.Default)

    fun observeDecksByCategory(categoryId: String): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { it.deck.categoryId == categoryId }
            .sortedWith(
                compareByDescending<DeckWithStats> { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenBy { it.deck.title.lowercase() }
            )
    }.flowOn(Dispatchers.Default)
    fun observeDeletedDecks(): Flow<List<DeckEntity>> = deckDao.observeDeleted()
    fun observeDeletedCards(): Flow<List<CardEntity>> = cardDao.observeDeleted()
    fun observeDeletedCategories(): Flow<List<CategoryEntity>> = categoryDao.observeDeleted()
    fun observeDeck(deckId: String): Flow<DeckEntity?> = deckDao.observeById(deckId)
    fun observeAllCards(): Flow<List<CardEntity>> = cardDao.observeAll()
    fun observeCards(deckId: String): Flow<List<CardEntity>> = cardDao.observeByDeck(deckId)
    fun observeAllCardImages(): Flow<List<CardImageEntity>> = cardImageDao.observeAll()
    fun observeFavoriteCards(query: String = ""): Flow<List<CardSearchHit>> = cardDao.observeFavoriteHits(query)
    fun observeCategories(): Flow<List<CategoryEntity>> = categoryDao.observeAll()
    fun observeRecentHistory(): Flow<List<ReviewHistoryItem>> = historyDao.observeRecentHistory()
    fun observeAllHistory(): Flow<List<ReviewHistoryEntity>> = historyDao.observeAllHistory()
    fun observeRecentlyAddedCards(limit: Int = 200): Flow<List<CardEntity>> = cardDao.observeRecentlyAdded(limit)
    fun observeHeatmapTimestamps(): Flow<List<Long>> = historyDao.observeAllReviewedTimestamps()
    fun observeTotalReviews(): Flow<Int> = historyDao.observeTotalReviewsCount()
    fun observeKnownReviews(): Flow<Int> = historyDao.observeKnownReviewsCount()
    fun observeSettings(): Flow<List<AppSettingsEntity>> = settingsDao.observeAll()
    fun observeActivityLogs(limit: Int = 150): Flow<List<ActivityLogEntity>> = activityLogDao.observeRecent(limit)

    fun getImageFile(fileName: String): File? = imageStorage?.getFile(fileName)
    fun detectPackageType(inputStream: InputStream): DetectedPackageType = apkgManager.detectPackageType(inputStream)


    suspend fun logActivity(
        type: ActivityType,
        itemName: String,
        deckId: String? = null,
        deckPath: String? = null,
        details: String = ""
    ) {
        val resolvedPath = deckPath ?: deckId?.let { id ->
            runCatching { DeckOrganizer.buildDeckPathLabel(id, deckDao.getAllOnce()) }.getOrNull()
        }
        activityLogDao.insert(
            ActivityLogEntity(
                type = type,
                itemName = itemName.take(120),
                deckId = deckId,
                deckPath = resolvedPath,
                details = details
            )
        )
    }

    suspend fun getCardsBySubdeckForMainDeck(mainDeckId: String): Map<String, List<CardEntity>> {
        val allDecks = deckDao.getAllOnce()
        val scopeIds = DeckOrganizer.collectDescendantDeckIds(mainDeckId, allDecks)
        if (scopeIds.isEmpty()) return emptyMap()
        val allCards = cardDao.getByDeckIdsOnce(scopeIds)
        return allCards.groupBy { it.deckId }
    }

    suspend fun getAllCardsInScope(rootDeckId: String): List<CardEntity> {
        val allDecks = deckDao.getAllOnce()
        val scopeIds = DeckOrganizer.collectDescendantDeckIds(rootDeckId, allDecks)
        if (scopeIds.isEmpty()) return emptyList()
        return cardDao.getByDeckIdsOnce(scopeIds)
    }

    suspend fun createDeck(
        title: String,
        description: String = "",
        categoryId: String? = null,
        parentDeckId: String? = null,
        isMainDeck: Boolean = false,
        sourceType: DeckSourceType = DeckSourceType.LOCAL,
        sourceUrl: String? = null
    ): DeckEntity {
        val now = System.currentTimeMillis()
        val deck = DeckEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            description = description.trim(),
            categoryId = categoryId,
            parentDeckId = parentDeckId,
            isMainDeck = isMainDeck,
            sourceType = sourceType,
            sourceUrl = sourceUrl,
            createdAt = now,
            updatedAt = now
        )
        deckDao.upsert(deck)
        logActivity(
            type = if (parentDeckId != null && !isMainDeck) ActivityType.SUBDECK_CREATED else ActivityType.DECK_CREATED,
            itemName = deck.title,
            deckId = deck.id
        )
        notifyMutated()
        return deck
    }

    suspend fun moveSubdeck(deckId: String, newParentDeckId: String?): Boolean {
        val allDecks = deckDao.getAllOnce()
        if (DeckOrganizer.wouldCreateCycle(deckId, newParentDeckId, allDecks)) return false
        deckDao.setParentDeck(deckId, newParentDeckId)
        notifyMutated()
        return true
    }

    suspend fun moveDecksToParent(deckIds: List<String>, newParentDeckId: String?): Int {
        val distinctIds = deckIds.distinct()
        if (distinctIds.isEmpty()) return 0
        val allDecks = deckDao.getAllOnce()
        val byId = allDecks.associateBy { it.id }
        if (newParentDeckId != null && !byId.containsKey(newParentDeckId)) return 0
        val childrenByParent = allDecks.groupBy { it.parentDeckId }
        val validIds = distinctIds.filter { id ->
            val deck = byId[id] ?: return@filter false
            if (deck.parentDeckId == newParentDeckId) return@filter false
            if (newParentDeckId == null) return@filter true
            if (id == newParentDeckId) return@filter false
            val descendants = DeckOrganizer.collectDescendantDeckIdsIndexed(id, childrenByParent)
            newParentDeckId !in descendants
        }
        if (validIds.isEmpty()) return 0
        val now = System.currentTimeMillis()
        db.withTransaction {
            validIds.forEach { id ->
                deckDao.setParentDeck(id, newParentDeckId, now)
            }
        }
        notifyMutated()
        return validIds.size
    }

    suspend fun softDeleteDecks(deckIds: List<String>): Long {
        val distinctIds = deckIds.distinct()
        val now = System.currentTimeMillis()
        if (distinctIds.isEmpty()) return now
        db.withTransaction {
            val allDecks = deckDao.getAllOnce()
            val allScopeIds = LinkedHashSet<String>()
            distinctIds.forEach { rootId ->
                allScopeIds.addAll(DeckOrganizer.collectDescendantDeckIds(rootId, allDecks))
            }
            allScopeIds.forEach { id ->
                deckDao.setDeletedAt(id, now)
                cardDao.setDeletedAtForDeck(id, now)
            }
        }
        notifyMutated()
        return now
    }

    suspend fun softDeleteCardsBatch(cardIds: List<String>): Long {
        val distinctIds = cardIds.distinct()
        val now = System.currentTimeMillis()
        if (distinctIds.isEmpty()) return now
        db.withTransaction {
            distinctIds.chunked(500).forEach { chunk ->
                cardDao.softDeleteCards(chunk, now)
            }
        }
        notifyMutated()
        return now
    }

    suspend fun saveImportedStudySet(
        studySet: ImportedStudySet,
        customTitle: String? = null,
        categoryId: String? = null,
        parentDeckId: String? = null
    ): DeckEntity {
        val uniquePairs = studySet.cards.distinctBy { it.front.trim().lowercase() to it.back.trim().lowercase() }
        val downloadedImages = mutableMapOf<Int, String>()
        if (imageStorage != null) {
            uniquePairs.forEachIndexed { idx, pair ->
                val imgUrl = pair.imageUrl?.takeIf { it.isNotBlank() }
                if (imgUrl != null) {
                    imageStorage.saveFromUrl(imgUrl)?.let { fileName ->
                        downloadedImages[idx] = fileName
                    }
                }
            }
        }
        val saved = db.withTransaction {
            val now = System.currentTimeMillis()
            val deck = DeckEntity(
                id = UUID.randomUUID().toString(),
                title = (customTitle?.trim()?.takeIf { it.isNotBlank() } ?: studySet.title),
                description = if (studySet.sourceUrl != null) "Imported from Quizlet" else "Imported study set",
                categoryId = categoryId,
                parentDeckId = parentDeckId,
                isMainDeck = false,
                sourceType = if (studySet.sourceUrl != null) DeckSourceType.QUIZLET else DeckSourceType.LOCAL,
                sourceUrl = studySet.sourceUrl,
                createdAt = now,
                updatedAt = now
            )
            deckDao.upsert(deck)
            val cards = mutableListOf<CardEntity>()
            val imageEntities = mutableListOf<CardImageEntity>()
            uniquePairs.forEachIndexed { idx, pair ->
                val cardId = UUID.randomUUID().toString()
                val detectedType = CardTypeDetector.detect(
                    front = pair.front,
                    back = pair.back,
                    notes = ""
                )
                cards.add(
                    CardEntity(
                        id = cardId,
                        deckId = deck.id,
                        front = pair.front,
                        back = pair.back,
                        cardType = detectedType.cardType,
                        typeMetadataJson = detectedType.metadataJson,
                        sortOrder = idx,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                downloadedImages[idx]?.let { fileName ->
                    imageEntities.add(
                        CardImageEntity(
                            id = UUID.randomUUID().toString(),
                            cardId = cardId,
                            side = CardSide.BACK,
                            fileName = fileName,
                            sortOrder = 0,
                            createdAt = now
                        )
                    )
                }
            }
            cards.chunked(500).forEach { chunk ->
                cardDao.upsertAll(chunk)
            }
            if (imageEntities.isNotEmpty()) {
                imageEntities.chunked(500).forEach { cardImageDao.upsertAll(it) }
            }
            deck
        }
        notifyMutated()
        return saved
    }

    suspend fun saveBulkImport(
        rows: List<BulkRowPreview>,
        targetDeckId: String?,
        newDeckTitle: String,
        categoryId: String?,
        parentDeckId: String? = null,
        skipDuplicates: Boolean
    ): Pair<DeckEntity, Int> {
        val filtered = if (skipDuplicates) rows.filterNot { it.isDuplicate } else rows
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val deck = if (targetDeckId != null) {
                deckDao.getById(targetDeckId) ?: createDeck(
                    newDeckTitle.ifBlank { "Imported Deck" },
                    categoryId = categoryId,
                    parentDeckId = parentDeckId
                )
            } else {
                val created = DeckEntity(
                    id = UUID.randomUUID().toString(),
                    title = newDeckTitle.trim().ifBlank { "Imported Deck" },
                    description = "Bulk imported (${filtered.size} cards)",
                    categoryId = categoryId,
                    parentDeckId = parentDeckId,
                    isMainDeck = false,
                    sourceType = DeckSourceType.LOCAL,
                    createdAt = now,
                    updatedAt = now
                )
                deckDao.upsert(created)
                created
            }

            val startOrder = cardDao.getByDeckOnce(deck.id).size
            val entities = filtered.mapIndexed { idx, row ->
                val detectedType = CardTypeDetector.detect(
                    front = row.front,
                    back = row.back,
                    notes = row.notes
                )
                CardEntity(
                    id = UUID.randomUUID().toString(),
                    deckId = deck.id,
                    front = row.front,
                    back = row.back,
                    notes = row.notes,
                    cardType = detectedType.cardType,
                    typeMetadataJson = detectedType.metadataJson,
                    sortOrder = startOrder + idx,
                    createdAt = now,
                    updatedAt = now
                )
            }
            entities.chunked(500).forEach { chunk ->
                cardDao.upsertAll(chunk)
            }
            deck to entities.size
        }
    }

    suspend fun previewApkgDuplicates(inputStream: InputStream): ApkgDuplicatePreview {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val importedDecks = apkgManager.importFromApkg(
            inputStream = inputStream,
            imageStorage = null,
            cacheDir = dir,
            includeProgress = false
        )
        if (importedDecks.isEmpty()) return ApkgDuplicatePreview(0, 0, 0)

        val existingDecks = deckDao.getAllOnce()
        var totalCards = 0
        var duplicateCount = 0

        importedDecks.forEach { impDeck ->
            val segments = impDeck.pathSegments.ifEmpty {
                listOfNotNull(impDeck.mainDeckTitle, impDeck.title)
            }
            var currentParentId: String? = null
            var matchedLeaf: DeckEntity? = null
            segments.forEachIndexed { segIdx, segTitle ->
                val match = existingDecks.firstOrNull {
                    it.parentDeckId == currentParentId && it.title.equals(segTitle, ignoreCase = true)
                }
                if (match == null) {
                    currentParentId = null
                    matchedLeaf = null
                    return@forEachIndexed
                }
                currentParentId = match.id
                if (segIdx == segments.lastIndex) matchedLeaf = match
            }
            totalCards += impDeck.cards.size
            val leaf = matchedLeaf ?: return@forEach
            val existingKeys = cardDao.getByDeckOnce(leaf.id)
                .map { it.front.trim().lowercase() to it.back.trim().lowercase() }
                .toMutableSet()
            impDeck.cards.forEach { c ->
                val key = c.front.trim().lowercase() to c.back.trim().lowercase()
                if (!existingKeys.add(key)) {
                    duplicateCount++
                }
            }
        }
        return ApkgDuplicatePreview(
            totalCards = totalCards,
            duplicateCount = duplicateCount,
            deckCount = importedDecks.size
        )
    }

    suspend fun importApkg(
        inputStream: InputStream,
        includeProgress: Boolean = true,
        duplicateStrategy: ApkgDuplicateStrategy = ApkgDuplicateStrategy.KEEP_EXISTING
    ): ApkgImportSummary {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val importedDecks = apkgManager.importFromApkg(inputStream, imageStorage, dir, includeProgress = includeProgress)
        if (importedDecks.isEmpty()) {
            return ApkgImportSummary(0, 0, 0, 0, null, 0)
        }

        var totalDecks = 0
        var totalCards = 0
        var cardsUpdated = 0
        var duplicatesSkipped = 0
        var reviewsImported = 0
        var firstDeckId: String? = null
        var firstDeckTitle = "Anki Package"

        db.withTransaction {
            val now = System.currentTimeMillis()
            val existingDecks = deckDao.getAllOnce().toMutableList()
            val existingCategories = categoryDao.getAllOnce().toMutableList()
            val createdByPath = mutableMapOf<String, DeckEntity>()

            importedDecks.forEach { impDeck ->
                val resolvedCategoryId: String? = impDeck.categoryName
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && !it.equals("Uncategorized", ignoreCase = true) }
                    ?.let { catName ->
                        val existingCat = existingCategories.firstOrNull { it.name.equals(catName, ignoreCase = true) }
                        if (existingCat != null) {
                            existingCat.id
                        } else {
                            val createdCat = CategoryEntity(
                                id = UUID.randomUUID().toString(),
                                name = catName,
                                sortOrder = existingCategories.size,
                                createdAt = now,
                                updatedAt = now
                            )
                            categoryDao.upsert(createdCat)
                            existingCategories.add(createdCat)
                            createdCat.id
                        }
                    }

                val segments = impDeck.pathSegments.ifEmpty {
                    listOfNotNull(impDeck.mainDeckTitle, impDeck.title)
                }
                var currentParentId: String? = null
                var leafDeck: DeckEntity? = null

                segments.forEachIndexed { segIdx, segTitle ->
                    val pathKey = segments.take(segIdx + 1).joinToString("::")
                    val isLeaf = segIdx == segments.lastIndex
                    val cached = createdByPath[pathKey]
                    if (cached != null) {
                        currentParentId = cached.id
                        if (isLeaf) leafDeck = cached
                    } else {
                        val matchingExisting = existingDecks.firstOrNull {
                            it.parentDeckId == currentParentId && it.title.equals(segTitle, ignoreCase = true)
                        }
                        if (matchingExisting != null) {
                            val updatedLeaf = if (isLeaf && matchingExisting.categoryId == null && resolvedCategoryId != null) {
                                matchingExisting.copy(categoryId = resolvedCategoryId, updatedAt = now).also {
                                    deckDao.upsert(it)
                                }
                            } else {
                                matchingExisting
                            }
                            createdByPath[pathKey] = updatedLeaf
                            currentParentId = updatedLeaf.id
                            if (isLeaf) leafDeck = updatedLeaf
                        } else {
                            val created = DeckEntity(
                                id = UUID.randomUUID().toString(),
                                title = segTitle,
                                description = if (isLeaf) "Imported from Anki (.apkg)" else "Imported Anki Deck",
                                categoryId = if (isLeaf) resolvedCategoryId else null,
                                parentDeckId = currentParentId,
                                isMainDeck = !isLeaf,
                                sourceType = DeckSourceType.LOCAL,
                                createdAt = now,
                                updatedAt = now
                            )
                            deckDao.upsert(created)
                            existingDecks.add(created)
                            createdByPath[pathKey] = created
                            totalDecks++
                            currentParentId = created.id
                            if (isLeaf) leafDeck = created
                        }
                    }
                }

                val deck = leafDeck ?: return@forEach
                if (firstDeckId == null) {
                    firstDeckId = deck.id
                    firstDeckTitle = deck.title
                }

                val existingCardsByKey = cardDao.getByDeckOnce(deck.id)
                    .associateBy { it.front.trim().lowercase() to it.back.trim().lowercase() }
                    .toMutableMap()

                val cardEntities = mutableListOf<CardEntity>()
                val imageEntities = mutableListOf<CardImageEntity>()
                val historyEntities = mutableListOf<ReviewHistoryEntity>()

                impDeck.cards.forEachIndexed { idx, c ->
                    val key = c.front.trim().lowercase() to c.back.trim().lowercase()
                    val existingCard = existingCardsByKey[key]

                    if (existingCard != null) {
                        when (duplicateStrategy) {
                            ApkgDuplicateStrategy.KEEP_EXISTING -> {
                                duplicatesSkipped++
                                return@forEachIndexed
                            }
                            ApkgDuplicateStrategy.UPDATE_EXISTING -> {
                                val importedLastRev = c.lastReviewedAt ?: 0L
                                val existingLastRev = existingCard.lastReviewedAt ?: 0L
                                val shouldUpdateProgress = includeProgress && (
                                    existingCard.status == CardStatus.NEW ||
                                    existingCard.reviewCount == 0 ||
                                    importedLastRev > existingLastRev
                                )
                                val detectedImport = CardTypeDetector.detect(
                                    front = c.front,
                                    back = c.back,
                                    notes = existingCard.notes,
                                    existingMetadataJson = existingCard.typeMetadataJson,
                                    isClozeModel = ClozeParser.hasClozeSyntax(c.front),
                                    currentCardType = existingCard.cardType
                                )
                                val updatedCard = existingCard.copy(
                                    front = c.front,
                                    back = c.back,
                                    cardType = detectedImport.cardType,
                                    typeMetadataJson = detectedImport.metadataJson,
                                    cramDifficulty = if (shouldUpdateProgress) c.cramDifficulty else existingCard.cramDifficulty,
                                    lastCramStudiedAt = if (shouldUpdateProgress && c.cramDifficulty != CramDifficulty.NONE) c.lastReviewedAt else existingCard.lastCramStudiedAt,
                                    status = if (shouldUpdateProgress) c.status else existingCard.status,
                                    intervalDays = if (shouldUpdateProgress) c.intervalDays else existingCard.intervalDays,
                                    stability = if (shouldUpdateProgress) c.stability else existingCard.stability,
                                    difficulty = if (shouldUpdateProgress) c.difficulty else existingCard.difficulty,
                                    dueAt = if (shouldUpdateProgress) c.dueAt else existingCard.dueAt,
                                    reviewCount = if (shouldUpdateProgress) c.reviewCount else existingCard.reviewCount,
                                    correctCount = if (shouldUpdateProgress) c.correctCount else existingCard.correctCount,
                                    lapses = if (shouldUpdateProgress) c.lapses else existingCard.lapses,
                                    lastReviewedAt = if (shouldUpdateProgress) c.lastReviewedAt else existingCard.lastReviewedAt,
                                    updatedAt = now
                                )
                                cardEntities.add(updatedCard)
                                existingCardsByKey[key] = updatedCard
                                cardsUpdated++

                                if (c.frontImageFiles.isNotEmpty() || c.backImageFiles.isNotEmpty()) {
                                    cardImageDao.deleteByCardId(existingCard.id)
                                    c.frontImageFiles.forEachIndexed { imgIdx, fileName ->
                                        imageEntities.add(
                                            CardImageEntity(
                                                id = UUID.randomUUID().toString(),
                                                cardId = existingCard.id,
                                                side = CardSide.FRONT,
                                                fileName = fileName,
                                                sortOrder = imgIdx,
                                                createdAt = now
                                            )
                                        )
                                    }
                                    c.backImageFiles.forEachIndexed { imgIdx, fileName ->
                                        imageEntities.add(
                                            CardImageEntity(
                                                id = UUID.randomUUID().toString(),
                                                cardId = existingCard.id,
                                                side = CardSide.BACK,
                                                fileName = fileName,
                                                sortOrder = imgIdx,
                                                createdAt = now
                                            )
                                        )
                                    }
                                }

                                if (includeProgress && c.revLogs.isNotEmpty()) {
                                    val existingHistoryKeys = historyDao.getByCardOnce(existingCard.id)
                                        .map { it.reviewedAt to it.rating }
                                        .toSet()
                                    c.revLogs.forEach { rl ->
                                        if ((rl.reviewedAtMs to rl.rating) !in existingHistoryKeys) {
                                            historyEntities.add(
                                                ReviewHistoryEntity(
                                                    id = UUID.randomUUID().toString(),
                                                    cardId = existingCard.id,
                                                    deckId = deck.id,
                                                    rating = rl.rating,
                                                    previousIntervalDays = rl.previousIntervalDays,
                                                    newIntervalDays = rl.newIntervalDays,
                                                    dueAt = c.dueAt ?: (rl.reviewedAtMs + (rl.newIntervalDays * 86_400_000.0).toLong()),
                                                    difficultyAfter = rl.difficultyAfter,
                                                    stabilityAfter = rl.stabilityAfter,
                                                    reviewedAt = rl.reviewedAtMs,
                                                    sessionId = "apkg_import_${deck.id}"
                                                )
                                            )
                                            reviewsImported++
                                        }
                                    }
                                }
                                return@forEachIndexed
                            }
                            ApkgDuplicateStrategy.IMPORT_SEPARATE -> {
                                // Proceed to insert a new separate card below
                            }
                        }
                    }

                    val cardId = UUID.randomUUID().toString()
                    val detectedNew = CardTypeDetector.detect(
                        front = c.front,
                        back = c.back,
                        isClozeModel = ClozeParser.hasClozeSyntax(c.front)
                    )
                    val newCard = CardEntity(
                        id = cardId,
                        deckId = deck.id,
                        front = c.front,
                        back = c.back,
                        cardType = detectedNew.cardType,
                        typeMetadataJson = detectedNew.metadataJson,
                        cramDifficulty = if (includeProgress) c.cramDifficulty else CramDifficulty.NONE,
                        lastCramStudiedAt = if (includeProgress && c.cramDifficulty != CramDifficulty.NONE) c.lastReviewedAt else null,
                        status = if (includeProgress) c.status else CardStatus.NEW,
                        intervalDays = if (includeProgress) c.intervalDays else 0.0,
                        stability = if (includeProgress) c.stability else 0.0,
                        difficulty = if (includeProgress) c.difficulty else 5.0,
                        dueAt = if (includeProgress) c.dueAt else null,
                        reviewCount = if (includeProgress) c.reviewCount else 0,
                        correctCount = if (includeProgress) c.correctCount else 0,
                        lapses = if (includeProgress) c.lapses else 0,
                        lastReviewedAt = if (includeProgress) c.lastReviewedAt else null,
                        sortOrder = idx,
                        createdAt = now,
                        updatedAt = now
                    )
                    cardEntities.add(newCard)
                    if (existingCard == null) {
                        existingCardsByKey[key] = newCard
                    }
                    totalCards++

                    c.frontImageFiles.forEachIndexed { imgIdx, fileName ->
                        imageEntities.add(
                            CardImageEntity(
                                id = UUID.randomUUID().toString(),
                                cardId = cardId,
                                side = CardSide.FRONT,
                                fileName = fileName,
                                sortOrder = imgIdx,
                                createdAt = now
                            )
                        )
                    }
                    c.backImageFiles.forEachIndexed { imgIdx, fileName ->
                        imageEntities.add(
                            CardImageEntity(
                                id = UUID.randomUUID().toString(),
                                cardId = cardId,
                                side = CardSide.BACK,
                                fileName = fileName,
                                sortOrder = imgIdx,
                                createdAt = now
                            )
                        )
                    }
                    if (includeProgress) {
                        c.revLogs.forEach { rl ->
                            historyEntities.add(
                                ReviewHistoryEntity(
                                    id = UUID.randomUUID().toString(),
                                    cardId = cardId,
                                    deckId = deck.id,
                                    rating = rl.rating,
                                    previousIntervalDays = rl.previousIntervalDays,
                                    newIntervalDays = rl.newIntervalDays,
                                    dueAt = c.dueAt ?: (rl.reviewedAtMs + (rl.newIntervalDays * 86_400_000.0).toLong()),
                                    difficultyAfter = rl.difficultyAfter,
                                    stabilityAfter = rl.stabilityAfter,
                                    reviewedAt = rl.reviewedAtMs,
                                    sessionId = "apkg_import_${deck.id}"
                                )
                            )
                            reviewsImported++
                        }
                    }
                }
                cardEntities.chunked(500).forEach { cardDao.upsertAll(it) }
                if (imageEntities.isNotEmpty()) {
                    imageEntities.chunked(500).forEach { cardImageDao.upsertAll(it) }
                }
                if (historyEntities.isNotEmpty()) {
                    historyEntities.chunked(500).forEach { historyDao.upsertAll(it) }
                }
            }
        }
        val modeLabel = if (includeProgress) "with progress" else "without progress"
        logActivity(
            type = ActivityType.APKG_IMPORTED,
            itemName = firstDeckTitle,
            deckId = firstDeckId,
            details = "$totalCards added, $cardsUpdated updated ($modeLabel)"
        )
        notifyMutated()
        val note = if (includeProgress && reviewsImported == 0 && (totalCards > 0 || cardsUpdated > 0)) {
            "Anki scheduling intervals were mapped to FSRS; no revlog entries were present in this .apkg."
        } else if (includeProgress) {
            "Anki SM-2 ease & intervals were converted to FSRS scheduling."
        } else null
        return ApkgImportSummary(
            decksAdded = totalDecks,
            cardsAdded = totalCards,
            duplicatesSkipped = duplicatesSkipped,
            reviewsImported = reviewsImported,
            progressNote = note,
            cardsUpdated = cardsUpdated
        )
    }

    suspend fun renameDeck(deckId: String, newTitle: String) {
        if (newTitle.isNotBlank()) {
            deckDao.rename(deckId, newTitle.trim())
            notifyMutated()
        }
    }

    suspend fun toggleDeckFavorite(deckId: String, isFavorite: Boolean) {
        deckDao.setFavorite(deckId, isFavorite)
        notifyMutated()
    }
    suspend fun setDeckPinned(deckId: String, isPinned: Boolean) {
        deckDao.setPinned(deckId, isPinned)
        notifyMutated()
    }
    suspend fun setDeckArchived(deckId: String, isArchived: Boolean) {
        deckDao.setArchived(deckId, isArchived)
        notifyMutated()
    }
    suspend fun assignDeckCategory(deckId: String, categoryId: String?) {
        deckDao.assignCategory(deckId, categoryId)
        notifyMutated()
    }

    suspend fun softDeleteDeck(deckId: String): Long {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val allDecks = deckDao.getAllOnce()
            val scopeIds = DeckOrganizer.collectDescendantDeckIds(deckId, allDecks)
            scopeIds.forEach { id ->
                deckDao.setDeletedAt(id, now)
                cardDao.setDeletedAtForDeck(id, now)
            }
        }
        notifyMutated()
        return now
    }

    suspend fun restoreDeck(deckId: String) {
        db.withTransaction {
            val queue = ArrayDeque<String>()
            val visited = HashSet<String>()
            queue.add(deckId)
            visited.add(deckId)
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst()
                deckDao.setDeletedAt(id, null)
                cardDao.setDeletedAtForDeck(id, null)
                deckDao.setDeletedAtForParent(id, null)
                deckDao.getSubdecksOnce(id).forEach { child ->
                    if (visited.add(child.id)) queue.add(child.id)
                }
            }
        }
    }

    suspend fun permanentlyDeleteDeck(deckId: String) {
        deckDao.deleteById(deckId)
        val referenced = cardImageDao.getAllOnce().map { it.fileName }.toSet()
        imageStorage?.cleanupUnreferenced(referenced)
        notifyMutated()
    }

    suspend fun emptyTrash(): EmptyTrashResult {
        val result = db.withTransaction {
            val cardsRemoved = cardDao.permanentlyDeleteAllTrashed()
            val decksRemoved = deckDao.permanentlyDeleteAllTrashed()
            val categoriesRemoved = categoryDao.permanentlyDeleteAllTrashed()
            EmptyTrashResult(
                decksDeleted = decksRemoved,
                cardsDeleted = cardsRemoved,
                categoriesDeleted = categoriesRemoved
            )
        }
        val referenced = cardImageDao.getAllOnce().map { it.fileName }.toSet()
        imageStorage?.cleanupUnreferenced(referenced)
        notifyMutated()
        return result
    }

    suspend fun addCard(
        deckId: String,
        front: String,
        back: String,
        notes: String = "",
        explicitCardType: CardType? = null,
        manualOverride: Boolean = false,
        mcqMetadata: McqMetadata? = null
    ): CardEntity {
        val now = System.currentTimeMillis()
        val existingCount = cardDao.getByDeckOnce(deckId).size
        val trimmedFront = front.trim()
        val trimmedBack = back.trim()
        val trimmedNotes = notes.trim()
        val detection = CardTypeDetector.detect(
            front = trimmedFront,
            back = trimmedBack,
            notes = trimmedNotes,
            explicitCardType = explicitCardType,
            existingMetadataJson = CardTypeDetector.encodeMetadata(mcqMetadata, manualOverride),
            isClozeModel = explicitCardType == CardType.CLOZE || ClozeParser.hasClozeSyntax(trimmedFront),
            currentCardType = explicitCardType ?: CardType.BASIC,
            manualOverride = manualOverride,
            overrideMcqMetadata = mcqMetadata
        )
        val card = CardEntity(
            id = UUID.randomUUID().toString(),
            deckId = deckId,
            front = trimmedFront,
            back = trimmedBack,
            notes = trimmedNotes,
            cardType = detection.cardType,
            typeMetadataJson = detection.metadataJson,
            sortOrder = existingCount,
            createdAt = now,
            updatedAt = now
        )
        cardDao.upsert(card)
        logActivity(ActivityType.CARD_ADDED, card.front, deckId = deckId)
        notifyMutated()
        return card
    }

    suspend fun updateCardContent(
        card: CardEntity,
        newFront: String,
        newBack: String,
        newNotes: String = card.notes,
        newDeckId: String = card.deckId,
        resetScheduling: Boolean = false,
        explicitCardType: CardType? = null,
        manualOverride: Boolean? = null,
        mcqMetadata: McqMetadata? = null
    ) {
        val now = System.currentTimeMillis()
        val trimmedFront = newFront.trim()
        val trimmedBack = newBack.trim()
        val trimmedNotes = newNotes.trim()
        val resolvedManual = manualOverride ?: CardTypeDetector.isManualOverride(card.typeMetadataJson)
        val detection = CardTypeDetector.detect(
            front = trimmedFront,
            back = trimmedBack,
            notes = trimmedNotes,
            explicitCardType = explicitCardType,
            existingMetadataJson = card.typeMetadataJson,
            isClozeModel = (explicitCardType == CardType.CLOZE) || (!resolvedManual && explicitCardType == null && ClozeParser.hasClozeSyntax(trimmedFront)),
            currentCardType = explicitCardType ?: card.cardType,
            manualOverride = resolvedManual,
            overrideMcqMetadata = mcqMetadata
        )
        val updated = if (resetScheduling) {
            card.copy(
                deckId = newDeckId,
                front = trimmedFront,
                back = trimmedBack,
                notes = trimmedNotes,
                cardType = detection.cardType,
                typeMetadataJson = detection.metadataJson,
                status = CardStatus.NEW,
                difficulty = 5.0,
                stability = 0.0,
                intervalDays = 0.0,
                previousIntervalDays = 0.0,
                learningStepIndex = 0,
                reviewCount = 0,
                correctCount = 0,
                lapses = 0,
                lastReviewedAt = null,
                dueAt = null,
                updatedAt = now
            )
        } else {
            card.copy(
                deckId = newDeckId,
                front = trimmedFront,
                back = trimmedBack,
                notes = trimmedNotes,
                cardType = detection.cardType,
                typeMetadataJson = detection.metadataJson,
                updatedAt = now
            )
        }
        cardDao.upsert(updated)
        logActivity(ActivityType.CARD_EDITED, updated.front, deckId = newDeckId)
        notifyMutated()
    }

    suspend fun duplicateCard(card: CardEntity): CardEntity {
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val count = cardDao.getByDeckOnce(card.deckId).size
            val newId = UUID.randomUUID().toString()
            val copy = CardEntity(
                id = newId,
                deckId = card.deckId,
                front = card.front,
                back = card.back,
                notes = card.notes,
                categoryId = card.categoryId,
                cardType = card.cardType,
                typeMetadataJson = card.typeMetadataJson,
                sortOrder = count,
                createdAt = now,
                updatedAt = now
            )
            cardDao.upsert(copy)
            val imgs = cardImageDao.getByCardOnce(card.id)
            if (imgs.isNotEmpty()) {
                cardImageDao.upsertAll(
                    imgs.map {
                        it.copy(
                            id = UUID.randomUUID().toString(),
                            cardId = newId,
                            createdAt = now
                        )
                    }
                )
            }
            copy
        }
    }

    suspend fun attachImageToCard(cardId: String, side: CardSide, uri: Uri): CardImageEntity {
        val storage = imageStorage ?: error("Image storage unavailable")
        val fileName = storage.saveFromUri(uri)
        val existing = cardImageDao.getByCardOnce(cardId).filter { it.side == side }
        val entity = CardImageEntity(
            id = UUID.randomUUID().toString(),
            cardId = cardId,
            side = side,
            fileName = fileName,
            sortOrder = existing.size
        )
        cardImageDao.upsert(entity)
        notifyMutated()
        return entity
    }

    suspend fun removeCardImage(image: CardImageEntity) {
        cardImageDao.deleteById(image.id)
        val stillReferenced = cardImageDao.getAllOnce().any { it.fileName == image.fileName }
        if (!stillReferenced) {
            imageStorage?.deleteFile(image.fileName)
        }
        notifyMutated()
    }

    suspend fun toggleCardFavorite(cardId: String, isFavorite: Boolean) {
        cardDao.setFavorite(cardId, isFavorite)
        notifyMutated()
    }
    suspend fun recordCramPractice(cardId: String) {
        cardDao.recordCramPractice(cardId)
        notifyMutated()
    }
    suspend fun moveCardsToDeck(cardIds: List<String>, targetDeckId: String) {
        val distinctIds = cardIds.distinct()
        if (distinctIds.isEmpty() || targetDeckId.isBlank()) return
        val targetDeck = deckDao.getById(targetDeckId) ?: return
        if (targetDeck.deletedAt != null) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            distinctIds.chunked(500).forEach { chunk ->
                cardDao.moveCardsToDeck(chunk, targetDeckId, now)
                historyDao.moveCardsToDeck(chunk, targetDeckId)
            }
        }
        notifyMutated()
    }

    suspend fun softDeleteCards(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            cardIds.chunked(500).forEach { chunk ->
                cardDao.softDeleteCards(chunk, now)
            }
        }
        notifyMutated()
    }

    suspend fun softDeleteCard(cardId: String) {
        cardDao.setDeletedAt(cardId, System.currentTimeMillis())
        notifyMutated()
    }
    suspend fun restoreCard(cardId: String) {
        cardDao.setDeletedAt(cardId, null)
        notifyMutated()
    }
    suspend fun permanentlyDeleteCard(cardId: String) {
        cardDao.deleteById(cardId)
        val referenced = cardImageDao.getAllOnce().map { it.fileName }.toSet()
        imageStorage?.cleanupUnreferenced(referenced)
        notifyMutated()
    }

    suspend fun recordReview(
        card: CardEntity,
        rating: ReviewRating,
        settings: SchedulingSettings,
        sessionId: String,
        durationMs: Long = 0L
    ): UndoableAction.ReviewAction {
        val now = System.currentTimeMillis()
        val deck = deckDao.getById(card.deckId)
        val outcome = FsrsScheduler.schedule(card, rating, settings, now)
        val historyEntry = ReviewHistoryEntity(
            id = UUID.randomUUID().toString(),
            cardId = card.id,
            deckId = card.deckId,
            rating = rating,
            previousIntervalDays = card.intervalDays,
            newIntervalDays = outcome.intervalDays,
            dueAt = outcome.nextDueAt,
            difficultyAfter = outcome.updatedCard.difficulty,
            stabilityAfter = outcome.updatedCard.stability,
            reviewedAt = now,
            sessionId = sessionId,
            durationMs = durationMs
        )
        db.withTransaction {
            cardDao.upsert(outcome.updatedCard)
            deckDao.updateLastStudied(card.deckId, now)
            deck?.parentDeckId?.let { parentId -> deckDao.updateLastStudied(parentId, now) }
            historyDao.insert(historyEntry)
        }
        studyHook.onCardReviewed(outcome.updatedCard, rating)
        notifyMutated()
        return UndoableAction.ReviewAction(
            previousCardState = card,
            updatedCardState = outcome.updatedCard,
            previousDeckLastStudied = deck?.lastStudiedAt,
            newDeckLastStudied = now,
            historyEntry = historyEntry
        )
    }

    /**
     * Reverts [action] atomically. The whole action (including every child of a bulk [UndoableAction.Batch])
     * runs in ONE database transaction: either all of it is reverted or none of it is.
     */
    suspend fun applyUndo(action: UndoableAction): UndoApplyResult = applyUndoRedo(action, isUndo = true)

    /** Re-applies [action] atomically (see [applyUndo]). */
    suspend fun applyRedo(action: UndoableAction): UndoApplyResult = applyUndoRedo(action, isUndo = false)

    private suspend fun applyUndoRedo(action: UndoableAction, isUndo: Boolean): UndoApplyResult {
        val result = try {
            db.withTransaction {
                if (isUndo) UndoActionApplier.undo(action, undoStore) else UndoActionApplier.redo(action, undoStore)
            }
            UndoApplyResult.Applied
        } catch (e: UndoPreconditionException) {
            // Thrown inside the transaction, so nothing was written.
            UndoApplyResult.Failed(e.message ?: "This action can no longer be applied")
        }
        if (result is UndoApplyResult.Applied) notifyMutated()
        return result
    }

    private val undoStore: UndoStore = object : UndoStore {
        override suspend fun upsertCard(card: CardEntity) = cardDao.upsert(card)
        override suspend fun setDeckLastStudied(deckId: String, timestamp: Long?) {
            if (timestamp == null) deckDao.clearLastStudied(deckId) else deckDao.updateLastStudied(deckId, timestamp)
        }
        override suspend fun setHistoryDeletedAt(historyId: String, deletedAt: Long?) =
            historyDao.setDeletedAt(historyId, deletedAt)
        override suspend fun setDeckFavorite(deckId: String, favorite: Boolean) = deckDao.setFavorite(deckId, favorite)
        override suspend fun setCardFavorite(cardId: String, favorite: Boolean) = cardDao.setFavorite(cardId, favorite)
        override suspend fun restoreDeckTree(deckId: String) = restoreDeck(deckId)
        override suspend fun softDeleteDeckTree(deckId: String) { softDeleteDeck(deckId) }
        override suspend fun setCardDeletedAt(cardId: String, deletedAt: Long?) = cardDao.setDeletedAt(cardId, deletedAt)

        override suspend fun loadCards(ids: List<String>): List<CardEntity> =
            ids.chunked(UNDO_CHUNK).flatMap { cardDao.getByIdsOnce(it) }
        override suspend fun loadDecks(ids: List<String>): List<DeckEntity> =
            ids.chunked(UNDO_CHUNK).flatMap { deckDao.getByIds(it) }
        override suspend fun loadCategories(ids: List<String>): List<CategoryEntity> =
            ids.chunked(UNDO_CHUNK).flatMap { categoryDao.getByIdsOnce(it) }
        override suspend fun saveCards(cards: List<CardEntity>) =
            cards.chunked(UNDO_CHUNK).forEach { cardDao.upsertAll(it) }
        override suspend fun saveDecks(decks: List<DeckEntity>) =
            decks.chunked(UNDO_CHUNK).forEach { deckDao.upsertAll(it) }
        override suspend fun saveCategories(categories: List<CategoryEntity>) =
            categories.chunked(UNDO_CHUNK).forEach { categoryDao.upsertAll(it) }
        override suspend fun setHistoryDeck(historyIds: List<String>, deckId: String) =
            historyDao.setDeckForIds(historyIds, deckId)
        override suspend fun setImageSide(imageIds: List<String>, side: CardSide) =
            cardImageDao.setSideForIds(imageIds, side)
        override suspend fun loadAllDecksIncludingDeleted(): List<DeckEntity> = deckDao.getAllIncludingDeletedOnce()
    }

    // ------------------------------------------------------------------------------------------------
    // Undoable variants. Each one runs the EXISTING operation unchanged inside one outer transaction,
    // reading the affected rows before and after, and returns one exact, reversible UndoableAction
    // (or null when nothing changed). Callers record that action once, however many rows were touched.
    // ------------------------------------------------------------------------------------------------

    data class UndoCapture<T>(val result: T, val action: UndoableAction?)

    private class UndoSnapshot(
        val cards: List<CardEntity>,
        val decks: List<DeckEntity>,
        val categories: List<CategoryEntity>,
        val historyDecks: Map<String, String>,
        val imageSides: Map<String, CardSide>
    )

    private suspend fun loadUndoSnapshot(
        cardIds: List<String>,
        deckIds: List<String>,
        categoryIds: List<String>,
        trackLinks: Boolean
    ): UndoSnapshot {
        val cards = cardIds.chunked(UNDO_CHUNK).flatMap { cardDao.getByIdsOnce(it) }
        val decks = deckIds.chunked(UNDO_CHUNK).flatMap { deckDao.getByIds(it) }
        val categories = categoryIds.chunked(UNDO_CHUNK).flatMap { categoryDao.getByIdsOnce(it) }
        val history = if (trackLinks) {
            cardIds.chunked(UNDO_CHUNK).flatMap { historyDao.getDeckRefsForCardsOnce(it) }.associate { it.id to it.deckId }
        } else emptyMap()
        val images = if (trackLinks) {
            cardIds.chunked(UNDO_CHUNK).flatMap { cardImageDao.getByCardIdsOnce(it) }.associate { it.id to it.side }
        } else emptyMap()
        return UndoSnapshot(cards, decks, categories, history, images)
    }

    private suspend fun <T> captureUndo(
        description: String,
        cardIds: Collection<String> = emptyList(),
        deckIds: Collection<String> = emptyList(),
        categoryIds: Collection<String> = emptyList(),
        trackLinks: Boolean = false,
        block: suspend () -> T
    ): UndoCapture<T> = db.withTransaction {
        val cIds = cardIds.distinct()
        val dIds = deckIds.distinct()
        val catIds = categoryIds.distinct()
        val before = loadUndoSnapshot(cIds, dIds, catIds, trackLinks)
        val result = block()
        val after = loadUndoSnapshot(cIds, dIds, catIds, trackLinks)
        UndoCapture(
            result,
            UndoChangeBuilder.build(
                description = description,
                cardsBefore = before.cards, cardsAfter = after.cards,
                decksBefore = before.decks, decksAfter = after.decks,
                categoriesBefore = before.categories, categoriesAfter = after.categories,
                historyDeckBefore = before.historyDecks, historyDeckAfter = after.historyDecks,
                imageSideBefore = before.imageSides, imageSideAfter = after.imageSides
            )
        )
    }

    suspend fun moveCardsToDeckUndoable(cardIds: List<String>, targetDeckId: String): UndoableAction? {
        val ids = cardIds.distinct()
        if (ids.isEmpty()) return null
        return captureUndo(
            description = "Move ${ids.size} flashcard${if (ids.size == 1) "" else "s"}",
            cardIds = ids,
            trackLinks = true
        ) { moveCardsToDeck(ids, targetDeckId) }.action
    }

    suspend fun moveDecksToParentUndoable(deckIds: List<String>, newParentDeckId: String?): UndoCapture<Int> {
        val ids = deckIds.distinct()
        return captureUndo(
            description = "Move ${ids.size} deck${if (ids.size == 1) "" else "s"}",
            deckIds = ids
        ) { moveDecksToParent(ids, newParentDeckId) }
    }

    suspend fun moveSubdeckUndoable(deckId: String, newParentDeckId: String?): UndoCapture<Boolean> =
        captureUndo(description = "Move deck", deckIds = listOf(deckId)) { moveSubdeck(deckId, newParentDeckId) }

    /** Soft-deletes the decks (and their subtrees and cards) and returns one exact undo step. */
    suspend fun softDeleteDecksUndoable(deckIds: List<String>): UndoableAction? {
        val roots = deckIds.distinct()
        if (roots.isEmpty()) return null
        return db.withTransaction {
            val allDecks = deckDao.getAllOnce()
            val scope = LinkedHashSet<String>()
            roots.forEach { scope.addAll(DeckOrganizer.collectDescendantDeckIds(it, allDecks)) }
            val cardIds = scope.toList().chunked(UNDO_CHUNK)
                .flatMap { cardDao.getByDeckIdsIncludingDeletedOnce(it) }
                .map { it.id }
            captureUndo(
                description = "Move ${roots.size} deck${if (roots.size == 1) "" else "s"} to Trash",
                cardIds = cardIds,
                deckIds = scope.toList()
            ) { softDeleteDecks(roots) }.action
        }
    }

    /** Soft-deletes the cards and returns one exact undo step. */
    suspend fun softDeleteCardsUndoable(cardIds: List<String>): UndoableAction? {
        val ids = cardIds.distinct()
        if (ids.isEmpty()) return null
        return captureUndo(
            description = "Move ${ids.size} flashcard${if (ids.size == 1) "" else "s"} to Trash",
            cardIds = ids
        ) { softDeleteCardsBatch(ids) }.action
    }

    suspend fun swapCardsFrontAndBackUndoable(cardIds: List<String>): UndoCapture<Int> {
        val ids = cardIds.distinct()
        return captureUndo(
            description = "Swap front & back of ${ids.size} flashcard${if (ids.size == 1) "" else "s"}",
            cardIds = ids,
            trackLinks = true
        ) { swapCardsFrontAndBack(ids) }
    }

    suspend fun swapDeckTreeFrontAndBackUndoable(rootDeckId: String): UndoCapture<Int> = db.withTransaction {
        val ids = getAllCardsInScope(rootDeckId).map { it.id }
        captureUndo(
            description = "Swap front & back of ${ids.size} flashcard${if (ids.size == 1) "" else "s"}",
            cardIds = ids,
            trackLinks = true
        ) { swapCardsFrontAndBack(ids) }
    }

    suspend fun swapCardImagesSideUndoable(cardId: String): UndoableAction? =
        captureUndo(description = "Swap card images", cardIds = listOf(cardId), trackLinks = true) {
            swapCardImagesSide(cardId)
        }.action

    suspend fun updateCardContentUndoable(
        card: CardEntity,
        newFront: String,
        newBack: String,
        newNotes: String = card.notes,
        newDeckId: String = card.deckId,
        resetScheduling: Boolean = false,
        explicitCardType: CardType? = null,
        manualOverride: Boolean? = null,
        mcqMetadata: McqMetadata? = null
    ): UndoableAction? = captureUndo(
        description = "Edit flashcard",
        cardIds = listOf(card.id),
        trackLinks = true
    ) {
        updateCardContent(card, newFront, newBack, newNotes, newDeckId, resetScheduling, explicitCardType, manualOverride, mcqMetadata)
    }.action

    suspend fun assignDeckCategoryUndoable(deckId: String, categoryId: String?): UndoableAction? =
        captureUndo(description = "Change deck category", deckIds = listOf(deckId)) {
            assignDeckCategory(deckId, categoryId)
        }.action

    suspend fun renameDeckUndoable(deckId: String, newTitle: String): UndoableAction? =
        captureUndo(description = "Rename deck", deckIds = listOf(deckId)) { renameDeck(deckId, newTitle) }.action

    suspend fun updateDeckOrdersUndoable(orderedDeckIds: List<String>): UndoableAction? =
        captureUndo(description = "Reorder decks", deckIds = orderedDeckIds) { updateDeckOrders(orderedDeckIds) }.action

    suspend fun renameCategoryUndoable(categoryId: String, newName: String): UndoableAction? =
        captureUndo(description = "Rename category", categoryIds = listOf(categoryId)) {
            renameCategory(categoryId, newName)
        }.action

    /** Soft-deletes a category (clearing it from its decks) as one exact undo step. */
    suspend fun softDeleteCategoryUndoable(categoryId: String): UndoableAction? = db.withTransaction {
        val deckIds = deckDao.getAllIncludingDeletedOnce().filter { it.categoryId == categoryId }.map { it.id }
        captureUndo(
            description = "Delete category",
            deckIds = deckIds,
            categoryIds = listOf(categoryId)
        ) { softDeleteCategory(categoryId) }.action
    }

    /**
     * Manually (re)classifies cards. [target] FLASHCARDS => BASIC (or CLOZE when the front has cloze
     * syntax), MCQ => MULTIPLE_CHOICE, null => automatic detection (clears the manual override).
     * Only the type fields change; FSRS state, review history, images and favorites are untouched.
     */
    suspend fun classifyCardsUndoable(cardIds: List<String>, target: StudyContentType?): UndoCapture<Int> {
        val ids = cardIds.distinct()
        val label = when (target) {
            StudyContentType.FLASHCARDS -> "Flashcard"
            StudyContentType.MCQ -> "MCQ"
            null -> "Auto-detect"
        }
        return captureUndo(
            description = "Set type to $label for ${ids.size} card${if (ids.size == 1) "" else "s"}",
            cardIds = ids
        ) { classifyCards(ids, target) }
    }

    private suspend fun classifyCards(cardIds: List<String>, target: StudyContentType?): Int {
        var changed = 0
        db.withTransaction {
            cardIds.distinct().chunked(UNDO_CHUNK).forEach { chunk ->
                val cards = cardDao.getByIdsOnce(chunk).filter { it.deletedAt == null }
                val reclassified = cards.map { card ->
                    card to when (target) {
                        StudyContentType.MCQ -> CardTypeDetector.classifyManually(card, CardType.MULTIPLE_CHOICE)
                        StudyContentType.FLASHCARDS -> CardTypeDetector.classifyManually(
                            card,
                            if (ClozeParser.hasClozeSyntax(card.front)) CardType.CLOZE else CardType.BASIC
                        )
                        null -> {
                            val detection = CardTypeDetector.detect(
                                front = card.front,
                                back = card.back,
                                notes = card.notes,
                                existingMetadataJson = card.typeMetadataJson,
                                isClozeModel = ClozeParser.hasClozeSyntax(card.front),
                                currentCardType = card.cardType,
                                manualOverride = false
                            )
                            card.copy(
                                cardType = detection.cardType,
                                typeMetadataJson = detection.metadataJson,
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    }
                }
                // Only write cards whose type or type metadata actually changes.
                val updated = reclassified
                    .filter { (old, new) -> old.cardType != new.cardType || old.typeMetadataJson != new.typeMetadataJson }
                    .map { it.second }
                if (updated.isNotEmpty()) {
                    cardDao.upsertAll(updated)
                    changed += updated.size
                }
            }
        }
        if (changed > 0) notifyMutated()
        return changed
    }

    suspend fun clearReviewHistory(retainScheduling: Boolean) {
        db.withTransaction {
            historyDao.softDeleteAll(System.currentTimeMillis())
            if (!retainScheduling) {
                val allCards = cardDao.getAllOnce()
                val reset = allCards.map {
                    it.copy(
                        cramDifficulty = CramDifficulty.NONE,
                        status = CardStatus.NEW,
                        difficulty = 5.0,
                        stability = 0.0,
                        intervalDays = 0.0,
                        previousIntervalDays = 0.0,
                        learningStepIndex = 0,
                        reviewCount = 0,
                        correctCount = 0,
                        lapses = 0,
                        lastReviewedAt = null,
                        dueAt = null
                    )
                }
                cardDao.upsertAll(reset)
            }
        }
    }

    suspend fun createCategory(name: String, parentCategoryId: String? = null): CategoryEntity {
        val now = System.currentTimeMillis()
        val category = CategoryEntity(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            parentCategoryId = parentCategoryId,
            createdAt = now,
            updatedAt = now
        )
        categoryDao.upsert(category)
        notifyMutated()
        return category
    }

    suspend fun renameCategory(categoryId: String, newName: String) {
        if (newName.isNotBlank()) categoryDao.rename(categoryId, newName.trim())
    }

    suspend fun softDeleteCategory(categoryId: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            deckDao.clearCategoryFromDecks(categoryId, now)
            categoryDao.setDeletedAt(categoryId, now)
        }
        notifyMutated()
    }
    suspend fun restoreCategory(categoryId: String) {
        categoryDao.setDeletedAt(categoryId, null)
        notifyMutated()
    }
    suspend fun permanentlyDeleteCategory(categoryId: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            deckDao.clearCategoryFromDecks(categoryId, now)
            categoryDao.permanentlyDelete(categoryId)
        }
        notifyMutated()
    }

    suspend fun searchAll(query: String): GlobalSearchResults = withContext(Dispatchers.Default) {
        val q = query.trim()
        if (q.isBlank()) return@withContext GlobalSearchResults()
        val statsMap = DeckOrganizer.computeHierarchicalDeckStatsFromAggregates(
            allDecks = deckDao.getAllOnce(),
            aggregates = cardDao.getDeckCardAggregatesOnce(),
            allCategories = categoryDao.getAllOnce()
        )
        val matchedDecks = statsMap.values
            .filter { d ->
                d.deck.title.contains(q, ignoreCase = true) ||
                    d.deck.description.contains(q, ignoreCase = true) ||
                    (d.deck.sourceUrl?.contains(q, ignoreCase = true) == true) ||
                    (d.categoryName?.contains(q, ignoreCase = true) == true)
            }
            .sortedWith(compareByDescending<DeckWithStats> { it.deck.isFavorite }.thenBy { it.deck.title.lowercase() })
        GlobalSearchResults(
            decks = matchedDecks,
            cards = cardDao.searchCards(q),
            categories = categoryDao.search(q)
        )
    }

    suspend fun exportDecks(
        format: ExportFormat,
        deckIds: Set<String>?,
        outputStream: OutputStream,
        includeProgress: Boolean = true
    ): String {
        val expandedIds = if (deckIds == null) {
            null
        } else {
            val allDecks = deckDao.getAllOnce()
            val set = LinkedHashSet<String>()
            deckIds.forEach { id ->
                set.addAll(DeckOrganizer.collectDescendantDeckIds(id, allDecks))
            }
            set
        }

        val targetDecks = if (expandedIds == null) {
            deckDao.getAllOnce()
        } else {
            deckDao.getByIds(expandedIds.toList())
        }
        val targetIds = targetDecks.map { it.id }
        val cards = if (targetIds.isEmpty()) emptyList() else cardDao.getByDeckIdsOnce(targetIds)
        val cardsByDeck = cards.groupBy { it.deckId }

        if (format == ExportFormat.APKG) {
            val dir = cacheDir ?: error("Cache directory unavailable")
            val cardIds = cards.map { it.id }
            val imagesByCard = if (cardIds.isEmpty()) emptyMap() else {
                cardImageDao.getByCardIdsOnce(cardIds).groupBy { it.cardId }
            }
            val historyByCard = if (includeProgress && cardIds.isNotEmpty()) {
                historyDao.getAllOnce().filter { it.cardId in cardIds.toSet() }.groupBy { it.cardId }
            } else emptyMap()
            val catById = categoryDao.getAllOnce().associate { it.id to it.name }
            val categoryNamesByDeckId = targetDecks.mapNotNull { d ->
                d.categoryId?.let { cid -> catById[cid]?.let { name -> d.id to name } }
            }.toMap()
            val summary = apkgManager.exportToApkg(
                decks = targetDecks,
                cardsByDeck = cardsByDeck,
                imagesByCard = imagesByCard,
                imageStorage = imageStorage,
                cacheDir = dir,
                outputStream = outputStream,
                includeProgress = includeProgress,
                historyByCard = historyByCard,
                categoryNamesByDeckId = categoryNamesByDeckId
            )
            val modeText = if (includeProgress) "with progress" else "without progress"
            logActivity(
                type = ActivityType.APKG_EXPORTED,
                itemName = targetDecks.firstOrNull()?.title ?: "Collection",
                deckId = targetDecks.firstOrNull()?.id,
                details = "${summary.cardCount} card(s) ($modeText)"
            )
            return "Exported ${summary.deckCount} deck(s), ${summary.cardCount} card(s) ($modeText) to .apkg"
        }

        val count = deckExporter.exportTextFormat(format, targetDecks, cardsByDeck, outputStream)
        return "Exported ${targetDecks.size} deck(s), $count card(s) to ${format.label}" 
    }

    suspend fun exportAllToApkj(outputStream: OutputStream): ApkjManifest {
        val payload = ApkjPayload(
            categories = categoryDao.getAllOnce(),
            decks = deckDao.getAllOnce(),
            cards = cardDao.getAllOnce(),
            cardImages = cardImageDao.getAllOnce(),
            reviewHistory = historyDao.getAllOnce(),
            settings = settingsDao.getAllOnce()
        )
        return backupManager.writeArchive(payload, ExportScope.FULL, outputStream, imageStorage)
    }

    suspend fun exportDecksToApkj(deckIds: Set<String>, outputStream: OutputStream): ApkjManifest {
        val idList = deckIds.toList()
        val decks = deckDao.getByIds(idList)
        val catIds = decks.mapNotNull { it.categoryId }.toSet()
        val categories = categoryDao.getAllOnce().filter { it.id in catIds }
        val cards = cardDao.getByDeckIdsOnce(idList)
        val cardIds = cards.map { it.id }.toSet()
        val payload = ApkjPayload(
            categories = categories,
            decks = decks,
            cards = cards,
            cardImages = cardImageDao.getAllOnce().filter { it.cardId in cardIds },
            reviewHistory = historyDao.getByDeckIdsOnce(idList),
            settings = emptyList()
        )
        return backupManager.writeArchive(payload, ExportScope.SELECTED_DECKS, outputStream, imageStorage)
    }

    fun inspectApkj(inputStream: InputStream): ApkjInspectResult =
        backupManager.readArchive(inputStream, imageStorage)

    suspend fun restoreFromPayload(
        payload: ApkjPayload,
        selectedDeckIds: Set<String>? = null,
        restoreSettings: Boolean = true
    ): ApkjRestoreSummary {
        val scoped = if (selectedDeckIds != null) {
            backupManager.filterPayloadForDecks(payload, selectedDeckIds)
        } else {
            payload
        }

        return db.withTransaction {
            val existingCatIds = categoryDao.getAllOnce().map { it.id }.toSet()
            val newCats = scoped.categories.filter { it.id !in existingCatIds }
            categoryDao.insertIgnore(scoped.categories)

            val existingDeckIds = deckDao.getAllOnce().map { it.id }.toSet()
            val newDecks = scoped.decks.filter { it.id !in existingDeckIds }
            val skippedDecks = scoped.decks.size - newDecks.size
            deckDao.insertIgnore(newDecks)

            val newDeckIds = newDecks.map { it.id }.toSet()
            val cardsToInsert = scoped.cards.filter { it.deckId in newDeckIds }
            cardsToInsert.chunked(500).forEach { cardDao.insertIgnore(it) }

            val cardIds = cardsToInsert.map { it.id }.toSet()
            val imgs = scoped.cardImages.filter { it.cardId in cardIds }
            imgs.chunked(500).forEach { cardImageDao.insertIgnore(it) }

            val historyToInsert = scoped.reviewHistory.filter { it.deckId in newDeckIds }
            historyToInsert.chunked(500).forEach { historyDao.insertIgnore(it) }

            if (restoreSettings && scoped.settings.isNotEmpty()) {
                settingsDao.insertIgnore(scoped.settings)
            }

            ApkjRestoreSummary(
                decksAdded = newDecks.size,
                decksSkippedDuplicate = skippedDecks,
                cardsAdded = cardsToInsert.size,
                historyEntriesRestored = historyToInsert.size,
                categoriesAdded = newCats.size
            )
        }
    }

    suspend fun getSettingValue(key: String): String? = settingsDao.getValue(key)

    suspend fun setSetting(key: String, value: String) {
        settingsDao.set(AppSettingsEntity(key, value))
        if (!key.startsWith("gdrive_")) {
            notifyMutated()
        }
    }

    suspend fun getLocalDataSummary(): LocalDataSummary {
        val decks = deckDao.getAllOnce()
        val cards = cardDao.getAllOnce()
        val history = historyDao.getAllOnce()
        val latestDeck = deckDao.getLatestUpdatedAt() ?: 0L
        val latestCard = cardDao.getLatestUpdatedAt() ?: 0L
        val latestReview = historyDao.getLatestReviewedAt() ?: 0L
        return LocalDataSummary(
            deckCount = decks.size,
            cardCount = cards.size,
            reviewCount = history.size,
            latestActivityAt = maxOf(latestDeck, latestCard, latestReview)
        )
    }


    suspend fun exportAllToApkgWithMetadata(
        targetApkgFile: File,
        targetMetaFile: File
    ): RushSyncMetadata {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val now = System.currentTimeMillis()
        val categories = categoryDao.getAllOnce()
        val decks = deckDao.getAllOnce()
        val cards = cardDao.getAllOnce()
        val cardImages = cardImageDao.getAllOnce()
        val reviewHistory = historyDao.getAllOnce()
        val settings = settingsDao.getAllOnce().filterNot { it.key.startsWith("gdrive_") }
        val activityLogs = activityLogDao.getAllOnce()

        val payload = RushSyncPayload(
            categories = categories,
            decks = decks,
            cards = cards,
            cardImages = cardImages,
            reviewHistory = reviewHistory,
            settings = settings,
            activityLogs = activityLogs
        )
        val payloadSha = RushSyncMetadata.computePayloadSha256(payload)
        val embeddedMeta = RushSyncMetadata(
            exportedAt = now,
            deckCount = decks.size,
            cardCount = cards.size,
            historyCount = reviewHistory.size,
            payloadSha256 = payloadSha,
            apkgSha256 = "",
            payload = payload
        )
        val embeddedJson = RushSyncMetadata.encode(embeddedMeta)

        val cardsByDeck = cards.groupBy { it.deckId }
        val imagesByCard = cardImages.groupBy { it.cardId }
        val historyByCard = reviewHistory.groupBy { it.cardId }

        val tempApkg = File(targetApkgFile.parentFile ?: dir, "${targetApkgFile.name}.tmp")
        java.io.BufferedOutputStream(FileOutputStream(tempApkg), 65_536).use { fos ->
            val catById = categories.associate { it.id to it.name }
            val categoryNamesByDeckId = decks.mapNotNull { d ->
                d.categoryId?.let { cid -> catById[cid]?.let { name -> d.id to name } }
            }.toMap()
            apkgManager.exportToApkg(
                decks = decks,
                cardsByDeck = cardsByDeck,
                imagesByCard = imagesByCard,
                imageStorage = imageStorage,
                cacheDir = dir,
                outputStream = fos,
                includeProgress = true,
                historyByCard = historyByCard,
                embeddedRushMetaJson = embeddedJson,
                categoryNamesByDeckId = categoryNamesByDeckId
            )
        }
        val apkgSha = RushSyncMetadata.sha256Hex(tempApkg)
        if (targetApkgFile.exists()) targetApkgFile.delete()
        if (!tempApkg.renameTo(targetApkgFile)) {
            tempApkg.copyTo(targetApkgFile, overwrite = true)
            tempApkg.delete()
        }

        val finalMeta = embeddedMeta.copy(apkgSha256 = apkgSha)
        val tempMeta = File(targetMetaFile.parentFile ?: dir, "${targetMetaFile.name}.tmp")
        tempMeta.writeText(RushSyncMetadata.encode(finalMeta), Charsets.UTF_8)
        if (targetMetaFile.exists()) targetMetaFile.delete()
        if (!tempMeta.renameTo(targetMetaFile)) {
            tempMeta.copyTo(targetMetaFile, overwrite = true)
            tempMeta.delete()
        }
        return finalMeta
    }

    fun validateAndInspectApkgBackup(
        apkgFile: File,
        companionMetaFile: File?
    ): ValidatedApkgBackup {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val inspection = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
            apkgManager.inspectApkgArchive(it, dir)
        }
        val actualApkgSha = RushSyncMetadata.sha256Hex(apkgFile)
        val rushMeta = when {
            companionMetaFile != null && companionMetaFile.exists() -> {
                val decoded = RushSyncMetadata.decode(companionMetaFile.readText(Charsets.UTF_8))
                if (decoded.apkgSha256.isNotBlank()) {
                    require(decoded.apkgSha256 == actualApkgSha) {
                        "APKG checksum mismatch against companion metadata."
                    }
                }
                decoded
            }
            !inspection.embeddedRushMetaJson.isNullOrBlank() -> {
                RushSyncMetadata.decode(inspection.embeddedRushMetaJson)
            }
            else -> null
        }
        return ValidatedApkgBackup(
            inspection = inspection,
            rushMetadata = rushMeta,
            apkgSha256 = actualApkgSha
        )
    }

    suspend fun restoreFromApkgSyncBackup(
        apkgFile: File,
        rushMetadata: RushSyncMetadata?,
        replaceExisting: Boolean = true
    ): ApkjRestoreSummary {
        val dir = cacheDir ?: error("Cache directory unavailable")
        if (rushMetadata != null) {
            imageStorage?.let { storage ->
                java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
                    apkgManager.extractNamedMediaToStorage(it, storage, dir)
                }
            }
            return restoreFromRushSyncPayload(rushMetadata.payload, replaceExisting = replaceExisting)
        } else {
            val summary = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
                importApkg(it, includeProgress = true)
            }
            return ApkjRestoreSummary(
                decksAdded = summary.decksAdded,
                cardsAdded = summary.cardsAdded,
                decksSkippedDuplicate = summary.duplicatesSkipped,
                historyEntriesRestored = summary.reviewsImported,
                categoriesAdded = 0
            )
        }
    }

    suspend fun restoreFromRushSyncPayload(
        payload: RushSyncPayload,
        replaceExisting: Boolean = true
    ): ApkjRestoreSummary {
        val summary = db.withTransaction {
            val userSettings = payload.settings.filterNot { it.key.startsWith("gdrive_") }
            if (replaceExisting) {
                historyDao.deleteAll()
                cardImageDao.deleteAll()
                cardDao.deleteAll()
                deckDao.deleteAll()
                categoryDao.deleteAll()
                activityLogDao.clearAll()

                categoryDao.upsertAll(payload.categories)
                deckDao.upsertAll(payload.decks)
                payload.cards.chunked(500).forEach { cardDao.upsertAll(it) }
                payload.cardImages.chunked(500).forEach { cardImageDao.upsertAll(it) }
                payload.reviewHistory.chunked(500).forEach { historyDao.upsertAll(it) }
                if (userSettings.isNotEmpty()) {
                    settingsDao.upsertAll(userSettings)
                }
                if (payload.activityLogs.isNotEmpty()) {
                    payload.activityLogs.chunked(500).forEach { activityLogDao.upsertAll(it) }
                }

                ApkjRestoreSummary(
                    decksAdded = payload.decks.size,
                    decksSkippedDuplicate = 0,
                    cardsAdded = payload.cards.size,
                    historyEntriesRestored = payload.reviewHistory.size,
                    categoriesAdded = payload.categories.size
                )
            } else {
                val existingCats = categoryDao.getAllOnce().map { it.id }.toSet()
                val existingDecks = deckDao.getAllOnce().associateBy { it.id }
                val existingCards = cardDao.getAllOnce().associateBy { it.id }
                val existingHistoryIds = historyDao.getAllOnce().map { it.id }.toSet()

                val newCats = payload.categories.filter { it.id !in existingCats }
                categoryDao.insertIgnore(payload.categories)

                val decksToInsert = payload.decks.filter { it.id !in existingDecks }
                val decksToUpdate = payload.decks.filter { incoming ->
                    val cur = existingDecks[incoming.id]
                    cur != null && incoming.updatedAt > cur.updatedAt
                }
                if (decksToInsert.isNotEmpty()) deckDao.insertIgnore(decksToInsert)
                if (decksToUpdate.isNotEmpty()) deckDao.upsertAll(decksToUpdate)

                val cardsToInsert = payload.cards.filter { it.id !in existingCards }
                val cardsToUpdate = payload.cards.filter { incoming ->
                    val cur = existingCards[incoming.id]
                    cur != null && incoming.updatedAt > cur.updatedAt
                }
                cardsToInsert.chunked(500).forEach { cardDao.insertIgnore(it) }
                cardsToUpdate.chunked(500).forEach { cardDao.upsertAll(it) }

                payload.cardImages.chunked(500).forEach { cardImageDao.insertIgnore(it) }

                val newHistory = payload.reviewHistory.filter { it.id !in existingHistoryIds }
                newHistory.chunked(500).forEach { historyDao.insertIgnore(it) }

                if (userSettings.isNotEmpty()) {
                    settingsDao.insertIgnore(userSettings)
                }
                if (payload.activityLogs.isNotEmpty()) {
                    payload.activityLogs.chunked(500).forEach { activityLogDao.insertIgnore(it) }
                }

                ApkjRestoreSummary(
                    decksAdded = decksToInsert.size,
                    decksSkippedDuplicate = payload.decks.size - decksToInsert.size,
                    cardsAdded = cardsToInsert.size,
                    historyEntriesRestored = newHistory.size,
                    categoriesAdded = newCats.size
                )
            }
        }
        return summary
    }

    suspend fun exportAllToApkjFile(targetFile: File): ApkjManifest {
        val tempFile = File(targetFile.parentFile ?: cacheDir, "${targetFile.name}.tmp")
        val payload = ApkjPayload(
            categories = categoryDao.getAllOnce(),
            decks = deckDao.getAllOnce(),
            cards = cardDao.getAllOnce(),
            cardImages = cardImageDao.getAllOnce(),
            reviewHistory = historyDao.getAllOnce(),
            settings = settingsDao.getAllOnce().filterNot { it.key.startsWith("gdrive_") }
        )
        val manifest = FileOutputStream(tempFile).use { fos ->
            backupManager.writeArchive(payload, ExportScope.FULL, fos, imageStorage)
        }
        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        return manifest
    }

    suspend fun clearStudyActivityDisplay() {
        deckDao.clearStudyActivityDisplay(System.currentTimeMillis())
        activityLogDao.clearAll()
    }

    suspend fun updateDeckOrders(orderedDeckIds: List<String>) {
        if (orderedDeckIds.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            orderedDeckIds.forEachIndexed { idx, id ->
                deckDao.updateSortOrder(id, idx, now)
            }
        }
        onDataMutated?.invoke()
    }

    suspend fun swapCardImagesSide(cardId: String) {
        val imgs = cardImageDao.getByCardOnce(cardId)
        if (imgs.isEmpty()) return
        db.withTransaction {
            imgs.forEach { img ->
                cardImageDao.upsert(
                    img.copy(side = if (img.side == CardSide.FRONT) CardSide.BACK else CardSide.FRONT)
                )
            }
        }
        onDataMutated?.invoke()
    }

    suspend fun swapCardsFrontAndBack(cardIds: List<String>): Int {
        if (cardIds.isEmpty()) return 0
        val now = System.currentTimeMillis()
        var swappedCount = 0
        db.withTransaction {
            val cards = cardIds.mapNotNull { cardDao.getById(it) }.filter { it.deletedAt == null }
            if (cards.isEmpty()) return@withTransaction
            val updatedCards = cards.map { card ->
                card.copy(
                    front = card.back,
                    back = card.front,
                    updatedAt = now
                )
            }
            cardDao.upsertAll(updatedCards)
            val imgs = cardImageDao.getByCardIdsOnce(cards.map { it.id })
            if (imgs.isNotEmpty()) {
                val flippedImgs = imgs.map { img ->
                    img.copy(side = if (img.side == CardSide.FRONT) CardSide.BACK else CardSide.FRONT)
                }
                cardImageDao.upsertAll(flippedImgs)
            }
            swappedCount = updatedCards.size
        }
        if (swappedCount > 0) onDataMutated?.invoke()
        return swappedCount
    }

    suspend fun swapDeckTreeFrontAndBack(rootDeckId: String): Int {
        val cards = getAllCardsInScope(rootDeckId)
        return swapCardsFrontAndBack(cards.map { it.id })
    }

    suspend fun restoreFullBackup(
        payload: ApkjPayload,
        replaceExisting: Boolean = true
    ): ApkjRestoreSummary {
        return db.withTransaction {
            val userSettings = payload.settings.filterNot { it.key.startsWith("gdrive_") }
            if (replaceExisting) {
                historyDao.deleteAll()
                cardImageDao.deleteAll()
                cardDao.deleteAll()
                deckDao.deleteAll()
                categoryDao.deleteAll()

                categoryDao.upsertAll(payload.categories)
                deckDao.upsertAll(payload.decks)
                payload.cards.chunked(500).forEach { cardDao.upsertAll(it) }
                payload.cardImages.chunked(500).forEach { cardImageDao.upsertAll(it) }
                payload.reviewHistory.chunked(500).forEach { historyDao.upsertAll(it) }
                if (userSettings.isNotEmpty()) {
                    settingsDao.upsertAll(userSettings)
                }

                ApkjRestoreSummary(
                    decksAdded = payload.decks.size,
                    decksSkippedDuplicate = 0,
                    cardsAdded = payload.cards.size,
                    historyEntriesRestored = payload.reviewHistory.size,
                    categoriesAdded = payload.categories.size
                )
            } else {
                val existingCats = categoryDao.getAllOnce().map { it.id }.toSet()
                val existingDecks = deckDao.getAllOnce().associateBy { it.id }
                val existingCards = cardDao.getAllOnce().associateBy { it.id }
                val existingHistoryIds = historyDao.getAllOnce().map { it.id }.toSet()

                val newCats = payload.categories.filter { it.id !in existingCats }
                categoryDao.insertIgnore(payload.categories)

                val decksToInsert = payload.decks.filter { it.id !in existingDecks }
                val decksToUpdate = payload.decks.filter { incoming ->
                    val cur = existingDecks[incoming.id]
                    cur != null && incoming.updatedAt > cur.updatedAt
                }
                if (decksToInsert.isNotEmpty()) deckDao.insertIgnore(decksToInsert)
                if (decksToUpdate.isNotEmpty()) deckDao.upsertAll(decksToUpdate)

                val cardsToInsert = payload.cards.filter { it.id !in existingCards }
                val cardsToUpdate = payload.cards.filter { incoming ->
                    val cur = existingCards[incoming.id]
                    cur != null && incoming.updatedAt > cur.updatedAt
                }
                cardsToInsert.chunked(500).forEach { cardDao.insertIgnore(it) }
                cardsToUpdate.chunked(500).forEach { cardDao.upsertAll(it) }

                payload.cardImages.chunked(500).forEach { cardImageDao.insertIgnore(it) }

                val newHistory = payload.reviewHistory.filter { it.id !in existingHistoryIds }
                newHistory.chunked(500).forEach { historyDao.insertIgnore(it) }

                if (userSettings.isNotEmpty()) {
                    settingsDao.insertIgnore(userSettings)
                }

                ApkjRestoreSummary(
                    decksAdded = decksToInsert.size,
                    decksSkippedDuplicate = payload.decks.size - decksToInsert.size,
                    cardsAdded = cardsToInsert.size,
                    historyEntriesRestored = newHistory.size,
                    categoriesAdded = newCats.size
                )
            }
        }
    }
}

data class EmptyTrashResult(
    val decksDeleted: Int,
    val cardsDeleted: Int,
    val categoriesDeleted: Int
)

data class LocalDataSummary(
    val deckCount: Int,
    val cardCount: Int,
    val reviewCount: Int,
    val latestActivityAt: Long
)

data class GlobalSearchResults(
    val decks: List<DeckWithStats> = emptyList(),
    val cards: List<CardSearchHit> = emptyList(),
    val categories: List<CategoryEntity> = emptyList()
)

data class ValidatedApkgBackup(
    val inspection: ApkgArchiveInspection,
    val rushMetadata: RushSyncMetadata?,
    val apkgSha256: String
)
