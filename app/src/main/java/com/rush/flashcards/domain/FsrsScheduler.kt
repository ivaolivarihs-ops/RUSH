package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.ReviewRating
import kotlinx.serialization.Serializable
import kotlin.math.*

enum class ReviewOrder {
    DUE_FIRST,
    NEW_FIRST,
    MIXED
}

@Serializable
data class SchedulingSettings(
    val fsrsEnabled: Boolean = true,
    val desiredRetention: Double = 0.90,
    val learningStepsMinutes: List<Int> = listOf(1, 10),
    val relearningStepsMinutes: List<Int> = listOf(10),
    val maxIntervalDays: Int = 36500,
    val reviewOrder: ReviewOrder = ReviewOrder.DUE_FIRST,
    val newCardsPerDay: Int = 20,
    val maxReviewsPerDay: Int = 200
)

data class SchedulingOutcome(
    val updatedCard: CardEntity,
    val intervalDays: Double,
    val nextDueAt: Long,
    val previewLabel: String
)

/**
 * Anki-inspired FSRS (Free Spaced Repetition Scheduler) implementation.
 * Computes adaptive difficulty, memory stability, retrievability, learning/relearning steps,
 * graduating intervals, overdue adjustments, and review-ahead behavior.
 */
object FsrsScheduler {
    // Default FSRS-4.5 weights (17 parameters)
    private val W = doubleArrayOf(
        0.4072, 1.1829, 3.1262, 15.4722, // w0..w3: initial stability for Again, Hard, Good, Easy
        7.2102, 0.5316, 1.0651, 0.0234,  // w4..w7: difficulty & mean reversion
        1.616, 0.1544, 1.0824,           // w8..w10: stability after recall
        1.9813, 0.0953, 0.2975, 2.2042,  // w11..w14: stability after lapse
        0.2407, 2.9466                   // w15..w16: hard penalty & easy bonus
    )

    private const val DAY_MS = 86_400_000L
    private const val MIN_MS = 60_000L


    /**
     * Automatically classifies a card into EASY, MODERATE, DIFFICULT, or NONE
     * strictly from its RECALL FSRS performance and review history.
     */
    fun classifyRecallDifficulty(card: CardEntity): CramDifficulty {
        if (card.reviewCount <= 0) return CramDifficulty.NONE
        val accuracy = card.correctCount.toDouble() / card.reviewCount.toDouble()
        return when {
            card.status == CardStatus.RELEARNING ||
                card.lapses >= 2 ||
                card.difficulty >= 6.4 ||
                accuracy < 0.60 -> CramDifficulty.DIFFICULT
            card.lapses == 0 &&
                card.difficulty <= 4.6 &&
                accuracy >= 0.85 &&
                (card.status == CardStatus.REVIEW || card.difficulty <= 3.8) -> CramDifficulty.EASY
            else -> CramDifficulty.MODERATE
        }
    }

    fun previewAll(
        card: CardEntity,
        settings: SchedulingSettings,
        nowMs: Long = System.currentTimeMillis()
    ): Map<ReviewRating, SchedulingOutcome> {
        return ReviewRating.entries.associateWith { rating ->
            schedule(card, rating, settings, nowMs)
        }
    }

