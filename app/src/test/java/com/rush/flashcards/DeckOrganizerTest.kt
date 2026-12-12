package com.rush.flashcards

import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.domain.DeckOrganizer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

class DeckOrganizerTest {

    @Test
    fun `buildStudyQueue prioritizes due cards before new and future cards`() {
        val now = 1_000_000L
        val futureCard = CardEntity(id = "1", deckId = "d", front = "F", back = "A", status = CardStatus.REVIEW, dueAt = now + 500_000L)
        val newCard = CardEntity(id = "2", deckId = "d", front = "N", back = "A", status = CardStatus.NEW)
        val dueCard = CardEntity(id = "3", deckId = "d", front = "D", back = "A", status = CardStatus.RELEARNING, dueAt = now - 10_000L)

        val queue = DeckOrganizer.buildStudyQueue(listOf(futureCard, newCard, dueCard), nowMs = now)
        assertEquals(listOf("3", "2", "1"), queue.map { it.id })
    }

    @Test
    fun `sortDecks places pinned and favorite decks first`() {
        val d1 = DeckWithStats(DeckEntity("1", "Alpha", isFavorite = false), 10, 2, 1, null)
        val d2 = DeckWithStats(DeckEntity("2", "Zeta", isFavorite = true), 10, 5, 0, null)

        val sorted = DeckOrganizer.sortDecks(listOf(d1, d2), DeckOrganizer.DeckSortMode.PINNED_AND_FAVORITES)
        assertEquals("2", sorted.first().deck.id)
    }

    @Test
    fun `buildCombinedMainDeckQueue includes cards from every subdeck without duplicates`() {
        val subA = listOf(
            CardEntity(id = "a1", deckId = "subA", front = "A1", back = "1"),
            CardEntity(id = "a2", deckId = "subA", front = "A2", back = "2")
        )
        val subB = listOf(
            CardEntity(id = "b1", deckId = "subB", front = "B1", back = "3"),
            CardEntity(id = "b2", deckId = "subB", front = "B2", back = "4")
        )
        val duplicateRef = CardEntity(id = "a1", deckId = "subC", front = "A1", back = "1")

        val queue = DeckOrganizer.buildCombinedMainDeckQueue(
            cardsBySubdeck = mapOf("subA" to subA, "subB" to subB, "subC" to listOf(duplicateRef)),
            nowMs = 1_000_000L,
            random = Random(42)
        )

        assertEquals(4, queue.size)
        assertEquals(setOf("a1", "a2", "b1", "b2"), queue.map { it.id }.toSet())
    }

    @Test
    fun `buildHeatmapCounts aggregates review timestamps by local date`() {
        val zone = ZoneId.of("UTC")
        val day1Morning = LocalDate.of(2026, 3, 10).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val day1Evening = LocalDate.of(2026, 3, 10).atTime(20, 30).atZone(zone).toInstant().toEpochMilli()
        val day2Noon = LocalDate.of(2026, 3, 11).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val counts = DeckOrganizer.buildHeatmapCounts(
            timestamps = listOf(day1Morning, day1Evening, day2Noon),
            zoneId = zone
        )

        assertEquals(2, counts[LocalDate.of(2026, 3, 10)])
        assertEquals(1, counts[LocalDate.of(2026, 3, 11)])
    }
}
