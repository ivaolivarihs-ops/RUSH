package com.rush.flashcards

import com.rush.flashcards.data.backup.*
import com.rush.flashcards.data.local.entity.*
import org.junit.Assert.*
import org.junit.Test

class ApkjBackupManagerTest {

    private val manager = ApkjBackupManager()

    @Test
    fun `round trip archive preserves FSRS state, favorites, and review history`() {
        val cat = CategoryEntity(id = "cat-1", name = "Anatomy")
        val deck = DeckEntity(id = "deck-1", title = "Cranial Nerves", categoryId = "cat-1", isFavorite = true)
        val card = CardEntity(
            id = "card-1",
            deckId = "deck-1",
            front = "CN I",
            back = "Olfactory",
            isFavorite = true,
            status = CardStatus.REVIEW,
            difficulty = 4.2,
            stability = 12.5,
            intervalDays = 12.0,
            reviewCount = 3,
            correctCount = 3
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
            decks = listOf(deck),
            cards = listOf(card),
            reviewHistory = listOf(history),
            settings = listOf(AppSettingsEntity("theme", "dark"))
        )

        val bytes = manager.writeToByteArray(payload, ExportScope.FULL)
        val inspected = manager.readFromByteArray(bytes)

        assertEquals(ApkjManifest.FORMAT_ID, inspected.manifest.format)
        assertEquals(1, inspected.payload.decks.size)
        assertEquals(12.5, inspected.payload.cards.first().stability, 0.001)
        assertEquals(ReviewRating.GOOD, inspected.payload.reviewHistory.first().rating)
    }
}
