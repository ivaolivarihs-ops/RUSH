package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "review_history",
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["id"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["id"],
            childColumns = ["deckId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("cardId"), Index("deckId"), Index("reviewedAt"), Index("deletedAt")]
)
data class ReviewHistoryEntity(
    @PrimaryKey val id: String,
    val cardId: String,
    val deckId: String,
    val rating: ReviewRating,
    val previousIntervalDays: Double,
    val newIntervalDays: Double,
    val dueAt: Long,
    val difficultyAfter: Double,
    val stabilityAfter: Double,
    val reviewedAt: Long = System.currentTimeMillis(),
    val sessionId: String,
    val durationMs: Long = 0L,
    val deletedAt: Long? = null
)
