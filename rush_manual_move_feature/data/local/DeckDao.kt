package com.rush.flashcards.data.local

import androidx.room.Dao
import androidx.room.Query

@Dao
interface DeckDao {

    @Query("SELECT parent_deck_id FROM decks WHERE id = :deckId")
    suspend fun getParentId(deckId: Long): Long?

    @Query("UPDATE decks SET parent_deck_id = :newParentId WHERE id IN (:deckIds)")
    suspend fun updateDecksParent(deckIds: List<Long>, newParentId: Long?)

    @Query("UPDATE cards SET deck_id = :newDeckId WHERE id IN (:cardIds)")
    suspend fun updateCardsDeck(cardIds: List<Long>, newDeckId: Long)

    /**
     * Updates only visual display_order within the same parent.
     * Never alters parent_deck_id.
     */
    @Query("UPDATE decks SET display_order = :order WHERE id = :deckId")
    suspend fun updateVisualOrder(deckId: Long, order: Int)
}
