package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import kotlinx.coroutines.flow.Flow

data class ReviewHistoryItem(
    @Embedded val history: ReviewHistoryEntity,
    val deckTitle: String,
    val cardFront: String
)

@Dao
interface ReviewHistoryDao {
    @Query("""
        SELECT rh.*, d.title AS deckTitle, c.front AS cardFront
        FROM review_history rh
        INNER JOIN decks d ON d.id = rh.deckId
        INNER JOIN cards c ON c.id = rh.cardId
        ORDER BY rh.reviewedAt DESC
        LIMIT 200
    """)
    fun observeRecentHistory(): Flow<List<ReviewHistoryItem>>

    @Query("SELECT * FROM review_history")
    suspend fun getAllOnce(): List<ReviewHistoryEntity>

    @Query("SELECT * FROM review_history WHERE deckId IN (:deckIds)")
    suspend fun getByDeckIdsOnce(deckIds: List<String>): List<ReviewHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ReviewHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entries: List<ReviewHistoryEntity>)

    @Query("SELECT COUNT(*) FROM review_history")
    fun observeTotalReviewsCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM review_history WHERE result = 'KNOWN'")
    fun observeKnownReviewsCount(): Flow<Int>
}
