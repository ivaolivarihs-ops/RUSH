package com.rush.flashcards.data.repository

import androidx.room.withTransaction
import com.rush.flashcards.data.backup.*
import com.rush.flashcards.data.importer.ImportedStudySet
import com.rush.flashcards.data.local.RushDatabase
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.domain.NoOpStudyEventHook
import com.rush.flashcards.domain.StudyEventHook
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
    private val historyDao = db.reviewHistoryDao()
    private val settingsDao = db.settingsDao()

    fun observeAllDecks(): Flow<List<DeckWithStats>> = deckDao.observeAllWithStats()
    fun observeFavoriteDecks(): Flow<List<DeckWithStats>> = deckDao.observeFavoriteDecks()
    fun observeRecentlyStudied(): Flow<List<DeckWithStats>> = deckDao.observeRecentlyStudied()
    fun observeDecksByCategory(categoryId: String): Flow<List<DeckWithStats>> = deckDao.observeByCategory(categoryId)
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

    suspend fun toggleDeckFavorite(deckId: String, isFavorite: Boolean) {
        deckDao.setFavorite(deckId, isFavorite)
    }

    suspend fun assignDeckCategory(deckId: String, categoryId: String?) {
        deckDao.assignCategory(deckId, categoryId)
    }

    suspend fun deleteDeck(deckId: String) {
        deckDao.deleteById(deckId)
    }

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

    suspend fun toggleCardFavorite(cardId: String, isFavorite: Boolean) {
        cardDao.setFavorite(cardId, isFavorite)
    }

    suspend fun deleteCard(cardId: String) {
        cardDao.deleteById(cardId)
    }

    suspend fun recordReview(card: CardEntity, result: ReviewResult, sessionId: String, durationMs: Long = 0L) {
        val now = System.currentTimeMillis()
        val newStatus = when (result) {
            ReviewResult.KNOWN -> CardStatus.KNOWN
            ReviewResult.DIFFICULT -> CardStatus.DIFFICULT
            ReviewResult.SKIPPED -> if (card.status == CardStatus.NEW) CardStatus.LEARNING else card.status
        }
        val updatedCard = card.copy(
            status = newStatus,
            reviewCount = card.reviewCount + 1,
            correctCount = card.correctCount + if (result == ReviewResult.KNOWN) 1 else 0,
            incorrectCount = card.incorrectCount + if (result == ReviewResult.DIFFICULT) 1 else 0,
            lastReviewedAt = now,
            updatedAt = now
        )
        db.withTransaction {
            cardDao.upsert(updatedCard)
            deckDao.updateLastStudied(card.deckId, now)
            historyDao.insert(
                ReviewHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    cardId = card.id,
                    deckId = card.deckId,
                    result = result,
                    reviewedAt = now,
                    sessionId = sessionId,
                    durationMs = durationMs
                )
            )
        }
        studyHook.onCardReviewed(updatedCard, result)
    }

    suspend fun createCategory(name: String, colorHex: String = "#7C4DFF"): CategoryEntity {
        val now = System.currentTimeMillis()
        val category = CategoryEntity(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            colorHex = colorHex,
            createdAt = now,
            updatedAt = now
        )
        categoryDao.upsert(category)
        return category
    }

    suspend fun renameCategory(categoryId: String, newName: String) {
        if (newName.isNotBlank()) categoryDao.rename(categoryId, newName.trim())
    }

    suspend fun deleteCategory(category: CategoryEntity) {
        categoryDao.delete(category)
    }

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
        val payload = ApkjPayload(
            categories = categories,
            decks = decks,
            cards = cardDao.getByDeckIdsOnce(idList),
            reviewHistory = historyDao.getByDeckIdsOnce(idList),
            settings = emptyList()
        )
        return backupManager.writeArchive(payload, ExportScope.SELECTED_DECKS, outputStream)
    }

    fun inspectApkj(inputStream: InputStream): ApkjInspectResult {
        return backupManager.readArchive(inputStream)
    }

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

    suspend fun setSetting(key: String, value: String) {
        settingsDao.set(AppSettingsEntity(key, value))
    }

    suspend fun getSetting(key: String): String? = settingsDao.getValue(key)
}

data class GlobalSearchResults(
    val decks: List<DeckWithStats> = emptyList(),
    val cards: List<CardSearchHit> = emptyList(),
    val categories: List<CategoryEntity> = emptyList()
)
