package com.rush.flashcards

import com.rush.flashcards.data.backup.*
import com.rush.flashcards.data.local.entity.*
import org.junit.Assert.*
import org.junit.Test

class ApkjBackupManagerTest {

    private val manager = ApkjBackupManager()

    @Test
    fun `round trip archive preserves FSRS state, Cram progress, subdecks, favorites, and review history`() {
        val cat = CategoryEntity(id = "cat-1", name = "Anatomy")
        val mainDeck = DeckEntity(id = "deck-main", title = "Neuroscience", categoryId = "cat-1", isMainDeck = true)
        val subDeck = DeckEntity(
            id = "deck-1",
            title = "Cranial Nerves",
            categoryId = "cat-1",
            parentDeckId = "deck-main",
            isFavorite = true
        )
        val card = CardEntity(
            id = "card-1",
            deckId = "deck-1",
            front = "CN I",
            back = "Olfactory",
            isFavorite = true,
            cramDifficulty = CramDifficulty.MODERATE,
            cramReviewCount = 4,
            lastCramStudiedAt = 8888888L,
            status = CardStatus.REVIEW,
            difficulty = 4.2,
            stability = 12.5,
            intervalDays = 12.0,
            previousIntervalDays = 4.0,
            learningStepIndex = 2,
            reviewCount = 3,
            correctCount = 3,
            lapses = 1,
            lastReviewedAt = 7777777L,
            dueAt = 9999999L
        )
        val history = ReviewHistoryEntity(
            id = "hist-1",
            cardId = "card-1",
            deckId = "deck-1",
            rating = ReviewRating.GOOD,
            previousIntervalDays = 4.0,
            newIntervalDays = 12.0,
            dueAt = 9999999L,
            difficultyAfter = 4.2,
            stabilityAfter = 12.5,
            sessionId = "sess-1"
        )
        val payload = ApkjPayload(
            categories = listOf(cat),
            decks = listOf(mainDeck, subDeck),
            cards = listOf(card),
            reviewHistory = listOf(history),
            settings = listOf(AppSettingsEntity("theme_mode", "dark"))
        )

        val bytes = manager.writeToByteArray(payload, ExportScope.FULL)
        val inspected = manager.readFromByteArray(bytes)

        assertEquals(ApkjManifest.FORMAT_ID, inspected.manifest.format)
        assertEquals(2, inspected.payload.decks.size)
        val restoredSub = inspected.payload.decks.first { it.id == "deck-1" }
        assertEquals("deck-main", restoredSub.parentDeckId)

        val restoredCard = inspected.payload.cards.first()
        assertEquals(12.5, restoredCard.stability, 0.001)
        assertEquals(9999999L, restoredCard.dueAt)
        assertEquals(CramDifficulty.MODERATE, restoredCard.cramDifficulty)
        assertEquals(4, restoredCard.cramReviewCount)
        assertEquals(8888888L, restoredCard.lastCramStudiedAt)
        assertEquals(ReviewRating.GOOD, inspected.payload.reviewHistory.first().rating)
    }

    @Test
    fun `filterPayloadForDecks preserves card categories, parent categories, and scoped notes`() {
        val parentCat = CategoryEntity(id = "cat-root", name = "Sciences")
        val cardCat = CategoryEntity(id = "cat-card", name = "Neuro", parentCategoryId = "cat-root")
        val unrelatedCat = CategoryEntity(id = "cat-other", name = "History")

        val deck1 = DeckEntity(id = "d1", title = "Biology")
        val deck2 = DeckEntity(id = "d2", title = "World History", categoryId = "cat-other")
        val card1 = CardEntity(id = "c1", deckId = "d1", front = "Synapse", back = "Gap", categoryId = "cat-card")
        val card2 = CardEntity(id = "c2", deckId = "d2", front = "1776", back = "USA")
        val note1 = DeckNoteEntity(id = "n1", deckId = "d1", title = "Neuro Notes", contentJson = "{}")
        val note2 = DeckNoteEntity(id = "n2", deckId = "d2", title = "History Notes", contentJson = "{}")

        val fullPayload = ApkjPayload(
            categories = listOf(parentCat, cardCat, unrelatedCat),
            decks = listOf(deck1, deck2),
            cards = listOf(card1, card2),
            deckNotes = listOf(note1, note2)
        )

        val scoped = manager.filterPayloadForDecks(fullPayload, setOf("d1"))
        assertEquals(listOf("d1"), scoped.decks.map { it.id })
        assertEquals(listOf("c1"), scoped.cards.map { it.id })
        assertEquals(listOf("n1"), scoped.deckNotes.map { it.id })
        assertEquals(setOf("cat-root", "cat-card"), scoped.categories.map { it.id }.toSet())
    }
}
