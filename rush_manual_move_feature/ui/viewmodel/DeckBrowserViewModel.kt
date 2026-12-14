package com.rush.flashcards.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rush.flashcards.data.repository.FlashcardRepository
import com.rush.flashcards.ui.state.MoveModeUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DeckBrowserViewModel(
    private val repository: FlashcardRepository
) : ViewModel() {

    private val _moveState = MutableStateFlow(MoveModeUiState())
    val moveState: StateFlow<MoveModeUiState> = _moveState.asStateFlow()

    // Track current open deck ID (null = root / top-level major decks)
    private val _currentDeckId = MutableStateFlow<Long?>(null)
    val currentDeckId: StateFlow<Long?> = _currentDeckId.asStateFlow()

    fun navigateToDeck(deckId: Long?) {
        _currentDeckId.value = deckId
    }

    fun toggleDeckSelection(deckId: Long) {
        _moveState.update { state ->
            val updatedDecks = if (deckId in state.selectedDeckIds) {
                state.selectedDeckIds - deckId
            } else {
                state.selectedDeckIds + deckId
            }
            val shouldStayActive = updatedDecks.isNotEmpty() || state.selectedCardIds.isNotEmpty()
            state.copy(
                isActive = shouldStayActive,
                selectedDeckIds = updatedDecks
            )
        }
    }

    fun toggleCardSelection(cardId: Long) {
        _moveState.update { state ->
            val updatedCards = if (cardId in state.selectedCardIds) {
                state.selectedCardIds - cardId
            } else {
                state.selectedCardIds + cardId
            }
            val shouldStayActive = state.selectedDeckIds.isNotEmpty() || updatedCards.isNotEmpty()
            state.copy(
                isActive = shouldStayActive,
                selectedCardIds = updatedCards
            )
        }
    }

    fun cancelMoveMode() {
        _moveState.value = MoveModeUiState(isActive = false)
    }

    /**
     * Checks if the currently open destination deck is a valid target:
     * 1. Cannot move a deck into itself.
     * 2. Cannot move a deck into any of its descendant subdecks.
     * 3. Flashcards cannot be placed at the root level (if root only holds major decks).
     */
    suspend fun isValidDestination(targetDeckId: Long?): Boolean {
        val state = _moveState.value
        if (!state.isActive || state.totalSelectedCount == 0) return false

        if (targetDeckId == null && state.selectedCardIds.isNotEmpty()) return false

        if (targetDeckId != null) {
            if (targetDeckId in state.selectedDeckIds) return false

            val ancestors = repository.getAncestorIds(targetDeckId)
            if (ancestors.any { it in state.selectedDeckIds }) return false
        }

        return true
    }

    fun executeMoveHere(onSuccess: (String) -> Unit) {
        val currentState = _moveState.value
        val destinationId = _currentDeckId.value
        if (!currentState.isActive) return

        viewModelScope.launch {
            if (!isValidDestination(destinationId)) return@launch

            repository.moveItemsAtomically(
                deckIds = currentState.selectedDeckIds,
                cardIds = currentState.selectedCardIds,
                newParentDeckId = destinationId
            )

            val count = currentState.totalSelectedCount
            cancelMoveMode()
            onSuccess("Moved $count item${if (count == 1) "" else "s"}")
        }
    }
}
