package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.CardEntity
import kotlinx.coroutines.flow.Flow

data class CardSearchHit(
    @Embedded val card: CardEntity,
    val deckTitle: String
)

@Dao
interface CardDao {
    @Query("SELECT * FROM cards WHERE deckId = :deckId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeByDeck(deckId: String): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE deckId = :deckId ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getByDeckOnce(deckId: String): List<CardEntity>

    @Query("SELECT * FROM cards WHERE deckId IN (:deckIds)")
    suspend fun getByDeckIdsOnce(deckIds: List<String>): List<CardEntity>

    @Query("SELECT * FROM cards")
    suspend fun getAllOnce(): List<CardEntity>

    @Query("SELECT * FROM cards WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavorites(): Flow<List<CardEntity>>

    @Query("""
        SELECT c.*, d.title AS deckTitle
        FROM cards c
        INNER JOIN decks d ON d.id = c.deckId
        WHERE c.isFavorite = 1
          AND (:query = '' OR c.front LIKE '%' || :query || '%' OR c.back LIKE '%' || :query || '%' OR d.title LIKE '%' || :query || '%')
        ORDER BY c.updatedAt DESC
    """)
    fun observeFavoriteHits(query: String): Flow<List<CardSearchHit>>

    @Query("""
        SELECT c.*, d.title AS deckTitle
        FROM cards c
        INNER JOIN decks d ON d.id = c.deckId
        WHERE c.front LIKE '%' || :query || '%'
           OR c.back LIKE '%' || :query || '%'
           OR c.notes LIKE '%' || :query || '%'
        ORDER BY c.isFavorite DESC, c.updatedAt DESC
        LIMIT 100
    """)
    suspend fun searchCards(query: String): List<CardSearchHit>

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun getById(id: String): CardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(card: CardEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(cards: List<CardEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(cards: List<CardEntity>)

    @Query("UPDATE cards SET isFavorite = :isFavorite, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun deleteById(id: String)
}
