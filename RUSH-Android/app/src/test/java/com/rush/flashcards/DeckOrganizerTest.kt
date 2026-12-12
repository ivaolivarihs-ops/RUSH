package com.rush.flashcards

import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.domain.SchedulingSettings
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
    fun `nested deck hierarchy collects descendants breadcrumbs and prevents cycles`() {
        val nursing = DeckEntity(id = "d1", title = "NURSING", isMainDeck = true)
        val cardio = DeckEntity(id = "d2", title = "Cardiovascular", parentDeckId = "d1")
        val diseases = DeckEntity(id = "d3", title = "Diseases", parentDeckId = "d2")
        val hallmark = DeckEntity(id = "d4", title = "Hallmark Signs", parentDeckId = "d3")
        val allDecks = listOf(nursing, cardio, diseases, hallmark)

        assertEquals(listOf("d1", "d2", "d3", "d4"), DeckOrganizer.collectDescendantDeckIds("d1", allDecks))
        assertEquals(listOf("d3", "d4"), DeckOrganizer.collectDescendantDeckIds("d3", allDecks))
        assertEquals(listOf("NURSING", "Cardiovascular", "Diseases", "Hallmark Signs"), DeckOrganizer.buildBreadcrumbs("d4", allDecks).map { it.title })
        assertTrue(DeckOrganizer.wouldCreateCycle("d1", "d4", allDecks))
        assertTrue(DeckOrganizer.wouldCreateCycle("d2", "d2", allDecks))
        assertFalse(DeckOrganizer.wouldCreateCycle("d4", "d1", allDecks))
    }

    @Test
    fun `combined recursive queue and mode stats aggregate all descendant levels without duplicates`() {
        val d1 = DeckEntity(id = "d1", title = "NURSING")
        val d2 = DeckEntity(id = "d2", title = "Cardio", parentDeckId = "d1")
        val d3 = DeckEntity(id = "d3", title = "Hallmark", parentDeckId = "d2")
        val allDecks = listOf(d1, d2, d3)

        val c1 = CardEntity(id = "c1", deckId = "d1", front = "Q1", back = "A1", cramDifficulty = CramDifficulty.EASY)
        val c2 = CardEntity(id = "c2", deckId = "d2", front = "Q2", back = "A2", cramDifficulty = CramDifficulty.MODERATE)
        val c3 = CardEntity(id = "c3", deckId = "d3", front = "Q3", back = "A3", cramDifficulty = CramDifficulty.DIFFICULT)

        val queue = DeckOrganizer.buildCombinedRecursiveQueue(
            rootDeckId = "d1",
            allDecks = allDecks,
            cardsByDeck = mapOf("d1" to listOf(
