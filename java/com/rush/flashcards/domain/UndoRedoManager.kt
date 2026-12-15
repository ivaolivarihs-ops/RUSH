package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardSide

/** A review-history row whose `deckId` link changed (happens when its card is moved to another deck). */
data class HistoryDeckPatch(
    val historyId: String,
    val before: String,
    val after: String
)

/** A card image whose front/back side changed (happens when a card's front and back are swapped). */
data class ImageSidePatch(
    val imageId: String,
    val before: CardSide,
    val after: CardSide
)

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

    /**
     * One atomic, exactly reversible change across any number of cards, decks and categories
     * (edits, card moves, deck/subdeck moves, hierarchy changes, category changes, trash state, ...).
     *
     * Only the fields that actually changed are stored (see [EntityPatch]). Review history and images
     * are never deleted or re-created by undo/redo; only the links this operation changed
     * ([historyDeckPatches], [imageSidePatches]) are restored.
     */
    data class DataChange(
        override val description: String,
        val cardPatches: List<EntityPatch> = emptyList(),
        val deckPatches: List<EntityPatch> = emptyList(),
        val categoryPatches: List<EntityPatch> = emptyList(),
        val historyDeckPatches: List<HistoryDeckPatch> = emptyList(),
        val imageSidePatches: List<ImageSidePatch> = emptyList()
    ) : UndoableAction {
        val isEmpty: Boolean
            get() = cardPatches.isEmpty() && deckPatches.isEmpty() && categoryPatches.isEmpty() &&
                historyDeckPatches.isEmpty() && imageSidePatches.isEmpty()
    }

    /**
     * Several related actions that are undone/redone as ONE step. Undo applies the children in reverse
     * order, redo in the original order. Build with [UndoableAction.group] to flatten and skip empties.
     */
    data class Batch(
        override val description: String,
        val actions: List<UndoableAction>
    ) : UndoableAction

    companion object {
        /**
         * Groups [actions] into a single undo step. Empty [DataChange]s and empty batches are dropped,
         * nested batches are flattened, a single remaining action is returned as is, and `null` is
         * returned when nothing is left (nothing to undo).
         */
        fun group(description: String, actions: List<UndoableAction>): UndoableAction? {
            val flat = ArrayList<UndoableAction>()
            fun add(a: UndoableAction) {
                when (a) {
                    is Batch -> a.actions.forEach { add(it) }
                    is DataChange -> if (!a.isEmpty) flat.add(a)
                    else -> flat.add(a)
                }
            }
            actions.forEach { add(it) }
            return when (flat.size) {
                0 -> null
                1 -> flat.first()
                else -> Batch(description, flat)
            }
        }
    }
}

class UndoRedoManager(
    private val maxHistory: Int = 50,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val undoStack = ArrayDeque<UndoableAction>()
    private val redoStack = ArrayDeque<UndoableAction>()

    // Coalescing: only the entry at the top of the undo stack can be extended, and only while nothing
    // else has been recorded/undone/redone since, so unrelated actions are never merged.
    private var topCoalesceKey: String? = null
    private var topRecordedAt: Long = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun record(action: UndoableAction) {
        if (undoStack.size >= maxHistory) undoStack.removeFirst()
        undoStack.addLast(action)
        redoStack.clear()
        topCoalesceKey = null
    }

    /**
     * Records a [UndoableAction.DataChange] that may be folded into the previous entry when that entry
     * was recorded with the same [coalesceKey] (e.g. "card:<id>" for editor autosaves of one card), is
     * still on top of the stack, and was recorded less than [windowMs] ago. If the merged result no
     * longer changes anything (the later change reverted the earlier one) the entry is removed.
     */
    fun recordCoalescing(
        action: UndoableAction.DataChange,
        coalesceKey: String,
        windowMs: Long = DEFAULT_COALESCE_WINDOW_MS
    ) {
        val now = clock()
        val top = undoStack.lastOrNull()
        if (top is UndoableAction.DataChange && topCoalesceKey == coalesceKey && now - topRecordedAt < windowMs) {
            val merged = UndoChangeBuilder.merge(top, action)
            undoStack.removeLast()
            if (!merged.isEmpty) undoStack.addLast(merged)
            redoStack.clear()
            topCoalesceKey = if (merged.isEmpty) null else coalesceKey
            topRecordedAt = now
            return
        }
        record(action)
        topCoalesceKey = coalesceKey
        topRecordedAt = now
    }

    fun popUndo(): UndoableAction? {
        val action = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(action)
        topCoalesceKey = null
        return action
    }

    fun popRedo(): UndoableAction? {
        val action = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(action)
        topCoalesceKey = null
        return action
    }

    /** The action [popUndo] would return, without moving it. Used to apply first and only move on success. */
    fun peekUndo(): UndoableAction? = undoStack.lastOrNull()

    /** The action [popRedo] would return, without moving it. */
    fun peekRedo(): UndoableAction? = redoStack.lastOrNull()

    /** Drops the top undo entry (used when it can no longer be applied, so the stack never gets stuck). */
    fun discardUndo() {
        undoStack.removeLastOrNull()
        topCoalesceKey = null
    }

    /** Drops the top redo entry (used when it can no longer be applied). */
    fun discardRedo() { redoStack.removeLastOrNull() }

    companion object {
        const val DEFAULT_COALESCE_WINDOW_MS = 30_000L
    }
}
