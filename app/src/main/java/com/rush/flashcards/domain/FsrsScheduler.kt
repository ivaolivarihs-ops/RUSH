package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.ReviewRating
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ReviewOrder {
    DUE_FIRST,
    NEW_FIRST,
    MIXED
}

@Serializable
data class SchedulingSettings(
    val fsrsEnabled: Boolean = false,
    val desiredRetention: Double = 0.90,
    val learningStepsMinutes: List<Int> = listOf(1, 10),
    val relearningStepsMinutes: List<Int> = listOf(10),
    val graduatingIntervalDays: Int = 1,
    val easyIntervalDays: Int = 4,
    val startingEase: Double = 2.50,
    val easyBonus: Double = 1.30,
    val hardIntervalMultiplier: Double = 1.20,
    val lapseNewIntervalMultiplier: Double = 0.50,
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
 * Anki SM-2 (V2/V3) spaced repetition scheduler.
 *
 * Implements Anki's standard learning steps, graduating interval (1d), easy interval (4d),
 * per-card ease factor (starting 250%, minimum 130%), overdue delay bonus,
 * hard multiplier (1.2x), easy bonus (1.3x), and relearning lapses.
 */
object FsrsScheduler {
    private const val DAY_MS = 86_400_000L
    private const val MIN_MS = 60_000L
    private const val MIN_EASE = 1.30
    private const val MAX_EASE = 3.50

    /**
     * Automatically classifies a card into EASY, MODERATE, DIFFICULT, or NONE
     * strictly from its RECALL performance and review history.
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

        val currentEase = difficultyToEase(card.difficulty, settings.startingEase)
        val isNewOrLearning = card.status == CardStatus.NEW || card.status == CardStatus.LEARNING
        val isRelearning = card.status == CardStatus.RELEARNING

        // 1. NEW / LEARNING queue (Anki default steps: 1m, 10m; graduate 1d; easy 4d)
        if (isNewOrLearning) {
            val steps = settings.learningStepsMinutes.ifEmpty { listOf(1, 10) }
            val stepIdx = card.learningStepIndex.coerceIn(0, steps.lastIndex)

            when (rating) {
                ReviewRating.AGAIN -> {
                    val mins = steps.first().coerceAtLeast(1)
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.LEARNING,
                        stepIndex = 0,
                        difficulty = easeToDifficulty(currentEase),
                        stability = card.stability,
                        intervalDays = mins / 1440.0,
                        dueAt = nowMs + mins * MIN_MS,
                        nowMs = nowMs
                    )
                }
                ReviewRating.HARD -> {
                    val mins = if (stepIdx == 0 && steps.size >= 2) {
                        max(1, ((steps[0] + steps[1]) / 2.0).roundToInt()) // Anki: avg(1, 10) = 6m
                    } else {
                        max(1, (steps[stepIdx] * 1.5).roundToInt())
                    }
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.LEARNING,
                        stepIndex = stepIdx,
                        difficulty = easeToDifficulty(currentEase),
                        stability = card.stability,
                        intervalDays = mins / 1440.0,
                        dueAt = nowMs + mins * MIN_MS,
                        nowMs = nowMs
                    )
                }
                ReviewRating.GOOD -> {
                    val nextStep = stepIdx + 1
                    if (nextStep < steps.size) {
                        val mins = steps[nextStep].coerceAtLeast(1)
                        return buildOutcome(
                            card = card,
                            rating = rating,
                            status = CardStatus.LEARNING,
                            stepIndex = nextStep,
                            difficulty = easeToDifficulty(currentEase),
                            stability = card.stability,
                            intervalDays = mins / 1440.0,
                            dueAt = nowMs + mins * MIN_MS,
                            nowMs = nowMs
                        )
                    }
                    // Graduate to REVIEW at graduatingIntervalDays (1d)
                    val gradDays = settings.graduatingIntervalDays.coerceIn(1, settings.maxIntervalDays)
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.REVIEW,
                        stepIndex = 0,
                        difficulty = easeToDifficulty(currentEase),
                        stability = gradDays.toDouble(),
                        intervalDays = gradDays.toDouble(),
                        dueAt = nowMs + gradDays * DAY_MS,
                        nowMs = nowMs
                    )
                }
                ReviewRating.EASY -> {
                    // Graduate immediately at easyIntervalDays (4d) and boost ease (+0.15)
                    val easyDays = settings.easyIntervalDays.coerceIn(1, settings.maxIntervalDays)
                    val newEase = (currentEase + 0.15).coerceIn(MIN_EASE, MAX_EASE)
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.REVIEW,
                        stepIndex = 0,
                        difficulty = easeToDifficulty(newEase),
                        stability = easyDays.toDouble(),
                        intervalDays = easyDays.toDouble(),
                        dueAt = nowMs + easyDays * DAY_MS,
                        nowMs = nowMs
                    )
                }
            }
        }

        // 2. RELEARNING queue (Anki default step: 10m)
        if (isRelearning) {
            val steps = settings.relearningStepsMinutes.ifEmpty { listOf(10) }
            val stepIdx = card.learningStepIndex.coerceIn(0, steps.lastIndex)
            val baseResumeDays = max(1, (max(1.0, card.previousIntervalDays) * settings.lapseNewIntervalMultiplier).roundToInt())

            when (rating) {
                ReviewRating.AGAIN -> {
                    val mins = steps.first().coerceAtLeast(1)
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.RELEARNING,
                        stepIndex = 0,
                        difficulty = easeToDifficulty(currentEase),
                        stability = card.stability,
                        intervalDays = mins / 1440.0,
                        dueAt = nowMs + mins * MIN_MS,
                        nowMs = nowMs
                    )
                }
                ReviewRating.HARD -> {
                    val mins = max(1, (steps[stepIdx] * 1.5).roundToInt())
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.RELEARNING,
                        stepIndex = stepIdx,
                        difficulty = easeToDifficulty(currentEase),
                        stability = card.stability,
                        intervalDays = mins / 1440.0,
                        dueAt = nowMs + mins * MIN_MS,
                        nowMs = nowMs
                    )
                }
                ReviewRating.GOOD -> {
                    val nextStep = stepIdx + 1
                    if (nextStep < steps.size) {
                        val mins = steps[nextStep].coerceAtLeast(1)
                        return buildOutcome(
                            card = card,
                            rating = rating,
                            status = CardStatus.RELEARNING,
                            stepIndex = nextStep,
                            difficulty = easeToDifficulty(currentEase),
                            stability = card.stability,
                            intervalDays = mins / 1440.0,
                            dueAt = nowMs + mins * MIN_MS,
                            nowMs = nowMs
                        )
                    }
                    val days = baseResumeDays.coerceAtMost(settings.maxIntervalDays)
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.REVIEW,
                        stepIndex = 0,
                        difficulty = easeToDifficulty(currentEase),
                        stability = days.toDouble(),
                        intervalDays = days.toDouble(),
                        dueAt = nowMs + days * DAY_MS,
                        nowMs = nowMs
                    )
                }
                ReviewRating.EASY -> {
                    val days = max(settings.easyIntervalDays, (baseResumeDays * settings.easyBonus).roundToInt())
                        .coerceAtMost(settings.maxIntervalDays)
                    val newEase = (currentEase + 0.15).coerceIn(MIN_EASE, MAX_EASE)
                    return buildOutcome(
                        card = card,
                        rating = rating,
                        status = CardStatus.REVIEW,
                        stepIndex = 0,
                        difficulty = easeToDifficulty(newEase),
                        stability = days.toDouble(),
                        intervalDays = days.toDouble(),
                        dueAt = nowMs + days * DAY_MS,
                        nowMs = nowMs
                    )
                }
            }
        }

        // 3. REVIEW queue (Anki SM-2 V2/V3)
        val currentInterval = max(1.0, card.intervalDays)
        val overdueDelay = max(0.0, elapsedDays - currentInterval)

        if (rating == ReviewRating.AGAIN) {
            val relearnMins = settings.relearningStepsMinutes.firstOrNull()?.coerceAtLeast(1) ?: 10
            val newEase = (currentEase - 0.20).coerceIn(MIN_EASE, MAX_EASE)
            return buildOutcome(
                card = card,
                rating = rating,
                status = CardStatus.RELEARNING,
                stepIndex = 0,
                difficulty = easeToDifficulty(newEase),
                stability = max(1.0, currentInterval * settings.lapseNewIntervalMultiplier),
                intervalDays = relearnMins / 1440.0,
                dueAt = nowMs + relearnMins * MIN_MS,
                nowMs = nowMs
            )
        }

        val hardInterval = max(
            currentInterval + 1.0,
            (currentInterval + overdueDelay * 0.25) * settings.hardIntervalMultiplier
        ).roundToInt().toDouble()

        val goodInterval = max(
            hardInterval + 1.0,
            (currentInterval + overdueDelay * 0.50) * currentEase
        ).roundToInt().toDouble()

        val easyInterval = max(
            goodInterval + 1.0,
            (currentInterval + overdueDelay) * currentEase * settings.easyBonus
        ).roundToInt().toDouble()

        val (newEase, chosenDays) = when (rating) {
            ReviewRating.HARD -> (currentEase - 0.15).coerceIn(MIN_EASE, MAX_EASE) to hardInterval
            ReviewRating.GOOD -> currentEase to goodInterval
            ReviewRating.EASY -> (currentEase + 0.15).coerceIn(MIN_EASE, MAX_EASE) to easyInterval
            ReviewRating.AGAIN -> currentEase to 1.0
        }

        val clampedDays = chosenDays.roundToInt().coerceIn(1, settings.maxIntervalDays)
        return buildOutcome(
            card = card,
            rating = rating,
            status = CardStatus.REVIEW,
            stepIndex = 0,
            difficulty = easeToDifficulty(newEase),
            stability = clampedDays.toDouble(),
            intervalDays = clampedDays.toDouble(),
            dueAt = nowMs + clampedDays * DAY_MS,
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

    private fun difficultyToEase(difficulty: Double, startingEase: Double): Double {
        return (startingEase + (5.0 - difficulty) * 0.25).coerceIn(MIN_EASE, MAX_EASE)
    }

    private fun easeToDifficulty(ease: Double): Double {
        return (5.0 - (ease - 2.50) / 0.25).coerceIn(1.0, 10.0)
    }
}
