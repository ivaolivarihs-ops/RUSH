package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.AnalyticsEngine
import com.rush.flashcards.domain.DeckPerformanceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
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
        // s1: 16 high-accuracy GOOD reviews
        repeat(16) { idx ->
            history.add(
                ReviewHistoryEntity(
                    id = "h1_$idx",
                    cardId = "c1",
                    deckId = "s1",
                    rating = ReviewRating.GOOD,
                    previousIntervalDays = 1.0,
                    newIntervalDays = 3.0,
                    dueAt = now + 3 * dayMs,
                    difficultyAfter = 3.2,
                    stabilityAfter = 4.5,
                    reviewedAt = now - (15 - idx) * dayMs,
                    sessionId = "sess1"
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
                    previousIntervalDays = 1.0,
                    newIntervalDays = 0.01,
                    dueAt = now + 60_000L,
                    difficultyAfter = 8.4,
                    stabilityAfter = 0.8,
                    reviewedAt = now - (5 - idx) * dayMs,
                    sessionId = "sess2"
                )
            )
        }

        val dashboard = AnalyticsEngine.buildDashboard(
            decks = decks,
            cards = cards,
            history = history,
            today = LocalDate.of(2023, 11, 14),
            zoneId = ZoneId.of("UTC")
        )

        assertEquals(2, dashboard.majorDecks.size)
        assertEquals("m1", dashboard.majorDecks.first().deck.id)
        assertEquals(16, dashboard.majorDecks.first().totalReviews)

        assertEquals(2, dashboard.subdecks.size)
        assertEquals("s1", dashboard.subdecks.first().deck.id)

        val s1Summary = dashboard.subdecks.first { it.deck.id == "s1" }
        val s2Summary = dashboard.subdecks.first { it.deck.id == "s2" }
        assertEquals(DeckPerformanceCategory.HIGH_REP_SOLID, s1Summary.category)
        assertEquals(DeckPerformanceCategory.NEEDS_ATTENTION, s2Summary.category)
        assertTrue(dashboard.attentionDecks.any { it.deck.id == "s2" })
        assertTrue(dashboard.strongDecks.any { it.deck.id == "s1" })
    }
}
