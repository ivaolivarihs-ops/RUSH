package com.rush.flashcards.domain.move

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class MoveSummary(
    val movedDecksCount: Int,
    val movedCardsCount: Int,
    val destinationDeckId: Long?
)

/**
 * Lightweight state for Move Mode.
 * Stores primitive Long IDs in Sets for O(1) lookup and minimal RAM usage on 4 GB devices.
 */
data class MoveSessionState(
    val isActive: Boolean = false,
    val selectedDeckIds: Set<Long> = emptySet(),
    val selectedCardIds: Set<Long> = emptySet(),
    val sourceParentDeckId: Long? = null,
    val currentViewingDeckId: Long? = null,
    val invalidTargetDeckIds: Set<Long> = emptySet()
) {
    val totalSelectedCount: Int
        get() = selectedDeckIds.size + selectedCardIds.size

    val hasSelectedCards: Boolean
        get() = selectedCardIds.isNotEmpty()

    /**
     * + Move Here is valid when:
     * 1. Move Mode is active with >= 1 selected item.
     * 2. User has navigated to a different deck than the source parent.
     * 3. If flashcards are selected, user is inside a specific deck (destination != null).
     * 4. Destination deck is neither one of the selected decks nor any of their descendants.
     */
    val canMoveHere: Boolean
        get() {
            if (!isActive || totalSelectedCount == 0) return false
            if (currentViewingDeckId == sourceParentDeckId) return false
            if (hasSelectedCards && currentViewingDeckId == null) return false
            if (currentViewingDeckId != null && currentViewingDeckId in invalidTargetDeckIds) return false
            return true
        }
}

class MoveModeController(
    private val descendantResolver: suspend (Set<Long>) -> Set<Long>
) {
    private val _state = MutableStateFlow(MoveSessionState())
    val state: StateFlow<MoveSessionState> = _state.asStateFlow()

    suspend fun toggleDeckSelection(deckId: Long, currentParentDeckId: Long?) {
        val current = _state.value
        val updatedDecks = if (deckId in current.selectedDeckIds) {
            current.selectedDeckIds - deckId
        } else {
            current.selectedDeckIds + deckId
        }

        if (updatedDecks.isEmpty() && current.selectedCardIds.isEmpty()) {
            cancelMoveMode()
            return
        }

        val forbiddenTargets = if (updatedDecks.isNotEmpty()) {
            updatedDecks + descendantResolver(updatedDecks)
        } else {
            emptySet()
        }

        _state.update {
            it.copy(
                isActive = true,
                selectedDeckIds = updatedDecks,
                sourceParentDeckId = if (it.isActive) it.sourceParentDeckId else currentParentDeckId,
                currentViewingDeckId = if (it.isActive) it.currentViewingDeckId else currentParentDeckId,
                invalidTargetDeckIds = forbiddenTargets
            )
        }
    }

    fun toggleCardSelection(cardId: Long, currentParentDeckId: Long?) {
        val current = _state.value
        val updatedCards = if (cardId in current.selectedCardIds) {
            current.selectedCardIds - cardId
        } else {
            current.selectedCardIds + cardId
        }

        if (updatedCards.isEmpty() && current.selectedDeckIds.isEmpty()) {
            cancelMoveMode()
            return
        }

        _state.update {
            it.copy(
                isActive = true,
                selectedCardIds = updatedCards,
                sourceParentDeckId = if (it.isActive) it.sourceParentDeckId else currentParentDeckId,
                currentViewingDeckId = if (it.isActive) it.currentViewingDeckId else currentParentDeckId
            )
        }
    }

    fun onNavigateToDeck(destinationDeckId: Long?) {
        if (!_state.value.isActive) return
        _state.update { it.copy(currentViewingDeckId = destinationDeckId) }
    }

    fun cancelMoveMode() {
        _state.value = MoveSessionState()
    }
}
