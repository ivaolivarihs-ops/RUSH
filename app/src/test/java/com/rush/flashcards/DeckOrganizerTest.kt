package com.rush.flashcards

import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.domain.DeckOrganizer
import org.junit.Assert.*
import org.junit.Test

class DeckOrganizerTest {

    @Test
    fun `buildStudyQueue prioritizes difficult cards before learning, new, and known`() {
        val known = CardEntity(id = "1", deckId = "d", front = "K", back = "A", status = CardStatus.KNOWN)
        val newCard = CardEntity(id = "2", deckId = "d", front = "N", back = "A", status = CardStatus.NEW)
        val difficult = CardEntity(id = "3", deckId = "d", front = "D", back = "A", status = CardStatus.DIFFICULT)

        val queue = DeckOrganizer.buildStudyQueue(listOf(known, newCard, difficult))
        assertEquals(listOf("3", "2", "1"), queue.map { it.id })
    }

    @Test
    fun `sortDecks places favorite decks first`() {
        val d1 = DeckWithStats(DeckEntity("1", "Alpha", isFavorite = false), 10, 2, 1, null)
        val d2 = DeckWithStats(DeckEntity("2", "Zeta", isFavorite = true), 10, 5, 0, null)

        val sorted = DeckOrganizer.sortDecks(listOf(d1, d2), DeckOrganizer.DeckSortMode.FAVORITES_FIRST)
        assertEquals("2", sorted.first().deck.id)
    }
}
