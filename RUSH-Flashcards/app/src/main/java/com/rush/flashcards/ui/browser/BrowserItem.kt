package com.rush.flashcards.ui.browser

import com.rush.flashcards.data.model.DeckEntity
import com.rush.flashcards.data.model.FlashcardEntity

sealed interface BrowserItem {
    val stableId: Long

    data class DeckRow(
        val deck: DeckEntity,
        val isSelected: Boolean
    ) : BrowserItem {
        override val stableId: Long = deck.id
    }

    data class CardRow(
        val card: FlashcardEntity,
        val isSelected: Boolean
    ) : BrowserItem {
        override val stableId: Long = -card.id
    }
}
