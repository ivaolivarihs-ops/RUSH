# RUSH Flashcards (`com.rush.flashcards`)

A lightweight, high-performance Kotlin Android flashcard application engineered for 4 GB RAM devices, featuring **FSRS spaced repetition**, **Anki `.apkg` import/export compatibility**, **standardized timestamped backups (`YYYY-MM-DD hh-mm-ss AM/PM RUSH.apkg`)**, and a **file-manager-style manual deck-navigation Move Mode**.

## Key Features
- **Manual Deck-Navigation Move Mode**:
  1. Multi-select decks, subdecks, and flashcards (`MoveModeController`).
  2. Screen edges subtly glow red to indicate active Move Mode.
  3. Browse major decks and subdecks normally without search dialogs; selection persists across navigation.
  4. Tap **＋ Move Here** at the bottom bar to move items safely into the open destination deck (or **Cancel** to abort).
  5. Cycle-safe validation prevents moving a deck into itself or any descendant subdeck while preserving all IDs, FSRS review logs, and scheduling states.
- **Strict Separation of Drag-and-Drop vs. Moving**:
  - Dragging (`DeckReorderTouchHelper`) **only** reorders sibling rows visually within their current parent deck—never reparenting items across decks.
- **FSRS Spaced Repetition & Cram Classification**:
  - Built-in FSRS v5 scheduler (`FsrsScheduler.kt`) with per-card difficulty, stability, and weakness analytics.
- **4 GB RAM Memory Optimization**:
  - Lightweight `Set<Long>` selection tracking, paginated/lazy queries, and zero full-tree reloads during navigation.

## Build & GitHub Actions
Push this repository directly to GitHub. The included `.github/workflows/android-build.yml` workflow builds a debug APK automatically using JDK 17 and Gradle.
