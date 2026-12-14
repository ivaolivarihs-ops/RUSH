# RUSH Manual Deck-Navigation Moving System (Move Mode)

## Overview
This module implements a file-manager-style **Move Mode** for RUSH (`com.rush.flashcards`), strictly decoupling **visual drag-and-drop reordering** from **structural parent-child deck hierarchy transfers**.

## Included Files
1. `domain/move/MoveSelectionState.kt` — Immutable state model holding selected deck IDs, card IDs, and precomputed `forbiddenDestinationIds` for O(1) cycle checks.
2. `domain/move/MoveSessionManager.kt` — Activity/Singleton-scoped session manager preserving selections across deck navigation.
3. `domain/move/DeckHierarchyValidator.kt` — Lightweight `(id, parentId)` BFS traversal to prevent moving a deck into itself or any of its descendants.
4. `data/local/dao/MoveOperationsDao.kt` — Chunked (`500` items/batch) atomic `@Transaction` Room updates preserving all IDs, FSRS states, and review history.
5. `data/local/dao/DeckReorderDao.kt` — Isolated visual `sortOrder` persistence for drag-and-drop reordering without mutating `parentId`.
6. `ui/move/MoveModeContainer.kt` — Root Jetpack Compose overlay featuring the subtle red edge glow, persistent selection bar, and `＋ Move Here` action.
7. `ui/move/MoveListItems.kt` — High-performance `LazyColumn` deck and card row composables optimized for 4 GB RAM devices.
