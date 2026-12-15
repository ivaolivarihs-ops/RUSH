package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CramDifficulty
import kotlinx.coroutines.flow.Flow

data class CardStatProjection(
    val id: String,
    val deckId: String,
    val status: CardStatus,
    val cramDifficulty: CramDifficulty,
    val dueAt: Long?
)

data class DeckCardAggregate(
    val deckId: String,
    val totalCount: Int,
    val knownCount: Int,
    val difficultCount: Int,
    val newCount: Int,
    val dueCount: Int,
    val cramEasyCount: Int,
    val cramModerateCount: Int,
    val cramDifficultCount: Int
)

data class CardSearchHit(
    @Embedded val card: CardEntity,
    val deckTitle: String
)

@Dao
interface CardDao {
    @Query("SELECT * FROM cards WHERE deletedAt IS NULL ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int = 200): Flow<List<CardEntity>>

    @Query("UPDATE cards SET deckId = :newDeckId, updatedAt = :updatedAt WHERE id IN (:cardIds)")
    suspend fun moveCardsToDeck(cardIds: List<String>, newDeckId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE cards SET deletedAt = :deletedAt WHERE id IN (:cardIds)")
    suspend fun softDeleteCards(cardIds: List<String>, deletedAt: Long = System.currentTimeMillis())

    @Query("SELECT id, deckId, status, cramDifficulty, dueAt FROM cards WHERE deletedAt IS NULL")
    fun observeStatProjections(): Flow<List<CardStatProjection>>

    @Query("""
        SELECT deckId,
               COUNT(*) AS totalCount,
               COALESCE(SUM(CASE WHEN status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'DIFFICULT' OR (cramDifficulty = 'NONE' AND (status = 'RELEARNING' OR status = 'LEARNING')) THEN 1 ELSE 0 END), 0) AS difficultCount,
               COALESCE(SUM(CASE WHEN status = 'NEW' THEN 1 ELSE 0 END), 0) AS newCount,
               COALESCE(SUM(CASE WHEN status != 'NEW' AND (dueAt IS NULL OR dueAt <= (CAST(strftime('%s','now') AS INTEGER) * 1000)) THEN 1 ELSE 0 END), 0) AS dueCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'EASY' THEN 1 ELSE 0 END), 0) AS cramEasyCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'MODERATE' THEN 1 ELSE 0 END), 0) AS cramModerateCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'DIFFICULT' THEN 1 ELSE 0 END), 0) AS cramDifficultCount
        FROM cards
        WHERE deletedAt IS NULL
        GROUP BY deckId
    """)
    fun observeDeckCardAggregates(): Flow<List<DeckCardAggregate>>

    @Query("""
        SELECT deckId,
               COUNT(*) AS totalCount,
               COALESCE(SUM(CASE WHEN status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'DIFFICULT' OR (cramDifficulty = 'NONE' AND (status = 'RELEARNING' OR status = 'LEARNING')) THEN 1 ELSE 0 END), 0) AS difficultCount,
               COALESCE(SUM(CASE WHEN status = 'NEW' THEN 1 ELSE 0 END), 0) AS newCount,
               COALESCE(SUM(CASE WHEN status != 'NEW' AND (dueAt IS NULL OR dueAt <= :nowMs) THEN 1 ELSE 0 END), 0) AS dueCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'EASY' THEN 1 ELSE 0 END), 0) AS cramEasyCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'MODERATE' THEN 1 ELSE 0 END), 0) AS cramModerateCount,
               COALESCE(SUM(CASE WHEN cramDifficulty = 'DIFFICULT' THEN 1 ELSE 0 END), 0) AS cramDifficultCount
        FROM cards
        WHERE deletedAt IS NULL
        GROUP BY deckId
    """)
    suspend fun getDeckCardAggregatesOnce(nowMs: Long = System.currentTimeMillis()): List<DeckCardAggregate>

    @Query("SELECT id, deckId, status, cramDifficulty, dueAt FROM cards WHERE deletedAt IS NULL")
    suspend fun getStatProjectionsOnce(): List<CardStatProjection>

    @Query("SELECT * FROM cards WHERE deckId = :deckId AND deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC LIMIT :limit OFFSET :offset")
    suspend fun getByDeckPagedOnce(deckId: String, limit: Int, offset: Int): List<CardEntity>

    @Query("SELECT COUNT(*) FROM cards WHERE deckId = :deckId AND deletedAt IS NULL")
    fun observeCountByDeck(deckId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM cards WHERE deckId = :deckId AND deletedAt IS NULL")
    suspend fun getCountByDeckOnce(deckId: String): Int

    @Query("SELECT id FROM cards WHERE deckId = :deckId AND deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getCardIdsByDeckOnce(deckId: String): List<String>

    @Query("SELECT COUNT(*) FROM cards WHERE deletedAt IS NULL")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT * FROM cards WHERE deletedAt IS NULL LIMIT :limit OFFSET :offset")
    suspend fun getPagedOnce(limit: Int, offset: Int): List<CardEntity>

    @Query("SELECT * FROM cards WHERE deletedAt IS NULL")
    fun observeAll(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE deckId = :deckId AND deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    fun observeByDeck(deckId: String): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE deckId = :deckId AND deletedAt IS NULL ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getByDeckOnce(deckId: String): List<CardEntity>

    @Query("SELECT * FROM cards WHERE deckId IN (:deckIds) AND deletedAt IS NULL")
    suspend fun getByDeckIdsOnce(deckIds: List<String>): List<CardEntity>

    @Query("SELECT * FROM cards WHERE deletedAt IS NULL")
    suspend fun getAllOnce(): List<CardEntity>

    @Query("SELECT MAX(updatedAt) FROM cards WHERE deletedAt IS NULL")
    suspend fun getLatestUpdatedAt(): Long?

    @Query("""
        SELECT c.*, d.title AS deckTitle
        FROM cards c
        INNER JOIN decks d ON d.id = c.deckId AND d.deletedAt IS NULL
        WHERE c.deletedAt IS NULL AND c.isFavorite = 1
          AND (:query = '' OR c.front LIKE '%' || :query || '%' OR c.back LIKE '%' || :query || '%' OR d.title LIKE '%' || :query || '%')
        ORDER BY c.updatedAt DESC
    """)
    fun observeFavoriteHits(query: String): Flow<List<CardSearchHit>>

    @Query("""
        SELECT c.*, d.title AS deckTitle
        FROM cards c
        INNER JOIN decks d ON d.id = c.deckId AND d.deletedAt IS NULL
        WHERE c.deletedAt IS NULL
          AND (c.front LIKE '%' || :query || '%'
           OR c.back LIKE '%' || :query || '%'
           OR c.notes LIKE '%' || :query || '%')
        ORDER BY c.isFavorite DESC, c.updatedAt DESC
        LIMIT 100
    """)
    suspend fun searchCards(query: String): List<CardSearchHit>

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun getById(id: String): CardEntity?

    /**
     * Insert-or-update WITHOUT delete-and-reinsert. `OnConflictStrategy.REPLACE` deletes the existing row
     * first, which fires `ON DELETE CASCADE` on `card_images` and `review_history` (foreign keys are ON in
     * Room), silently wiping a card's images and review history every time the card was re-saved.
     * `@Upsert` updates the row in place, so children are preserved.
     */
    @Upsert
    suspend fun upsert(card: CardEntity)

    @Upsert
    suspend fun upsertAll(cards: List<CardEntity>)

    /** Includes soft-deleted rows. Used to capture exact before/after state for undo/redo. */
    @Query("SELECT * FROM cards WHERE id IN (:ids)")
    suspend fun getByIdsOnce(ids: List<String>): List<CardEntity>

    /** Includes soft-deleted rows. Used to capture exact before/after state for undo/redo. */
    @Query("SELECT * FROM cards WHERE deckId IN (:deckIds)")
    suspend fun getByDeckIdsIncludingDeletedOnce(deckIds: List<String>): List<CardEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(cards: List<CardEntity>)

    @Query("UPDATE cards SET isFavorite = :isFavorite, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE cards SET cramDifficulty = :cramDifficulty, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setCramDifficulty(id: String, cramDifficulty: CramDifficulty, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE cards SET cramReviewCount = cramReviewCount + 1, lastCramStudiedAt = :studiedAt WHERE id = :id")
    suspend fun recordCramPractice(id: String, studiedAt: Long = System.currentTimeMillis())

    @Query("UPDATE cards SET deckId = :newDeckId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun moveToDeck(id: String, newDeckId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE cards SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setDeletedAt(id: String, deletedAt: Long?)

    @Query("UPDATE cards SET deletedAt = :deletedAt WHERE deckId = :deckId")
    suspend fun setDeletedAtForDeck(deckId: String, deletedAt: Long?)

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cards WHERE deletedAt IS NOT NULL")
    suspend fun permanentlyDeleteAllTrashed(): Int

    @Query("DELETE FROM cards")
    suspend fun deleteAll()
}
