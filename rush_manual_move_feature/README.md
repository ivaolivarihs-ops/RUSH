# Manual Deck-Navigation Move System (`com.rush.flashcards`)

## Included Files
- `ui/state/MoveModeUiState.kt`: Immutable ID-only (`Set<Long>`) selection state for low-memory performance across large decks and thousands of cards.
- `ui/viewmodel/DeckBrowserViewModel.kt`: Selection toggling, ancestor cycle checks, destination validation, and atomic move execution.
- `data/local/DeckDao.kt`: Room queries separating `parent_deck_id` structural moves from `display_order` visual sibling sorting.
- `data/repository/FlashcardRepository.kt`: Chunked (`900` items/batch) transactional updates preserving all deck IDs, card IDs, FSRS states, and review logs.
- `ui/components/DeckItemRow.kt`: Separates tap-to-navigate, long-press/checkbox multi-select, and drag-handle sibling reordering.
- `ui/components/MoveModeScreenOverlay.kt`: Full-screen 4-edge red border/glow indicator and bottom `Cancel` + `＋ Move Here` action bar.
