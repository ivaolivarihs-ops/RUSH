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
    val maxReviewsPerDay: Int = 200,
    val enableFuzz: Boolean = false
)

data class SchedulingOutcome(
    val updatedCard: CardEntity,
    val intervalDays: Double,
    val nextDueAt: Long,
    val previewLabel: String
)

/**
 * Official FSRS4Anki v6.1.3 (FSRS-6, 21-parameter) Spaced Repetition Scheduler.
 * Ported directly from fsrs4anki-6.1.3/fsrs4anki_scheduler.js for offline Kotlin/Android execution.
 */
object FsrsScheduler {
    // Official FSRS4Anki v6.1.3 default 21 parameters (w[0]..w[20])
    private val W = doubleArrayOf(
        0.212, 1.2931, 2.3065, 8.2956,   // w0..w3: initial stability for Again, Hard, Good, Easy
        6.4133, 0.8334, 3.0194, 0.001,   // w4..w7: initial difficulty, slope, delta, mean reversion
        1.8722, 0.1666, 0.796,           // w8..w10: recall stability parameters
        1.4835, 0.0614, 0.2629, 1.6483,  // w11..w14: forget (lapse) stability parameters
        0.6014, 1.8729,                  // w15..w16: hard penalty & easy bonus
        0.5425, 0.0912, 0.0658,          // w17..w19: short-term stability parameters
        0.1542                           // w20: power forgetting curve decay
    )

    private val DECAY = -W[20]
    private val FACTOR = 0.9.pow(1.0 / DECAY) - 1.0

    private const val DAY_MS = 86_400_000L
    private const val MIN_MS = 60_000L

    /**
     * Automatically classifies a card into EASY, MODERATE, DIFFICULT, or NONE
     * strictly from its RECALL FSRS-6 performance and review history.
     */
    fun classifyRecallDifficulty(card: CardEntity): CramDifficulty {
        if (card.reviewCount <= 0) return CramDifficulty.NONE
        val accuracy = card.correctCount.toDouble() / card.reviewCount.toDouble()
        return when {
            card.status == CardStatus.RELEARNING ||
                card.lapses >= 2 ||
                card.difficulty >= 5.8 ||
                accuracy < 0.60 -> CramDifficulty.DIFFICULT
            card.lapses == 0 &&
                card.difficulty <= 4.5 &&
                accuracy >= 0.85 &&
                card.status == CardStatus.REVIEW -> CramDifficulty.EASY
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

        val isNew = card.status == CardStatus.NEW && card.reviewCount == 0
        val isLearningOrRelearning = card.status == CardStatus.NEW ||
            card.status == CardStatus.LEARNING ||
            card.status == CardStatus.RELEARNING

        val steps = if (card.status == CardStatus.RELEARNING) {
            settings.relearningStepsMinutes
        } else {
            settings.learningStepsMinutes
        }

        // Update FSRS-6 Difficulty & Stability
        val (newDifficulty, newStability) = if (isNew || card.stability <= 0.0) {
            initDifficulty(rating) to initStability(rating)
        } else if (isLearningOrRelearning) {
            // FSRS-6 short-term stability & difficulty update during learning/relearning
            val dNext = nextDifficulty(card.difficulty, rating)
            val sNext = nextShortTermStability(card.stability, rating)
            dNext to sNext
        } else {
            // Review card: power forgetting curve + recall/forget stability
            val r = forgettingCurve(elapsedDays, card.stability)
            val dNext = nextDifficulty(card.difficulty, rating)
            val sNext = if (rating == ReviewRating.AGAIN) {
                nextForgetStability(card.difficulty, card.stability, r)
            } else {
                nextRecallStability(card.difficulty, card.stability, r, rating)
            }
            dNext to sNext
        }

        // Learning / Relearning step handling (FSRS4Anki leaves sub-day steps to deck options)
        if (isLearningOrRelearning && steps.isNotEmpty()) {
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
                    // Graduate to REVIEW using FSRS-6 next_interval
                }
                ReviewRating.EASY -> {
                    // Graduate immediately to REVIEW using FSRS-6 next_interval
                }
            }
        }

        // Lapsing a Review card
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

