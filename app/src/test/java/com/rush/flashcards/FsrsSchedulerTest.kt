package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.domain.SchedulingSettings
import org.junit.Assert.*
import org.junit.Test

class FsrsSchedulerTest {
    private val settings = SchedulingSettings()

    @Test
    fun `new card follows Anki SM-2 intervals 1m 6m 10m 4d without 3-week jump`() {
        val card = CardEntity(id = "c1", deckId = "d1", front = "Q", back = "A", status = CardStatus.NEW)
        val previews = FsrsScheduler.previewAll(card, settings, nowMs = 1_000_000L)

        val again = previews[ReviewRating.AGAIN]!!
        val hard = previews[ReviewRating.HARD]!!
        val good = previews[ReviewRating.GOOD]!!
        val easy = previews[ReviewRating.EASY]!!

        assertEquals("1m", again.previewLabel)
        assertEquals("6m", hard.previewLabel)
        assertEquals("10m", good.previewLabel)
        assertEquals("4d", easy.previewLabel)
        assertEquals(4.0, easy.intervalDays, 0.001)
    }

    @Test
    fun `learning card graduates to 1d on second Good and progresses smoothly`() {
        val dayMs = 86_400_000L
        val newCard = CardEntity(id = "c1", deckId = "d1", front = "Q", back = "A", status = CardStatus.NEW)

        // First Good -> 10m (step 1)
        val step1 = FsrsScheduler.schedule(newCard, ReviewRating.GOOD, settings, nowMs = 1_000_000L)
        assertEquals(CardStatus.LEARNING, step1.updatedCard.status)
        assertEquals("10m", step1.previewLabel)

        // Second Good -> graduates to 1d
        val grad = FsrsScheduler.schedule(step1.updatedCard, ReviewRating.GOOD, settings, nowMs = 1_600_000L)
        assertEquals(CardStatus.REVIEW, grad.updatedCard.status)
        assertEquals(1.0, grad.intervalDays, 0.001)
        assertEquals("1d", grad.previewLabel)

        // Next Good 1 day later -> 3d (not 3 weeks!)
        val review2 = FsrsScheduler.schedule(grad.updatedCard, ReviewRating.GOOD, settings, nowMs = 1_600_000L + dayMs)
        assertEquals(3.0, review2.intervalDays, 0.001)
        assertEquals("3d", review2.previewLabel)
    }

    @Test
    fun `graduated card adapts stability and increases interval on Good`() {
        val card = CardEntity(
            id = "c1",
            deckId = "d1",
            front = "Q",
            back = "A",
            status = CardStatus.REVIEW,
            difficulty = 5.0,
            stability = 4.0,
            intervalDays = 4.0,
            reviewCount = 3,
            lastReviewedAt = 0L
        )
        val fourDaysMs = 4L * 86_400_000L
        val goodOutcome = FsrsScheduler.schedule(card, ReviewRating.GOOD, settings, nowMs = fourDaysMs)
        assertTrue(goodOutcome.intervalDays > card.intervalDays)
        assertTrue(goodOutcome.updatedCard.stability > card.stability)
        assertEquals(10.0, goodOutcome.intervalDays, 0.001)
    }

    @Test
    fun `lapsing on a review card moves it to relearning`() {
        val card = CardEntity(
            id = "c1",
            deckId = "d1",
            front = "Q",
            back = "A",
            status = CardStatus.REVIEW,
            difficulty = 5.0,
            stability = 10.0,
            intervalDays = 10.0,
            reviewCount = 4,
            lastReviewedAt = 0L
        )
        val outcome = FsrsScheduler.schedule(card, ReviewRating.AGAIN, settings, nowMs = 10L * 86_400_000L)
        assertEquals(CardStatus.RELEARNING, outcome.updatedCard.status)
        assertEquals(1, outcome.updatedCard.lapses)
    }
}
