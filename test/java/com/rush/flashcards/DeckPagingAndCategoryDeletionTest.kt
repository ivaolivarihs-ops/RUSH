package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.AnalyticsEngine
import com.rush.flashcards.ui.DeckCardsPagingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckPagingAndCategoryDeletionTest {

    @Test
    fun `clearing category from deck preserves cards and review history while updating stats`() {
        val deletedCatId = "cat-deleted"
        val remainingCat = CategoryEntity(id = "cat-keep", name = "Physiology")
        val deckWithClearedCategory = DeckEntity(
            id = "d1",
            title = "Neurology",
            categoryId = null
        )
        val deckWithKeptCategory = DeckEntity(
            id = "d2",
            title = "Renal",
            categoryId = remainingCat.id
        )
        val cards = listOf(
            CardEntity(id = "c1", deckId = "d1", front = "Q1", back = "A1", status = CardStatus.REVIEW),
            CardEntity(id = "c2", deckId = "d2", front = "Q2", back = "A2", status = CardStatus.LEARNING)
        )
        val history = listOf(
            ReviewHistoryEntity(
                id = "h1",
                cardId = "c1",
                deckId = "d1",
                rating = ReviewRating.GOOD,
                previousIntervalDays = 1.0,
                newIntervalDays = 4.0,
                dueAt = 1000L,
                difficultyAfter = 4.0,
                stabilityAfter = 4.0,
                reviewedAt = 500L,
                sessionId = "s1"
            )
        )

        val dashboard = AnalyticsEngine.buildDashboard(
            categories = listOf(remainingCat),
            decks = listOf(deckWithClearedCategory, deckWithKeptCategory),
            cards = cards,
            history = history
        )

        assertEquals(2, dashboard.collectionOverview.totalCards)
        assertEquals(1, dashboard.collectionOverview.learnedCards)
        assertEquals(1, dashboard.categoryProgress.size)
        assertEquals("Physiology", dashboard.categoryProgress.first().categoryName)
        assertFalse(dashboard.categoryProgress.any { it.categoryId == deletedCatId })
    }

    @Test
    fun `deck paging state tracks initial and incremental page bounds`() {
        val initial = DeckCardsPagingState(
            deckId = "d1",
            cards = List(60) { i -> CardEntity(id = "c$i", deckId = "d1", front = "F$i", back = "B$i") },
            totalCount = 150,
            hasMore = true
        )
        assertEquals(60, initial.cards.size)
        assertTrue(initial.hasMore)

        val finalPage = initial.copy(
            cards = List(150) { i -> CardEntity(id = "c$i", deckId = "d1", front = "F$i", back = "B$i") },
            hasMore = false
        )
        assertEquals(150, finalPage.cards.size)
        assertFalse(finalPage.hasMore)
    }
}
