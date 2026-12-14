package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "cards",
    foreignKeys = [
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["id"],
            childColumns = ["deckId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("deckId"),
        Index("isFavorite"),
        Index("status"),
        Index("dueAt"),
        Index("cramDifficulty"),
        Index("deletedAt")
    ]
)
data class CardEntity(
    @PrimaryKey val id: String,
    val deckId: String,
    val front: String,
    val back: String,
    val notes: String = "",
    val isFavorite: Boolean = false,
    val cramDifficulty: CramDifficulty = CramDifficulty.NONE,
    val cramReviewCount: Int = 0,
    val lastCramStudiedAt: Long? = null,
    val status: CardStatus = CardStatus.NEW,
    val difficulty: Double = 5.0,
    val stability: Double = 0.0,
    val intervalDays: Double = 0.0,
    val previousIntervalDays: Double = 0.0,
    val learningStepIndex: Int = 0,
    val reviewCount: Int = 0,
    val correctCount: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAt: Long? = null,
    val dueAt: Long? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null
)
