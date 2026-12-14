package com.rush.flashcards.ui.browser

import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView

/**
 * VISUAL REORDERING ONLY.
 * - Rearranges sibling display_order within the current open deck.
 * - Never changes parentDeckId or transfers items into another deck/subdeck.
 * - Automatically disabled when Move Mode is active.
 */
class DeckReorderTouchHelper(
    private val isMoveModeActive: () -> Boolean,
    private val onSwapSiblings: (fromPos: Int, toPos: Int) -> Unit,
    private val onPersistOrder: () -> Unit
) : ItemTouchHelper.SimpleCallback(
    ItemTouchHelper.UP or ItemTouchHelper.DOWN,
    0
) {
    override fun isLongPressDragEnabled(): Boolean = !isMoveModeActive()

    override fun canDropOver(
        recyclerView: RecyclerView,
        current: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        // Strictly restrict swapping to items of the exact same sibling type
        return current.itemViewType == target.itemViewType
    }

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        if (isMoveModeActive()) return false
        val from = viewHolder.bindingAdapterPosition
        val to = target.bindingAdapterPosition
        if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
        onSwapSiblings(from, to)
        return true
    }

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
        if (!isMoveModeActive()) {
            onPersistOrder()
        }
    }
}
