package com.rush.flashcards.data.repository

import androidx.room.RoomDatabase
import androidx.room.withTransaction
import com.rush.flashcards.data.local.DeckDao

class FlashcardRepository(
    private val db: RoomDatabase,
    private val deckDao: DeckDao
) {
    /**
     * Lightweight upward walk from targetDeckId to root.
     * Runs in O(depth) time without loading child cards or sibling subtrees.
     */
    suspend fun getAncestorIds(deckId: Long): Set<Long> {
        val ancestors = mutableSetOf<Long>()
        var current: Long? = deckId
        while (current != null) {
            val parent = deckDao.getParentId(current)
            if (parent != null) {
                ancestors.add(parent)
            }
            current = parent
        }
        return ancestors
    }

    suspend fun moveItemsAtomically(
        deckIds: Set<Long>,
        cardIds: Set<Long>,
        newParentDeckId: Long?
    ) {
        db.withTransaction {
            // Chunked updates prevent SQLite 999 variable limit crashes on large selections
            deckIds.chunked(900).forEach { batch ->
                deckDao.updateDecksParent(batch, newParentId = newParentDeckId)
            }
            if (newParentDeckId != null) {
                cardIds.chunked(900).forEach { batch ->
                    deckDao.updateCardsDeck(batch, newParentDeckId)
                }
            }
        }
    }
}
