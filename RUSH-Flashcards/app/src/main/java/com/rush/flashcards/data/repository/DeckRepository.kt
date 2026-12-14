package com.rush.flashcards.data.repository

import androidx.room.withTransaction
import com.rush.flashcards.data.db.CardDao
import com.rush.flashcards.data.db.DeckDao
import com.rush.flashcards.data.db.RushDatabase
import com.rush.flashcards.data.model.DeckEntity
import com.rush.flashcards.data.model.FlashcardEntity
import com.rush.flashcards.domain.move.MoveSummary
import kotlinx.coroutines.flow.Flow

class DeckRepository(
    private val deckDao: DeckDao,
    private val cardDao: CardDao,
    private val database: RushDatabase? = null
) {
    fun observeDecks(parentDeckId: Long?): Flow<List<DeckEntity>> {
        return if (parentDeckId == null) {
            deckDao.observeRootDecks()
        } else {
            deckDao.observeChildDecks(parentDeckId)
        }
    }

    fun observeCards(deckId: Long?): Flow<List<FlashcardEntity>> {
        return if (deckId == null) {
            kotlinx.coroutines.flow.flowOf(emptyList())
        } else {
            cardDao.observeCardsInDeck(deckId)
        }
    }

    suspend fun getDeck(deckId: Long): DeckEntity? = deckDao.getDeckById(deckId)

    suspend fun createDeck(name: String, parentDeckId: Long?): Long {
        return deckDao.insertDeck(DeckEntity(name = name, parentDeckId = parentDeckId))
    }

    suspend fun createCard(deckId: Long, front: String, back: String): Long {
        return cardDao.insertCard(FlashcardEntity(deckId = deckId, front = front, back = back))
    }

    /**
     * Visual sibling reordering ONLY. Never modifies parentDeckId or deckId.
     */
    suspend fun persistDeckSiblingOrder(orderedDeckIds: List<Long>) {
        deckDao.persistSiblingOrder(orderedDeckIds)
    }

    suspend fun persistCardSiblingOrder(orderedCardIds: List<Long>) {
        cardDao.persistCardSiblingOrder(orderedCardIds)
    }

    /**
     * Breadth-first traversal of descendant deck IDs without loading full deck entities.
     */
    suspend fun getAllDescendantDeckIds(rootDeckIds: Set<Long>): Set<Long> {
        if (rootDeckIds.isEmpty()) return emptySet()
        val descendants = mutableSetOf<Long>()
        var frontier = rootDeckIds.toList()
        while (frontier.isNotEmpty()) {
            val children = deckDao.getDirectChildDeckIds(frontier)
            val newChildren = children.filter { it !in descendants && it !in rootDeckIds }
            descendants.addAll(newChildren)
            frontier = newChildren
        }
        return descendants
    }

    /**
     * Safely moves selected decks and/or flashcards into destinationDeckId.
     * - Flashcards require a valid non-null destination deck (cannot sit loose at root).
     * - Decks can be moved to either root (null) or any non-descendant destination deck.
     */
    suspend fun moveItemsSafely(
        deckIds: Set<Long>,
        cardIds: Set<Long>,
        destinationDeckId: Long?
    ): Result<MoveSummary> {
        if (deckIds.isEmpty() && cardIds.isEmpty()) {
            return Result.failure(IllegalArgumentException("No items selected to move."))
        }
        if (cardIds.isNotEmpty() && destinationDeckId == null) {
            return Result.failure(IllegalStateException("Open a destination deck to move flashcards."))
        }
        if (destinationDeckId != null) {
            val forbidden = deckIds + getAllDescendantDeckIds(deckIds)
            if (destinationDeckId in forbidden) {
                return Result.failure(IllegalArgumentException("Cannot move a deck into itself or its subdeck."))
            }
        }

        val now = System.currentTimeMillis()
        val executeBlock: suspend () -> Unit = {
            if (deckIds.isNotEmpty()) {
                deckIds.chunked(500).forEach { chunk ->
                    deckDao.moveDecksToParent(chunk, destinationDeckId, now)
                }
            }
            if (cardIds.isNotEmpty() && destinationDeckId != null) {
                cardIds.chunked(500).forEach { chunk ->
                    cardDao.moveCardsToDeck(chunk, destinationDeckId, now)
                }
            }
        }

        if (database != null) {
            database.withTransaction { executeBlock() }
        } else {
            executeBlock()
        }

        return Result.success(
            MoveSummary(
                movedDecksCount = deckIds.size,
                movedCardsCount = cardIds.size,
                destinationDeckId = destinationDeckId
            )
        )
    }
}
