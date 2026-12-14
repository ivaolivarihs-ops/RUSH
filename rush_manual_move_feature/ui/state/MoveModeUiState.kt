package com.rush.flashcards.ui.state

import androidx.compose.runtime.Immutable

@Immutable
data class MoveModeUiState(
    val isActive: Boolean = false,
    val selectedDeckIds: Set<Long> = emptySet(),
    val selectedCardIds: Set<Long> = emptySet()
) {
    val totalSelectedCount: Int
        get() = selectedDeckIds.size + selectedCardIds.size
}
