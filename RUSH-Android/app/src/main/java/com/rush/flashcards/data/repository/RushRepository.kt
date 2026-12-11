package com.rush.flashcards.data.repository

import androidx.room.withTransaction
import com.rush.flashcards.data.backup.*
import com.rush.flashcards.data.importer.ImportedStudySet
import com.rush.flashcards.data.local.RushDatabase
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.domain.*
import kotlinx.coroutines.flow.Flow
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

class RushRepository(
    private val db: RushDatabase,
    private val backupManager: ApkjBackupManager = ApkjBackupManager(),
    private val studyHook: StudyEventHook = NoOpStudyEventHook
) {
    private val categoryDao = db.categoryDao()
    private val deckDao = db.deckDao()
    private val cardDao = db.cardDao()
    private val cardImageDao = db.cardImageDao()
    private val historyDao = db.reviewHistoryDao()
    private val settingsDao = db.settingsDao()

    fun observeAllDecks(): Flow<List<DeckWithStats>> = deckDao.observeAllWithStats()
    fun observeFavoriteDecks(): Flow<List<DeckWithStats>> = deckDao.observeFavoriteDecks()
    fun observeRecentlyStudied(): Flow<List<DeckWithStats>> = deckDao.observeRecentlyStudied()
    fun observeDecksByCategory(categoryId: String): Flow<List<DeckWithStats>> = deckDao.observeByCategory(categoryId)
    fun observeDeletedDecks(): Flow<List<DeckEntity>> = deckDao.observeDeleted()
    fun observeDeletedCards(): Flow<List<CardEntity>> = cardDao.observeDeleted()
    fun observeDeletedCategories(): Flow<List<CategoryEntity>> = categoryDao.observeDeleted()
    fun observeDeck(deckId: String): Flow<DeckEntity?> = deckDao.observeById(deckId)
    fun observeCards(deckId: String): Flow<List<CardEntity>> = cardDao.observeByDeck(deckId)
    fun observeFavoriteCards(query: String = ""): Flow<List<CardSearchHit>> = cardDao.observeFavoriteHits(query)
    fun observeCategories(): Flow<List<CategoryEntity>> = categoryDao.observeAll()
    fun observeRecentHistory(): Flow<List<ReviewHistoryItem>> = historyDao.observeRecentHistory()
    fun observeTotalReviews(): Flow<Int> = historyDao.observeTotalReviewsCount()
    fun observeKnownReviews(): Flow<Int> = historyDao.observeKnownReviewsCount()
    fun observeSettings(): Flow<List<AppSettingsEntity>> = settingsDao.observeAll()

    suspend fun createDeck(
        title: String,
        description: String = "",
        categoryId: String? = null,
        sourceType: DeckSourceType = DeckSourceType.LOCAL,
        sourceUrl: String? = null
    ): DeckEntity {
        val now = System.currentTimeMillis()
        val deck = DeckEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            description = description.trim(),
            categoryId = categoryId,
            sourceType = sourceType,
            sourceUrl = sourceUrl,
            createdAt = now,
            updatedAt = now
        )
        deckDao.upsert(deck)
        return deck
    }

    suspend fun saveImportedStudySet(studySet: ImportedStudySet, customTitle: String? = null): DeckEntity {
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val deck = DeckEntity(
                id = UUID.randomUUID().toString(),
                title = (customTitle?.trim()?.takeIf { it.isNotBlank() } ?: studySet.title),
                description = if (studySet.sourceUrl != null) "Imported from Quizlet" else "Imported text set",
                sourceType = DeckSourceType.QUIZLET,
                sourceUrl = studySet.sourceUrl,
                createdAt = now,
                updatedAt = now
            )
            deckDao.upsert(deck)
            val cards = studySet.cards.mapIndexed { idx, pair ->
                CardEntity(
                    id = UUID.randomUUID().toString(),
                    deckId = deck.id,
                    front = pair.front,
                    back = pair.back,
                    sortOrder = idx,
                    createdAt = now,
                    updatedAt = now
                )
            }
            cardDao.upsertAll(cards)
            deck
        }
    }

    suspend fun renameDeck(deckId: String, newTitle: String) {
        if (newTitle.isNotBlank()) deckDao.rename(deckId, newTitle.trim())
    }

    suspend fun toggleDeckFavorite(deckId: String, isFavorite: Boolean) = deckDao.setFavorite(deckId, isFavorite)
    suspend fun setDeckPinned(deckId: String, isPinned: Boolean) = deckDao.setPinned(deckId, isPinned)
    suspend fun setDeckArchived(deckId: String, isArchived: Boolean) = deckDao.setArchived(deckId, isArchived)
    suspend fun assignDeckCategory(deckId: String, categoryId: String?) = deckDao.assignCategory(deckId, categoryId)

    suspend fun softDeleteDeck(deckId: String): Long {
        val now = System.currentTimeMillis()
        db.withTransaction {
            deckDao.setDeletedAt(deckId, now)
            cardDao.setDeletedAtForDeck(deckId, now)
        }
        return now
    }

    suspend fun restoreDeck(deckId: String) {
        db.withTransaction {
            deckDao.setDeletedAt(deckId, null)
            cardDao.setDeletedAtForDeck(deckId, null)
        }
    }

    suspend fun permanentlyDeleteDeck(deckId: String) = deckDao.deleteById(deckId)

    suspend fun addCard(deckId: String, front: String, back: String, notes: String = "") {
        val now = System.currentTimeMillis()
        val existingCount = cardDao.getByDeckOnce(deckId).size
        cardDao.upsert(
            CardEntity(
                id = UUID.randomUUID().toString(),
                deckId = deckId,
                front = front.trim(),
                back = back.trim(),
                notes = notes.trim(),
                sortOrder = existingCount,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun updateCardContent(
        card: CardEntity,
        newFront: String,
        newBack: String,
        newDeckId: String,
        resetScheduling: Boolean
    ) {
        val now = System.currentTimeMillis()
        val updated = if (resetScheduling) {
            card.copy(
                deckId = newDeckId,
                front = newFront.trim(),
                back = newBack.trim(),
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
                front = newFront.trim(),
                back = newBack.trim(),
                updatedAt = now
            )
        }
        cardDao.upsert(updated)
    }

    suspend fun toggleCardFavorite(cardId: String, isFavorite: Boolean) = cardDao.setFavorite(cardId, isFavorite)
    suspend fun softDeleteCard(cardId: String) = cardDao.setDeletedAt(cardId, System.currentTimeMillis())
    suspend fun restoreCard(cardId: String) = cardDao.setDeletedAt(cardId, null)
    suspend fun permanentlyDeleteCard(cardId: String) = cardDao.deleteById(cardId)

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
            historyDao.insert(historyEntry)
        }
        studyHook.onCardReviewed(outcome.updatedCard, rating)
        return UndoableAction.ReviewAction(
            previousCardState = card,
            updatedCardState = outcome.updatedCard,
            previousDeckLastStudied = deck?.lastStudiedAt,
            newDeckLastStudied = now,
            historyEntry = historyEntry
        )
    }

    suspend fun applyUndo(action: UndoableAction) {
        db.withTransaction {
            when (action) {
                is UndoableAction.ReviewAction -> {
                    cardDao.upsert(action.previousCardState)
                    deckDao.updateLastStudied(action.previousCardState.deckId, action.previousDeckLastStudied)
                    historyDao.setDeletedAt(action.historyEntry.id, System.currentTimeMillis())
                }
                is UndoableAction.ToggleDeckFavorite -> deckDao.setFavorite(action.deckId, action.previousFavorite)
                is UndoableAction.ToggleCardFavorite -> cardDao.setFavorite(action.cardId, action.previousFavorite)
                is UndoableAction.SoftDeleteDeck -> restoreDeck(action.deckId)
                is UndoableAction.SoftDeleteCard -> cardDao.setDeletedAt(action.cardId, null)
            }
        }
    }

    suspend fun applyRedo(action: UndoableAction) {
        db.withTransaction {
            when (action) {
                is UndoableAction.ReviewAction -> {
                    cardDao.upsert(action.updatedCardState)
                    deckDao.updateLastStudied(action.updatedCardState.deckId, action.newDeckLastStudied)
                    historyDao.setDeletedAt(action.historyEntry.id, null)
                }
                is UndoableAction.ToggleDeckFavorite -> deckDao.setFavorite(action.deckId, !action.previousFavorite)
                is UndoableAction.ToggleCardFavorite -> cardDao.setFavorite(action.cardId, !action.previousFavorite)
                is UndoableAction.SoftDeleteDeck -> {
                    deckDao.setDeletedAt(action.deckId, action.deletedAt)
                    cardDao.setDeletedAtForDeck(action.deckId, action.deletedAt)
                }
                is UndoableAction.SoftDeleteCard -> cardDao.setDeletedAt(action.cardId, action.deletedAt)
            }
        }
    }

    suspend fun clearReviewHistory(retainScheduling: Boolean) {
        db.withTransaction {
            historyDao.softDeleteAll(System.currentTimeMillis())
            if (!retainScheduling) {
                val allCards = cardDao.getAllOnce()
                val reset = allCards.map {
                    it.copy(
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
        return category
    }

    suspend fun renameCategory(categoryId: String, newName: String) {
        if (newName.isNotBlank()) categoryDao.rename(categoryId, newName.trim())
    }

    suspend fun softDeleteCategory(categoryId: String) = categoryDao.setDeletedAt(categoryId, System.currentTimeMillis())
    suspend fun restoreCategory(categoryId: String) = categoryDao.setDeletedAt(categoryId, null)
    suspend fun permanentlyDeleteCategory(categoryId: String) = categoryDao.permanentlyDelete(categoryId)

    suspend fun searchAll(query: String): GlobalSearchResults {
        val q = query.trim()
        if (q.isBlank()) return GlobalSearchResults()
        return GlobalSearchResults(
            decks = deckDao.searchDecks(q),
            cards = cardDao.searchCards(q),
            categories = categoryDao.search(q)
        )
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
        return backupManager.writeArchive(payload, ExportScope.FULL, outputStream)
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
        return backupManager.writeArchive(payload, ExportScope.SELECTED_DECKS, outputStream)
    }

    fun inspectApkj(inputStream: InputStream): ApkjInspectResult = backupManager.readArchive(inputStream)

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
            cardDao.insertIgnore(cardsToInsert)

            val cardIds = cardsToInsert.map { it.id }.toSet()
            cardImageDao.insertIgnore(scoped.cardImages.filter { it.cardId in cardIds })

            val historyToInsert = scoped.reviewHistory.filter { it.deckId in newDeckIds }
            historyDao.insertIgnore(historyToInsert)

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

    suspend fun setSetting(key: String, value: String) = settingsDao.set(AppSettingsEntity(key, value))
}

data class GlobalSearchResults(
    val decks: List<DeckWithStats> = emptyList(),
    val cards: List<CardSearchHit> = emptyList(),
    val categories: List<CategoryEntity> = emptyList()
)
