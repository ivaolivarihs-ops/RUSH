package com.rush.flashcards.domain

import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus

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

    fun completionPercent(totalCards: Int, knownCards: Int): Int {
        if (totalCards <= 0) return 0
        return ((knownCards.toFloat() / totalCards.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }
}
