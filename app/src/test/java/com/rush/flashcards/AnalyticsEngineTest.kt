package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.AnalyticsEngine
import com.rush.flashcards.domain.DeckPerformanceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class AnalyticsEngineTest {

    @Test
    fun `buildDashboard ranks major decks and subdecks and distinguishes strong high-rep from needs attention`() {
        val major1 = DeckEntity(id = "m1", title = "Anatomy", isMainDeck = true)
        val sub1 = DeckEntity(id = "s1", title = "Cranial Nerves", parentDeckId = "m1")
        val major2 = DeckEntity(id = "m2", title = "Pharmacology", isMainDeck = true)
        val sub2 = DeckEntity(id = "s2", title = "Beta Blockers", parentDeckId = "m2")
        val decks = listOf(major1, sub1, major2, sub2)

        val cards = listOf(
            CardEntity(id = "c1", deckId = "s1", front = "CN I", back = "Olfactory", difficulty = 3.2, status = CardStatus.REVIEW),
            CardEntity(id = "c2", deckId = "s2", front = "Propranolol", back = "Non-selective", difficulty = 8.4, status = CardStatus.RELEARNING)
        )

        val now = 1_700_000_000_000L
        val dayMs = 86_400_000L
        val history = mutableListOf<ReviewHistoryEntity>()
        // s1: 8 high-accuracy GOOD/EASY reviews
        repeat(8) { idx ->
            history.add(
                ReviewHistoryEntity(
                    id = "h1_$idx",
                    cardId = "c1",
                    deckId = "s1",
                    rating = ReviewRating.GOOD,
                    studyMode = StudyMode.RECALL,
                    reviewedAt = now - (7 - idx) * dayMs,
                    difficultyAfter = 3.2
                )
            )
        }
        // s2: 6 struggling AGAIN/HARD reviews
        repeat(6) { idx ->
            history.add(
                ReviewHistoryEntity(
                    id = "h2_$idx",
                    cardId = "c2",
                    deckId = "s2",
                    rating = if (idx < 4) ReviewRating.AGAIN else ReviewRating.HARD,
                    studyMode = StudyMode.RECALL,
                    reviewedAt = now - (5 - idx) * dayMs,
                    difficultyAfter = 8.4
                )
            )
        }

        val dashboard = AnalyticsEngine.buildDashboard(
            allDecks = decks,
            allCards = cards,
            allHistory = history,
            nowMs = now,
            zoneId = ZoneId.of("UTC")
        )

        assertEquals(2, dashboard.mostRepeatedMajorDecks.size)
        assertEquals("m1", dashboard.mostRepeatedMajorDecks.first().deckId)
        assertEquals(8, dashboard.mostRepeatedMajorDecks.first().totalReviews)

        assertEquals(2, dashboard.mostRepeatedSubdecks.size)
        assertEquals("s1", dashboard.mostRepeatedSubdecks.first().deckId)

        val s1Summary = dashboard.mostRepeatedSubdecks.first { it.deckId == "s1" }
        val s2Summary = dashboard.mostRepeatedSubdecks.first { it.deckId == "s2" }
        assertEquals(DeckPerformanceCategory.HIGH_REP_STRONG, s1Summary.category)
        assertEquals(DeckPerformanceCategory.NEEDS_ATTENTION, s2Summary.category)
        assertTrue(dashboard.needsAttentionDecks.any { it.deckId == "s2" })
        assertTrue(dashboard.performingWellDecks.any { it.deckId == "s1" })
    }
}
