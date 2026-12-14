package com.rush.flashcards.domain

sealed interface UndoableAction {
    val description: String

    data class ReviewAction(
        val previousCardState: com.rush.flashcards.data.local.entity.CardEntity,
        val updatedCardState: com.rush.flashcards.data.local.entity.CardEntity,
        val previousDeckLastStudied: Long?,
        val newDeckLastStudied: Long,
        val historyEntry: com.rush.flashcards.data.local.entity.ReviewHistoryEntity
    ) : UndoableAction {
        override val description: String = "Review card"
    }

    data class ToggleDeckFavorite(
        val deckId: String,
        val previousFavorite: Boolean
    ) : UndoableAction {
        override val description: String = "Toggle deck favorite"
    }

    data class ToggleCardFavorite(
        val cardId: String,
        val previousFavorite: Boolean
    ) : UndoableAction {
        override val description: String = "Toggle card favorite"
    }

    data class SoftDeleteDeck(
        val deckId: String,
        val deletedAt: Long
    ) : UndoableAction {
        override val description: String = "Move deck to Trash"
    }

    data class SoftDeleteCard(
        val cardId: String,
        val deletedAt: Long
    ) : UndoableAction {
        override val description: String = "Move card to Trash"
    }
}

class UndoRedoManager(private val maxHistory: Int = 50) {
    private val undoStack = ArrayDeque<UndoableAction>()
    private val redoStack = ArrayDeque<UndoableAction>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun record(action: UndoableAction) {
        if (undoStack.size >= maxHistory) undoStack.removeFirst()
        undoStack.addLast(action)
        redoStack.clear()
    }

    fun popUndo(): UndoableAction? {
        val action = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(action)
        return action
    }

    fun popRedo(): UndoableAction? {
        val action = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(action)
        return action
    }
}