        // Graduated / Review interval calculation using FSRS-6 next_interval + ordering constraints
        val scheduledDays = if (settings.fsrsEnabled) {
            val goodS = if (isNew || card.stability <= 0.0) {
                initStability(ReviewRating.GOOD)
            } else if (isLearningOrRelearning) {
                nextShortTermStability(card.stability, ReviewRating.GOOD)
            } else {
                val r = forgettingCurve(elapsedDays, card.stability)
                nextRecallStability(card.difficulty, card.stability, r, ReviewRating.GOOD)
            }
            val goodBase = nextInterval(goodS, settings)

            when (rating) {
                ReviewRating.HARD -> {
                    val hardRaw = nextInterval(newStability, settings)
                    min(hardRaw, goodBase)
                }
                ReviewRating.GOOD -> {
                    if (isLearningOrRelearning) {
                        goodBase
                    } else {
                        val hardRaw = nextInterval(
                            nextRecallStability(card.difficulty, card.stability, forgettingCurve(elapsedDays, card.stability), ReviewRating.HARD),
                            settings
                        )
                        val hardClamped = min(hardRaw, goodBase)
                        max(goodBase, hardClamped + 1).coerceAtMost(settings.maxIntervalDays)
                    }
                }
                ReviewRating.EASY -> {
                    val easyRaw = nextInterval(newStability, settings)
                    max(easyRaw, goodBase + 1).coerceAtMost(settings.maxIntervalDays)
                }
                ReviewRating.AGAIN -> 1
            }
        } else {
            fallbackSm2Interval(card.intervalDays, rating).roundToInt().coerceIn(1, settings.maxIntervalDays)
        }

        val due = nowMs + scheduledDays * DAY_MS

        return buildOutcome(
            card = card,
            rating = rating,
            status = CardStatus.REVIEW,
            stepIndex = 0,
            difficulty = newDifficulty,
            stability = newStability,
            intervalDays = scheduledDays.toDouble(),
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

    private fun constrainDifficulty(d: Double): Double {
        val rounded = (d * 100.0).roundToInt() / 100.0
        return rounded.coerceIn(1.0, 10.0)
    }

    private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0

    fun forgettingCurve(elapsedDays: Double, stability: Double): Double {
        if (stability <= 0.0) return 0.9
        return (1.0 + FACTOR * elapsedDays / stability).pow(DECAY)
    }

    private fun nextInterval(stability: Double, settings: SchedulingSettings): Int {
        val r = settings.desiredRetention.coerceIn(0.75, 0.95)
        val raw = (stability / FACTOR) * (r.pow(1.0 / DECAY) - 1.0)
        return raw.roundToInt().coerceIn(1, settings.maxIntervalDays)
    }

    private fun initDifficulty(rating: ReviewRating): Double {
        return constrainDifficulty(W[4] - exp(W[5] * (rating.code - 1)) + 1.0)
    }

    private fun initStability(rating: ReviewRating): Double {
        return round2(max(W[rating.code - 1], 0.1))
    }

    private fun linearDamping(deltaD: Double, oldD: Double): Double {
        return deltaD * (10.0 - oldD) / 9.0
    }

    private fun nextDifficulty(d: Double, rating: ReviewRating): Double {
        val deltaD = -W[6] * (rating.code - 3)
        val nextD = d + linearDamping(deltaD, d)
        val meanReverted = W[7] * initDifficulty(ReviewRating.EASY) + (1.0 - W[7]) * nextD
        return constrainDifficulty(meanReverted)
    }

    private fun nextShortTermStability(s: Double, rating: ReviewRating): Double {
        var sinc = exp(W[17] * (rating.code - 3 + W[18])) * s.pow(-W[19])
        if (rating.code >= 3) {
            sinc = max(sinc, 1.0)
        }
        return round2((s * sinc).coerceAtLeast(0.1))
    }

    private fun nextRecallStability(d: Double, s: Double, r: Double, rating: ReviewRating): Double {
        val hardPenalty = if (rating == ReviewRating.HARD) W[15] else 1.0
        val easyBonus = if (rating == ReviewRating.EASY) W[16] else 1.0
        val factor = 1.0 + exp(W[8]) *
            (11.0 - d) *
            s.pow(-W[9]) *
            (exp((1.0 - r) * W[10]) - 1.0) *
            hardPenalty *
            easyBonus
        return round2((s * factor).coerceAtLeast(0.1))
    }

    private fun nextForgetStability(d: Double, s: Double, r: Double): Double {
        val sMin = s / exp(W[17] * W[18])
        val next = W[11] *
            d.pow(-W[12]) *
            ((s + 1.0).pow(W[13]) - 1.0) *
            exp((1.0 - r) * W[14])
        return round2(min(next, sMin).coerceAtLeast(0.1))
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
