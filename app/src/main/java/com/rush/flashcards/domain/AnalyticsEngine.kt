package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

enum class DeckPerformanceCategory(val label: String) {
    NEEDS_ATTENTION("Needs Attention"),
    HIGH_REP_SOLID("High Rep • Solid"),
    PERFORMING_WELL("Performing Well"),
    MODERATE("Moderate")
}

data class DeckAnalyticsSummary(
    val deck: DeckEntity,
    val pathLabel: String,
    val totalReviews: Int,
    val failedAttempts: Int,
    val accuracyPercent: Int,
    val avgFsrsDifficulty: Double,
    val difficultyDelta: Double,
    val accuracyTrendDelta: Int,
    val cardCount: Int,
    val category: DeckPerformanceCategory
)

data class DailyReviewTrend(
    val date: LocalDate,
    val correctCount: Int,
    val againCount: Int
) {
    val totalCount: Int get() = correctCount + againCount
}

data class PerformanceTrendSummary(
    val totalReviews: Int,
    val correctCount: Int,
    val againCount: Int,
    val accuracyPercent: Int,
    val earlyAccuracyPercent: Int,
    val recentAccuracyPercent: Int,
    val accuracyDeltaPercent: Int,
    val earlyAvgDifficulty: Double,
    val recentAvgDifficulty: Double,
    val difficultyDelta: Double
)

data class CardChallengeItem(
    val card: CardEntity,
    val reviewCount: Int,
    val failedCount: Int,
    val fsrsDifficulty: Double
)

data class DeckDetailAnalytics(
    val summary: DeckAnalyticsSummary,
    val avgStabilityDays: Double,
    val newCount: Int,
    val learningCount: Int,
    val reviewCount: Int,
    val relearningCount: Int,
    val challengingCards: List<CardChallengeItem>
)

data class StudyAnalyticsDashboard(
    val majorDecks: List<DeckAnalyticsSummary>,
    val subdecks: List<DeckAnalyticsSummary>,
    val dailyTrends: List<DailyReviewTrend>,
    val performanceTrend: PerformanceTrendSummary,
    val attentionDecks: List<DeckAnalyticsSummary>,
    val strongDecks: List<DeckAnalyticsSummary>
)

object AnalyticsEngine {

    fun buildDashboard(
        decks: List<DeckEntity>,
        cards: List<CardEntity>,
        history: List<ReviewHistoryEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): StudyAnalyticsDashboard {
        val majorDeckEntities = decks.filter { it.isMainDeck || it.parentDeckId == null }
        val subdeckEntities = decks.filter { !it.isMainDeck && it.parentDeckId != null }

        val majorSummaries = majorDeckEntities
            .map { buildDeckSummary(it, decks, cards, history, includeDescendants = true) }
            .filter { it.totalReviews > 0 }
            .sortedByDescending { it.totalReviews }

        val subdeckSummaries = subdeckEntities
            .map { buildDeckSummary(it, decks, cards, history, includeDescendants = false) }
            .filter { it.totalReviews > 0 }
            .sortedByDescending { it.totalReviews }

        val dailyTrends = buildDailyTrends(history, days = 14, today = today, zoneId = zoneId)
        val overallTrend = buildPerformanceTrend(history)

        val allActive = (subdeckSummaries + majorSummaries).distinctBy { it.deck.id }
        val attentionDecks = allActive
            .filter { it.category == DeckPerformanceCategory.NEEDS_ATTENTION }
            .sortedWith(compareByDescending<DeckAnalyticsSummary> { it.failedAttempts }.thenByDescending { it.avgFsrsDifficulty })

        val strongDecks = allActive
            .filter {
                it.category == DeckPerformanceCategory.PERFORMING_WELL ||
                    it.category == DeckPerformanceCategory.HIGH_REP_SOLID
            }
            .sortedByDescending { it.accuracyPercent }

        return StudyAnalyticsDashboard(
            majorDecks = majorSummaries,
            subdecks = subdeckSummaries,
            dailyTrends = dailyTrends,
            performanceTrend = overallTrend,
            attentionDecks = attentionDecks,
            strongDecks = strongDecks
        )
    }

