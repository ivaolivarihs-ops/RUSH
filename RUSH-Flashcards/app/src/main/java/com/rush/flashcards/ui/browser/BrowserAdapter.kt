package com.rush.flashcards.ui.browser

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rush.flashcards.databinding.ItemBrowserRowBinding
import java.util.Collections

class BrowserAdapter(
    private val onOpenDeck: (Long) -> Unit,
    private val onToggleSelectDeck: (Long) -> Unit,
    private val onToggleSelectCard: (Long) -> Unit
) : ListAdapter<BrowserItem, BrowserAdapter.RowViewHolder>(DIFF_CALLBACK) {

    companion object {
        const val VIEW_TYPE_DECK = 1
        const val VIEW_TYPE_CARD = 2

        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<BrowserItem>() {
            override fun areItemsTheSame(oldItem: BrowserItem, newItem: BrowserItem): Boolean =
                oldItem.stableId == newItem.stableId

            override fun areContentsTheSame(oldItem: BrowserItem, newItem: BrowserItem): Boolean =
                oldItem == newItem
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is BrowserItem.DeckRow -> VIEW_TYPE_DECK
            is BrowserItem.CardRow -> VIEW_TYPE_CARD
        }
    }

    fun swapItemsLocally(fromPos: Int, toPos: Int) {
        val mutable = currentList.toMutableList()
        if (fromPos in mutable.indices && toPos in mutable.indices) {
            Collections.swap(mutable, fromPos, toPos)
            submitList(mutable)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowViewHolder {
        val binding = ItemBrowserRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RowViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RowViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class RowViewHolder(
        private val binding: ItemBrowserRowBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: BrowserItem) {
            when (item) {
                is BrowserItem.DeckRow -> {
                    binding.tvRowBadge.text = "DECK"
                    binding.tvRowTitle.text = item.deck.name
                    binding.tvRowSubtitle.text = "Category: ${item.deck.categoryTag}"
                    applySelectionHighlight(item.isSelected)

                    binding.checkboxSelect.setOnCheckedChangeListener(null)
                    binding.checkboxSelect.isChecked = item.isSelected
                    binding.checkboxSelect.setOnClickListener {
                        onToggleSelectDeck(item.deck.id)
                    }

                    // Tapping deck always navigates into it (even during Move Mode!)
                    binding.root.setOnClickListener {
                        onOpenDeck(item.deck.id)
                    }
                }

                is BrowserItem.CardRow -> {
                    binding.tvRowBadge.text = "CARD"
                    binding.tvRowTitle.text = item.card.front
                    binding.tvRowSubtitle.text = item.card.back
                    applySelectionHighlight(item.isSelected)

                    binding.checkboxSelect.setOnCheckedChangeListener(null)
                    binding.checkboxSelect.isChecked = item.isSelected
                    binding.checkboxSelect.setOnClickListener {
                        onToggleSelectCard(item.card.id)
                    }

                    binding.root.setOnClickListener {
                        onToggleSelectCard(item.card.id)
                    }
                }
            }
        }

        private fun applySelectionHighlight(isSelected: Boolean) {
            if (isSelected) {
                binding.cardRowContainer.strokeColor = Color.parseColor("#EF4444")
                binding.cardRowContainer.strokeWidth = 4
                binding.cardRowContainer.setCardBackgroundColor(Color.parseColor("#2A181B"))
            } else {
                binding.cardRowContainer.strokeColor = Color.parseColor("#2E313D")
                binding.cardRowContainer.strokeWidth = 2
                binding.cardRowContainer.setCardBackgroundColor(Color.parseColor("#181A20"))
            }
        }
    }
}
