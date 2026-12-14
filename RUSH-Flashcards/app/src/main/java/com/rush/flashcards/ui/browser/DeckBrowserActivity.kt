package com.rush.flashcards.ui.browser

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import com.rush.flashcards.RushApplication
import com.rush.flashcards.databinding.ActivityDeckBrowserBinding
import kotlinx.coroutines.launch

class DeckBrowserActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDeckBrowserBinding
    private val viewModel: DeckBrowserViewModel by viewModels {
        DeckBrowserViewModel.Factory((application as RushApplication).repository)
    }

    private lateinit var adapter: BrowserAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDeckBrowserBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerView()
        setupMoveModeActions()
        setupBackNavigation()
        observeViewModel()
    }

    private fun setupRecyclerView() {
        adapter = BrowserAdapter(
            onOpenDeck = { deckId -> viewModel.openDeck(deckId) },
            onToggleSelectDeck = { deckId -> viewModel.toggleDeckSelection(deckId) },
            onToggleSelectCard = { cardId -> viewModel.toggleCardSelection(cardId) }
        )

        binding.recyclerBrowser.layoutManager = LinearLayoutManager(this)
        binding.recyclerBrowser.adapter = adapter

        // Drag-and-drop ONLY reorders siblings visually; never moves across decks
        val touchHelper = ItemTouchHelper(
            DeckReorderTouchHelper(
                isMoveModeActive = { viewModel.moveState.value.isActive },
                onSwapSiblings = { from, to -> adapter.swapItemsLocally(from, to) },
                onPersistOrder = { viewModel.persistVisualSiblingOrder(adapter.currentList) }
            )
        )
        touchHelper.attachToRecyclerView(binding.recyclerBrowser)
    }

    private fun setupMoveModeActions() {
        binding.btnMoveHere.setOnClickListener {
            viewModel.executeMoveHere()
        }
        binding.btnCancelMove.setOnClickListener {
            viewModel.cancelMoveMode()
        }
        binding.btnNavigateUp.setOnClickListener {
            viewModel.navigateUp()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!viewModel.navigateUp()) {
                    if (viewModel.moveState.value.isActive) {
                        viewModel.cancelMoveMode()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.currentDeckTitle.collect { title ->
                        binding.tvCurrentDeckHeader.text = title
                    }
                }

                launch {
                    viewModel.currentDeckId.collect { deckId ->
                        binding.btnNavigateUp.visibility = if (deckId == null) View.GONE else View.VISIBLE
                    }
                }

                launch {
                    viewModel.browserItems.collect { items ->
                        adapter.submitList(items)
                    }
                }

                launch {
                    viewModel.moveState.collect { move ->
                        // 1. Subtle red screen-edge glow while Move Mode is active
                        binding.viewMoveModeEdgeGlow.visibility =
                            if (move.isActive) View.VISIBLE else View.GONE

                        // 2. Bottom floating bar visibility & selection counter
                        binding.cardMoveModeActionBar.visibility =
                            if (move.isActive) View.VISIBLE else View.GONE

                        binding.tvSelectedCount.text = "${move.totalSelectedCount} selected"

                        // 3. Prominent "+ Move Here" action shown when inside a valid destination
                        binding.btnMoveHere.visibility =
                            if (move.canMoveHere) View.VISIBLE else View.GONE
                    }
                }

                launch {
                    viewModel.toastEvents.collect { msg ->
                        Toast.makeText(this@DeckBrowserActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
}
