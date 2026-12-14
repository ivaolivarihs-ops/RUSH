package com.rush.flashcards.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.rush.flashcards.data.model.DeckEntity
import com.rush.flashcards.data.model.FlashcardEntity
import com.rush.flashcards.data.model.ReviewLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DeckDao {
    @Query("SELECT * FROM decks WHERE parent_deck_id IS NULL ORDER BY display_order ASC, id ASC")
    fun observeRootDecks(): Flow<List<DeckEntity>>

    @Query("SELECT * FROM decks WHERE parent_deck_id = :parentId ORDER BY display_order ASC, id ASC")
    fun observeChildDecks(parentId: Long): Flow<List<DeckEntity>>

    @Query("SELECT * FROM decks WHERE id = :deckId LIMIT 1")
    suspend fun getDeckById(deckId: Long): DeckEntity?

    @Query("SELECT id FROM decks WHERE parent_deck_id IN (:parentIds)")
    suspend fun getDirectChildDeckIds(parentIds: List<Long>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeck(deck: DeckEntity): Long

    @Query("UPDATE decks SET display_order = :order WHERE id = :deckId")
    suspend fun updateDeckDisplayOrder(deckId: Long, order: Int)

    @Transaction
    suspend fun persistSiblingOrder(orderedDeckIds: List<Long>) {
        orderedDeckIds.forEachIndexed { index, id ->
            updateDeckDisplayOrder(id, index)
        }
    }

    /**
     * Reparents decks safely while preserving IDs, subdeck hierarchies, and metadata.
     */
    @Query("UPDATE decks SET parent_deck_id = :destinationDeckId, updated_at = :timestamp WHERE id IN (:deckIds)")
    suspend fun moveDecksToParent(deckIds: List<Long>, destinationDeckId: Long?, timestamp: Long)

    @Query("SELECT COUNT(*) FROM decks")
    suspend fun getDeckCount(): Int
}

@Dao
interface CardDao {
    @Query("SELECT * FROM cards WHERE deck_id = :deckId ORDER BY display_order ASC, id ASC")
    fun observeCardsInDeck(deckId: Long): Flow<List<FlashcardEntity>>

    @Query("SELECT * FROM cards WHERE deck_id = :deckId AND due_timestamp <= :now ORDER BY due_timestamp ASC")
    suspend fun getDueCards(deckId: Long, now: Long): List<FlashcardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCard(card: FlashcardEntity): Long

    @Query("UPDATE cards SET display_order = :order WHERE id = :cardId")
    suspend fun updateCardDisplayOrder(cardId: Long, order: Int)

    @Transaction
    suspend fun persistCardSiblingOrder(orderedCardIds: List<Long>) {
        orderedCardIds.forEachIndexed { index, id ->
            updateCardDisplayOrder(id, index)
        }
    }

    /**
     * Moves flashcards to a new deck while preserving card ID, FSRS stability/difficulty,
     * due timestamps, and all review logs tied to card_id.
     */
    @Query("UPDATE cards SET deck_id = :destinationDeckId, updated_at = :timestamp WHERE id IN (:cardIds)")
    suspend fun moveCardsToDeck(cardIds: List<Long>, destinationDeckId: Long, timestamp: Long)

    @Insert
    suspend fun insertReviewLog(log: ReviewLogEntity)
}
