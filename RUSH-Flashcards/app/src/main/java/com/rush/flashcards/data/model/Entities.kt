package com.rush.flashcards.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "decks",
    indices = [
        Index(value = ["parent_deck_id"]),
        Index(value = ["display_order"])
    ]
)
data class DeckEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    @ColumnInfo(name = "parent_deck_id")
    val parentDeckId: Long? = null,
    @ColumnInfo(name = "display_order")
    val displayOrder: Int = 0,
    @ColumnInfo(name = "category_tag")
    val categoryTag: String = "General",
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "cards",
    foreignKeys = [
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["id"],
            childColumns = ["deck_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["deck_id"]),
        Index(value = ["due_timestamp"])
    ]
)
data class FlashcardEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "deck_id")
    val deckId: Long,
    val front: String,
    val back: String,
    @ColumnInfo(name = "display_order")
    val displayOrder: Int = 0,
    // FSRS Scheduling & Review History fields preserved across moves
    @ColumnInfo(name = "fsrs_stability")
    val stability: Double = 0.0,
    @ColumnInfo(name = "fsrs_difficulty")
    val difficulty: Double = 5.0,
    @ColumnInfo(name = "reps")
    val reps: Int = 0,
    @ColumnInfo(name = "lapses")
    val lapses: Int = 0,
    @ColumnInfo(name = "cram_difficulty")
    val cramDifficulty: Int = 0,
    @ColumnInfo(name = "due_timestamp")
    val dueTimestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "revlog",
    indices = [Index(value = ["card_id"])]
)
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "card_id")
    val cardId: Long,
    val rating: Int,
    @ColumnInfo(name = "elapsed_days")
    val elapsedDays: Double,
    @ColumnInfo(name = "scheduled_days")
    val scheduledDays: Double,
    @ColumnInfo(name = "reviewed_at")
    val reviewedAt: Long = System.currentTimeMillis()
)
