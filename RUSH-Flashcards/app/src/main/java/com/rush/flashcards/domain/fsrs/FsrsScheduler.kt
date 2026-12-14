package com.rush.flashcards.domain.fsrs

import com.rush.flashcards.data.model.FlashcardEntity
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

object FsrsScheduler {
    enum class Rating(val value: Int) {
        AGAIN(1), HARD(2), GOOD(3), EASY(4)
    }

    fun schedule(card: FlashcardEntity, rating: Rating, nowMillis: Long = System.currentTimeMillis()): FlashcardEntity {
        val newReps = card.reps + 1
        val newLapses = if (rating == Rating.AGAIN) card.lapses + 1 else card.lapses

        val updatedDifficulty = min(10.0, max(1.0, card.difficulty + (3 - rating.value) * 0.65))
        val baseStability = if (card.stability <= 0.0) 1.0 else card.stability
        val factor = when (rating) {
            Rating.AGAIN -> 0.4
            Rating.HARD -> 1.2
            Rating.GOOD -> 2.4
            Rating.EASY -> 3.6
        }
        val newStability = max(0.25, baseStability * factor * (11.0 - updatedDifficulty).pow(0.15))
        val intervalMillis = (newStability * 24 * 60 * 60 * 1000).roundToLong()

        return card.copy(
            stability = newStability,
            difficulty = updatedDifficulty,
            reps = newReps,
            lapses = newLapses,
            dueTimestamp = nowMillis + intervalMillis,
            updatedAt = nowMillis
        )
    }
}