    fun schedule(
        card: CardEntity,
        rating: ReviewRating,
        settings: SchedulingSettings,
        nowMs: Long = System.currentTimeMillis()
    ): SchedulingOutcome {
        val elapsedDays = if (card.lastReviewedAt != null) {
            max(0.0, (nowMs - card.lastReviewedAt).toDouble() / DAY_MS.toDouble())
        } else 0.0

        val isLearning = card.status == CardStatus.NEW ||
            card.status == CardStatus.LEARNING ||
            card.status == CardStatus.RELEARNING

        val steps = if (card.status == CardStatus.RELEARNING) {
            settings.relearningStepsMinutes
        } else {
            settings.learningStepsMinutes
        }

        // Update FSRS Difficulty & Stability
        val (newDifficulty, newStability) = if (card.reviewCount == 0 || card.stability <= 0.0) {
            initialDifficulty(rating) to initialStability(rating)
        } else {
            val r = retrievability(elapsedDays, card.stability)
            val dNext = nextDifficulty(card.difficulty, rating)
            val sNext = if (rating == ReviewRating.AGAIN) {
                stabilityAfterForget(dNext, card.stability, r)
            } else {
                stabilityAfterRecall(dNext, card.stability, r, rating)
            }
            dNext to sNext
        }

        // Learning / Relearning step handling
        if (isLearning && steps.isNotEmpty()) {
            when (rating) {
                ReviewRating.AGAIN -> {
                    val mins = steps.first().coerceAtLeast(1)
                    val due = nowMs + mins * MIN_MS
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = if (card.status == CardStatus.NEW) CardStatus.LEARNING else card.status,
                        stepIndex = 0,
                        difficulty = newDifficulty,
                        stability = newStability,
                        intervalDays = mins / 1440.0,
                        dueAt = due,
                        nowMs = nowMs
                    )
                }
                ReviewRating.HARD -> {
                    val currentStep = steps[card.learningStepIndex.coerceIn(0, steps.lastIndex)]
                    val mins = max(1, (currentStep * 1.5).roundToInt())
                    val due = nowMs + mins * MIN_MS
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = if (card.status == CardStatus.NEW) CardStatus.LEARNING else card.status,
                        stepIndex = card.learningStepIndex,
                        difficulty = newDifficulty,
                        stability = newStability,
                        intervalDays = mins / 1440.0,
                        dueAt = due,
                        nowMs = nowMs
                    )
                }
                ReviewRating.GOOD -> {
                    val nextStepIdx = card.learningStepIndex + 1
                    if (nextStepIdx < steps.size) {
                        val mins = steps[nextStepIdx].coerceAtLeast(1)
                        val due = nowMs + mins * MIN_MS
                        return buildOutcome(
                            card = card,
                            rating = rating,
                            status = if (card.status == CardStatus.NEW) CardStatus.LEARNING else card.status,
                            stepIndex = nextStepIdx,
                            difficulty = newDifficulty,
                            stability = newStability,
                            intervalDays = mins / 1440.0,
                            dueAt = due,
                            nowMs = nowMs
                        )
                    }
                    // Graduate to REVIEW
                }
                ReviewRating.EASY -> {
                    // Graduate immediately with Easy interval
                }
            }
        }

        // Graduated / Review interval calculation
        if (rating == ReviewRating.AGAIN) {
            val relearnMins = settings.relearningStepsMinutes.firstOrNull() ?: 10
            val due = nowMs + relearnMins * MIN_MS
            return buildOutcome(
                card = card,
                rating = rating,
                status = CardStatus.RELEARNING,
                stepIndex = 0,
                difficulty = newDifficulty,
                stability = newStability,
                intervalDays = relearnMins / 1440.0,
                dueAt = due,
                nowMs = nowMs
            )
        }

        val rawIntervalDays = if (settings.fsrsEnabled) {
            intervalFromStability(newStability, settings.desiredRetention)
        } else {
            fallbackSm2Interval(card.intervalDays, rating)
        }

        val adjustedDays = when (rating) {
            ReviewRating.HARD -> max(1.0, min(rawIntervalDays, max(1.0, card.intervalDays * 1.2)))
            ReviewRating.GOOD -> max(1.0, rawIntervalDays)
            ReviewRating.EASY -> max(2.0, rawIntervalDays * 1.3)
            ReviewRating.AGAIN -> 1.0
        }.coerceAtMost(settings.maxIntervalDays.toDouble())

        val roundedDays = max(1, adjustedDays.roundToInt())
        val due = nowMs + roundedDays * DAY_MS

        return buildOutcome(
            card = card,
            rating = rating,
            status = CardStatus.REVIEW,
            stepIndex = 0,
            difficulty = newDifficulty,
            stability = newStability,
            intervalDays = roundedDays.toDouble(),
            dueAt = due,
            nowMs = nowMs
        )
    }

    private fun buildOutcome(
        card: CardEntity,
        rating: ReviewRating,
        status: CardStatus,
        stepIndex: Int,
        difficulty: Double,
        stability: Double,
        intervalDays: Double,
        dueAt: Long,
        nowMs: Long
    ): SchedulingOutcome {
        val preliminary = card.copy(
            status = status,
            difficulty = difficulty,
            stability = stability,
            previousIntervalDays = card.intervalDays,
            intervalDays = intervalDays,
            learningStepIndex = stepIndex,
            reviewCount = card.reviewCount + 1,
            correctCount = card.correctCount + if (rating != ReviewRating.AGAIN) 1 else 0,
            lapses = card.lapses + if (rating == ReviewRating.AGAIN && card.reviewCount > 0) 1 else 0,
            lastReviewedAt = nowMs,
            dueAt = dueAt,
            updatedAt = nowMs
        )
        val updated = preliminary.copy(
            cramDifficulty = classifyRecallDifficulty(preliminary)
        )
        return SchedulingOutcome(
            updatedCard = updated,
            intervalDays = intervalDays,
            nextDueAt = dueAt,
            previewLabel = formatInterval(intervalDays)
        )
    }

    fun formatInterval(days: Double): String {
        val seconds = (days * 86400.0).roundToInt()
        val minutes = (days * 1440.0).roundToInt()
        return when {
            seconds < 60 -> "${max(10, seconds)}s"
            minutes < 60 -> "${minutes}m"
            days < 1.0 -> "${max(1, (days * 24.0).roundToInt())}h"
            days < 7.0 -> "${max(1, days.roundToInt())}d"
            days < 30.0 -> "${max(1, (days / 7.0).roundToInt())}w"
            days < 365.0 -> "${String.format("%.1f", days / 30.0)}mo"
            else -> "${String.format("%.1f", days / 365.0)}y"
        }
    }

    private fun initialStability(rating: ReviewRating): Double = W[rating.code - 1].coerceAtLeast(0.1)

    private fun initialDifficulty(rating: ReviewRating): Double {
        return (W[4] - exp(W[5] * (rating.code - 1)) + 1.0).coerceIn(1.0, 10.0)
    }

    private fun retrievability(elapsedDays: Double, stability: Double): Double {
        if (stability <= 0.0) return 0.9
        return (1.0 + elapsedDays / (9.0 * stability)).pow(-1.0)
    }

    private fun nextDifficulty(d: Double, rating: ReviewRating): Double {
        val delta = -W[6] * (rating.code - 3)
        val dPrime = d + delta * ((10.0 - d) / 9.0)
        val d0Easy = initialDifficulty(ReviewRating.GOOD)
        return (W[7] * d0Easy + (1.0 - W[7]) * dPrime).coerceIn(1.0, 10.0)
    }

    private fun stabilityAfterRecall(d: Double, s: Double, r: Double, rating: ReviewRating): Double {
        val hardPenalty = if (rating == ReviewRating.HARD) W[15] else 1.0
        val easyBonus = if (rating == ReviewRating.EASY) W[16] else 1.0
        val factor = 1.0 + exp(W[8]) * (11.0 - d) * s.pow(-W[9]) * (exp(W[10] * (1.0 - r)) - 1.0) * hardPenalty * easyBonus
        return (s * factor).coerceAtLeast(0.1)
    }

    private fun stabilityAfterForget(d: Double, s: Double, r: Double): Double {
        val next = W[11] * d.pow(-W[12]) * ((s + 1.0).pow(W[13]) - 1.0) * exp(W[14] * (1.0 - r))
        return min(s, next).coerceAtLeast(0.1)
    }

    private fun intervalFromStability(stability: Double, desiredRetention: Double): Double {
        val r = desiredRetention.coerceIn(0.70, 0.99)
        return 9.0 * stability * (1.0 / r - 1.0)
    }

    private fun fallbackSm2Interval(currentDays: Double, rating: ReviewRating): Double {
        val base = max(1.0, currentDays)
        return when (rating) {
            ReviewRating.AGAIN -> 1.0
            ReviewRating.HARD -> base * 1.2
            ReviewRating.GOOD -> base * 2.5
            ReviewRating.EASY -> base * 3.2
        }
    }
}
