package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.DeckEntity
import kotlinx.coroutines.flow.Flow

data class DeckWithStats(
    @Embedded val deck: DeckEntity,
    val totalCards: Int,
    val knownCards: Int,
    val difficultCards: Int,
    val categoryName: String?
)

@Dao
interface DeckDao {
    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               cat.name AS categoryName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.isArchived = 0
        GROUP BY d.id
        ORDER BY d.isPinned DESC, d.isFavorite DESC, d.updatedAt DESC
    """)
    fun observeAllWithStats(): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               cat.name AS categoryName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.isFavorite = 1
        GROUP BY d.id
        ORDER BY d.updatedAt DESC
    """)
    fun observeFavoriteDecks(): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               cat.name AS categoryName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.lastStudiedAt IS NOT NULL
        GROUP BY d.id
        ORDER BY d.lastStudiedAt DESC
        LIMIT 20
    """)
    fun observeRecentlyStudied(): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               cat.name AS categoryName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.categoryId = :categoryId
        GROUP BY d.id
        ORDER BY d.isPinned DESC, d.isFavorite DESC, d.title ASC
    """)
    fun observeByCategory(categoryId: String): Flow<List<DeckWithStats>>

    @Query("SELECT * FROM decks WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<DeckEntity>>

    @Query("SELECT * FROM decks WHERE id = :id")
    suspend fun getById(id: String): DeckEntity?

    @Query("SELECT * FROM decks WHERE id = :id AND deletedAt IS NULL")
    fun observeById(id: String): Flow<DeckEntity?>

    @Query("SELECT * FROM decks WHERE deletedAt IS NULL")
    suspend fun getAllOnce(): List<DeckEntity>

    @Query("SELECT * FROM decks WHERE id IN (:deckIds)")
    suspend fun getByIds(deckIds: List<String>): List<DeckEntity>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               cat.name AS categoryName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        WHERE d.deletedAt IS NULL
          AND (d.title LIKE '%' || :query || '%'
           OR d.description LIKE '%' || :query || '%'
           OR d.sourceUrl LIKE '%' || :query || '%'
           OR cat.name LIKE '%' || :query || '%')
        GROUP BY d.id
        ORDER BY d.isFavorite DESC, d.title ASC
    """)
    suspend fun searchDecks(query: String): List<DeckWithStats>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(deck: DeckEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(decks: List<DeckEntity>)

    @Query("UPDATE decks SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET isFavorite = :isFavorite, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET isPinned = :isPinned, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setPinned(id: String, isPinned: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET isArchived = :isArchived, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setArchived(id: String, isArchived: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET categoryId = :categoryId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun assignCategory(id: String, categoryId: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET lastStudiedAt = :timestamp, updatedAt = :timestamp WHERE id = :id")
    suspend fun updateLastStudied(id: String, timestamp: Long? = System.currentTimeMillis())

    @Query("UPDATE decks SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setDeletedAt(id: String, deletedAt: Long?)

    @Query("DELETE FROM decks WHERE id = :id")
    suspend fun deleteById(id: String)
}
