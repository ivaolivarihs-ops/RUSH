package com.rush.flashcards.domain

import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

object DeckOrganizer {

    enum class DeckSortMode {
        PINNED_AND_FAVORITES,
        TITLE_ASC,
        RECENTLY_STUDIED,
        CREATED_DESC,
        CARD_COUNT_DESC,
        DUE_COUNT_DESC
    }

    fun sortDecks(decks: List<DeckWithStats>, mode: DeckSortMode): List<DeckWithStats> {
        return when (mode) {
            DeckSortMode.PINNED_AND_FAVORITES -> decks.sortedWith(
                compareByDescending<DeckWithStats> { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenByDescending { it.deck.lastStudiedAt ?: 0L }
                    .thenBy { it.deck.title.lowercase() }
            )
            DeckSortMode.TITLE_ASC -> decks.sortedBy { it.deck.title.lowercase() }
            DeckSortMode.RECENTLY_STUDIED -> decks.sortedByDescending { it.deck.lastStudiedAt ?: 0L }
            DeckSortMode.CREATED_DESC -> decks.sortedByDescending { it.deck.createdAt }
            DeckSortMode.CARD_COUNT_DESC -> decks.sortedByDescending { it.totalCards }
            DeckSortMode.DUE_COUNT_DESC -> decks.sortedByDescending { it.difficultCards + (it.totalCards - it.knownCards) }
        }
    }

    fun buildStudyQueue(cards: List<CardEntity>, nowMs: Long = System.currentTimeMillis()): List<CardEntity> {
        return cards.sortedWith(
            compareBy<CardEntity> {
                val due = it.dueAt
                when {
                    due != null && due <= nowMs -> 0
                    it.status == CardStatus.NEW -> 1
                    else -> 2
                }
            }.thenBy { it.dueAt ?: 0L }
                .thenBy { it.sortOrder }
        )
    }

    /**
     * Builds a randomized combined study queue across all subdecks of a Main Deck.
     * Draws from every non-empty subdeck, shuffles within each subdeck, interleaves
     * round-robin so all subdecks are represented, and prevents duplicate cards.
     */
    fun buildCombinedMainDeckQueue(
        cardsBySubdeck: Map<String, List<CardEntity>>,
        nowMs: Long = System.currentTimeMillis(),
        random: Random = Random.Default
    ): List<CardEntity> {
        val buckets = cardsBySubdeck.values
            .filter { it.isNotEmpty() }
            .map { subCards ->
                val dueAndNew = subCards.filter { it.dueAt == null || it.dueAt <= nowMs || it.status == CardStatus.NEW }
                    .shuffled(random)
                val later = subCards.filter { it.dueAt != null && it.dueAt > nowMs && it.status != CardStatus.NEW }
                    .shuffled(random)
                ArrayDeque(dueAndNew + later)
            }
            .shuffled(random)

        val result = mutableListOf<CardEntity>()
        val seenIds = HashSet<String>()
        var anyRemaining = true
        while (anyRemaining) {
            anyRemaining = false
            for (q in buckets) {
                if (q.isNotEmpty()) {
                    anyRemaining = true
                    val card = q.removeFirst()
                    if (seenIds.add(card.id)) {
                        result.add(card)
                    }
                }
            }
        }
        return result
    }

    fun buildHeatmapCounts(
        timestamps: List<Long>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Map<LocalDate, Int> {
        val counts = HashMap<LocalDate, Int>()
        for (ts in timestamps) {
            val date = Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate()
            counts[date] = (counts[date] ?: 0) + 1
        }
        return counts
    }

    fun completionPercent(totalCards: Int, knownCards: Int): Int {
        if (totalCards <= 0) return 0
        return ((knownCards.toFloat() / totalCards.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }
}
