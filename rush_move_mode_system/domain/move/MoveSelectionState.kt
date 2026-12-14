package com.rush.flashcards.domain.move

data class MoveSelectionState(
    val selectedDeckIds: Set<Long> = emptySet(),
    val selectedCardIds: Set<Long> = emptySet(),
    // Cache of all descendant IDs of currently selected decks to prevent cycles in O(1)
    val forbiddenDestinationIds: Set<Long> = emptySet()
) {
    val isMoveModeActive: Boolean
        get() = selectedDeckIds.isNotEmpty() || selectedCardIds.isNotEmpty()

    val totalSelectedCount: Int
        get() = selectedDeckIds.size + selectedCardIds.size
}