    fun buildDeckDetailAnalytics(
        deckId: String,
        decks: List<DeckEntity>,
        cards: List<CardEntity>,
        history: List<ReviewHistoryEntity>
    ): DeckDetailAnalytics? {
        val deck = decks.firstOrNull { it.id == deckId } ?: return null
        val includeDescendants = deck.isMainDeck
        val summary = buildDeckSummary(deck, decks, cards, history, includeDescendants = includeDescendants)

        val scopeIds = if (includeDescendants) {
            DeckOrganizer.collectDescendantDeckIds(deck.id, decks).toSet()
        } else {
            setOf(deck.id)
        }
        val scopedCards = cards.filter { it.deckId in scopeIds }
        val scopedHistory = history.filter { it.deckId in scopeIds }
        val historyByCard = scopedHistory.groupBy { it.cardId }

        val avgStability = if (scopedCards.isNotEmpty()) {
            scopedCards.map { it.stability }.average()
        } else 0.0

        val challenging = scopedCards
            .map { c ->
                val cardHist = historyByCard[c.id].orEmpty()
                val fails = cardHist.count { it.rating == ReviewRating.AGAIN }.coerceAtLeast(c.lapses)
                CardChallengeItem(
                    card = c,
                    reviewCount = cardHist.size.coerceAtLeast(c.reviewCount),
                    failedCount = fails,
                    fsrsDifficulty = c.difficulty
                )
            }
            .filter { it.failedCount > 0 || it.fsrsDifficulty >= 5.5 }
            .sortedWith(compareByDescending<CardChallengeItem> { it.failedCount }.thenByDescending { it.fsrsDifficulty })
            .take(5)

        return DeckDetailAnalytics(
            summary = summary,
            avgStabilityDays = avgStability,
            newCount = scopedCards.count { it.status == CardStatus.NEW },
            learningCount = scopedCards.count { it.status == CardStatus.LEARNING },
            reviewCount = scopedCards.count { it.status == CardStatus.REVIEW },
            relearningCount = scopedCards.count { it.status == CardStatus.RELEARNING },
            challengingCards = challenging
        )
    }

    private fun buildDeckSummary(
        deck: DeckEntity,
        allDecks: List<DeckEntity>,
        allCards: List<CardEntity>,
        allHistory: List<ReviewHistoryEntity>,
        includeDescendants: Boolean
    ): DeckAnalyticsSummary {
        val scopeIds = if (includeDescendants) {
            DeckOrganizer.collectDescendantDeckIds(deck.id, allDecks).toSet()
        } else {
            setOf(deck.id)
        }
        val scopedCards = allCards.filter { it.deckId in scopeIds }
        val scopedHistory = allHistory.filter { it.deckId in scopeIds }.sortedBy { it.reviewedAt }

        val totalReviews = scopedHistory.size
        val failedAttempts = scopedHistory.count { it.rating == ReviewRating.AGAIN }
        val accuracyPercent = if (totalReviews > 0) {
            (((totalReviews - failedAttempts).toDouble() / totalReviews.toDouble()) * 100.0).roundToInt()
        } else 0

        val reviewedCards = scopedCards.filter { it.reviewCount > 0 }
        val avgDifficulty = if (reviewedCards.isNotEmpty()) {
            reviewedCards.map { it.difficulty }.average()
        } else if (scopedHistory.isNotEmpty()) {
            scopedHistory.map { it.difficultyAfter }.average()
        } else 5.0

        val trend = buildPerformanceTrend(scopedHistory)

        // Distinguish high repetition from genuine difficulty:
        // Needs Attention = high failure rate (>= 25%) OR high FSRS difficulty (>= 5.8) with failures
        // High Rep Solid = many reviews (>= 15) with high accuracy (>= 80%) and difficulty < 5.5
        val failRate = if (totalReviews > 0) failedAttempts.toDouble() / totalReviews.toDouble() else 0.0
        val category = when {
            totalReviews > 0 && (failRate >= 0.25 || (avgDifficulty >= 5.8 && failRate >= 0.12)) ->
                DeckPerformanceCategory.NEEDS_ATTENTION
            totalReviews >= 15 && accuracyPercent >= 80 && avgDifficulty < 5.5 ->
                DeckPerformanceCategory.HIGH_REP_SOLID
            totalReviews > 0 && accuracyPercent >= 80 && avgDifficulty < 5.5 ->
                DeckPerformanceCategory.PERFORMING_WELL
            else ->
                DeckPerformanceCategory.MODERATE
        }

        return DeckAnalyticsSummary(
            deck = deck,
            pathLabel = DeckOrganizer.buildDeckPathLabel(deck.id, allDecks),
            totalReviews = totalReviews,
            failedAttempts = failedAttempts,
            accuracyPercent = accuracyPercent,
            avgFsrsDifficulty = avgDifficulty,
            difficultyDelta = trend.difficultyDelta,
            accuracyTrendDelta = trend.accuracyDeltaPercent,
            cardCount = scopedCards.size,
            category = category
        )
    }

