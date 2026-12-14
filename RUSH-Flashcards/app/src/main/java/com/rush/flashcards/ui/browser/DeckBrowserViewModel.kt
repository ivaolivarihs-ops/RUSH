package com.rush.flashcards.ui.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rush.flashcards.data.repository.DeckRepository
import com.rush.flashcards.domain.move.MoveModeController
import com.rush.flashcards.domain.move.MoveSessionState
import com.rush.flashcards.domain.move.MoveSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class DeckBrowserViewModel(
    private val repository: DeckRepository
) : ViewModel() {

    private val navigationStack = ArrayDeque<Long?>().apply { addLast(null) }
    private val _currentDeckId = MutableStateFlow<Long?>(null)
    val currentDeckId: StateFlow<Long?> = _currentDeckId.asStateFlow()

    private val _currentDeckTitle = MutableStateFlow("All Major Decks")
    val currentDeckTitle: StateFlow<String> = _currentDeckTitle.asStateFlow()

    val moveController = MoveModeController { deckIds ->
        repository.getAllDescendantDeckIds(deckIds)
    }
    val moveState: StateFlow<MoveSessionState> = moveController.state

    private val _toastEvents = MutableSharedFlow<String>()
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    val browserItems: StateFlow<List<BrowserItem>> = combine(
        _currentDeckId.flatMapLatest { deckId -> repository.observeDecks(deckId) },
        _currentDeckId.flatMapLatest { deckId -> repository.observeCards(deckId) },
        moveController.state
    ) { decks, cards, move ->
        val deckRows = decks.map { deck ->
            BrowserItem.DeckRow(
                deck = deck,
                isSelected = deck.id in move.selectedDeckIds
            )
        }
        val cardRows = cards.map { card ->
            BrowserItem.CardRow(
                card = card,
                isSelected = card.id in move.selectedCardIds
            )
        }
        deckRows + cardRows
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun openDeck(deckId: Long?) {
        navigationStack.addLast(deckId)
        _currentDeckId.value = deckId
        moveController.onNavigateToDeck(deckId)
        updateDeckTitle(deckId)
    }

    fun navigateUp(): Boolean {
        if (navigationStack.size <= 1) return false
        navigationStack.removeLast()
        val parentId = navigationStack.last()
        _currentDeckId.value = parentId
        moveController.onNavigateToDeck(parentId)
        updateDeckTitle(parentId)
        return true
    }

    private fun updateDeckTitle(deckId: Long?) {
        if (deckId == null) {
            _currentDeckTitle.value = "All Major Decks"
            return
        }
        viewModelScope.launch {
            val deck = repository.getDeck(deckId)
            _currentDeckTitle.value = deck?.name ?: "Subdeck"
        }
    }

    fun toggleDeckSelection(deckId: Long) {
        viewModelScope.launch {
            moveController.toggleDeckSelection(deckId, _currentDeckId.value)
        }
    }

    fun toggleCardSelection(cardId: Long) {
        moveController.toggleCardSelection(cardId, _currentDeckId.value)
    }

    fun cancelMoveMode() {
        moveController.cancelMoveMode()
    }

    fun executeMoveHere() {
        val session = moveController.state.value
        if (!session.canMoveHere) return

        viewModelScope.launch {
            val result = repository.moveItemsSafely(
                deckIds = session.selectedDeckIds,
                cardIds = session.selectedCardIds,
                destinationDeckId = session.currentViewingDeckId
            )
            result.onSuccess { summary ->
                moveController.cancelMoveMode()
                _toastEvents.emit(formatSuccessMessage(summary))
            }.onFailure { err ->
                _toastEvents.emit(err.message ?: "Unable to move items here.")
            }
        }
    }

    fun persistVisualSiblingOrder(items: List<BrowserItem>) {
        val deckIds = items.filterIsInstance<BrowserItem.DeckRow>().map { it.deck.id }
        val cardIds = items.filterIsInstance<BrowserItem.CardRow>().map { it.card.id }
        viewModelScope.launch {
            if (deckIds.isNotEmpty()) repository.persistDeckSiblingOrder(deckIds)
            if (cardIds.isNotEmpty()) repository.persistCardSiblingOrder(cardIds)
        }
    }

    private fun formatSuccessMessage(summary: MoveSummary): String {
        val parts = buildList {
            if (summary.movedDecksCount > 0) add("${summary.movedDecksCount} deck(s)")
            if (summary.movedCardsCount > 0) add("${summary.movedCardsCount} card(s)")
        }
        return "Moved ${parts.joinToString(" and ")} successfully."
    }

    class Factory(private val repository: DeckRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DeckBrowserViewModel(repository) as T
        }
    }
}