    fun buildDailyTrends(
        history: List<ReviewHistoryEntity>,
        days: Int = 14,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<DailyReviewTrend> {
        val startDate = today.minusDays((days - 1).toLong())
        val byDate = history.groupBy {
            Instant.ofEpochMilli(it.reviewedAt).atZone(zoneId).toLocalDate()
        }
        return (0 until days).map { offset ->
            val d = startDate.plusDays(offset.toLong())
            val entries = byDate[d].orEmpty()
            val again = entries.count { it.rating == ReviewRating.AGAIN }
            val correct = entries.size - again
            DailyReviewTrend(date = d, correctCount = correct, againCount = again)
        }
    }

    fun buildPerformanceTrend(history: List<ReviewHistoryEntity>): PerformanceTrendSummary {
        if (history.isEmpty()) {
            return PerformanceTrendSummary(
                totalReviews = 0,
                correctCount = 0,
                againCount = 0,
                accuracyPercent = 0,
                earlyAccuracyPercent = 0,
                recentAccuracyPercent = 0,
                accuracyDeltaPercent = 0,
                earlyAvgDifficulty = 5.0,
                recentAvgDifficulty = 5.0,
                difficultyDelta = 0.0
            )
        }

        val sorted = history.sortedBy { it.reviewedAt }
        val total = sorted.size
        val again = sorted.count { it.rating == ReviewRating.AGAIN }
        val correct = total - again
        val overallAcc = ((correct.toDouble() / total.toDouble()) * 100.0).roundToInt()

        val splitIdx = (total / 2).coerceAtLeast(1)
        val early = if (total >= 2) sorted.subList(0, splitIdx) else sorted
        val recent = if (total >= 2) sorted.subList(splitIdx, total) else sorted

        val earlyAcc = (((early.count { it.rating != ReviewRating.AGAIN }).toDouble() / early.size) * 100.0).roundToInt()
        val recentAcc = (((recent.count { it.rating != ReviewRating.AGAIN }).toDouble() / recent.size) * 100.0).roundToInt()
        val earlyDiff = early.map { it.difficultyAfter }.average()
        val recentDiff = recent.map { it.difficultyAfter }.average()

        return PerformanceTrendSummary(
            totalReviews = total,
            correctCount = correct,
            againCount = again,
            accuracyPercent = overallAcc,
            earlyAccuracyPercent = earlyAcc,
            recentAccuracyPercent = recentAcc,
            accuracyDeltaPercent = recentAcc - earlyAcc,
            earlyAvgDifficulty = earlyDiff,
            recentAvgDifficulty = recentDiff,
            difficultyDelta = recentDiff - earlyDiff
        )
    }
}
