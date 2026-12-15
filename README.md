# RUSH — Offline-First Android Flashcard & Study App

RUSH (`com.rush.flashcards`) is a native Android application built with Kotlin, Jetpack Compose, Material 3, and Room SQLite. Inspired by Quizlet and AnkiDroid, it prioritizes independent hierarchical decks, persistent learning history, portable `.apkg` / `.apkj` archives, optional Google Drive backup & sync, and full offline functionality on low-RAM Android devices.

## Project Layout
This repository uses the standard single-module Android Gradle structure (`include(":app")`):
- `app/src/main/java/com/rush/flashcards/`: Production Kotlin source code (`data`, `domain`, `ui`).
- `app/src/main/res/` & `app/src/main/AndroidManifest.xml`: App resources, adaptive launcher icons, file provider paths, and manifest.
- `app/src/test/java/com/rush/flashcards/`: JVM unit test suites (22 test classes).
- `.github/workflows/android.yml`: GitHub Actions CI pipeline running unit tests (`testDebugUnitTest`) and debug APK assembly (`assembleDebug`).

## Key Features
- **Independent Hierarchical Decks & Room SQLite Storage (Schema v9)**: Every deck and subdeck has a unique UUID (`parentDeckId` self-referencing hierarchy); editing, moving, or deleting one deck never affects unrelated decks.
- **Spaced Repetition (FSRS) & Cram Study Modes**: Full FSRS scheduling (`NEW`, `LEARNING`, `REVIEW`, `RELEARNING`) alongside non-destructive Cram / Quick Study sessions.
- **Navigation-Based Multi-Select Move Mode**: Pre-indexed O(1)/O(N) destination registry (`DestinationSearchIndex`) and debounced bottom-sheet picker (`LightweightDestinationPickerSheet`) for moving decks, subdecks, or flashcards without UI stalls on 4 GB RAM devices.
- **Anki `.apkg` & Native `.apkj` Import/Export**: Supports standard Anki SQLite `.apkg` and Zstd-compressed Anki 2.1b (`collection.anki21b` via `zstd-jni`), plus native `.apkj` JSON+media snapshots with SHA-256 verification.
- **Unified Backup Naming & Google Drive Sync**: Generates standard local-time filenames (`YYYY-MM-DD hh-mm-ss AM/PM RUSH.apkg`) across manual exports, local snapshots, and Google Drive auto-sync with `.rushmeta.json` companion manifests.
- **Quizlet & Bulk Text/CSV Import**: Imports public Quizlet sets (with HTTP 403 anti-bot fallback) and bulk CSV/TSV/Anki text files with Cloze deletion (`{{c1::...}}`) and inline image support.
- **Flashcards / MCQ Selection**: Choose Flashcards (Basic + Cloze) or MCQ before every Recall or Cram session; only types present in the deck are offered and all counts match the selected type.
- **Study Analytics, Soft-Delete Trash & Bulk Undo/Redo**: Daily review heatmap, per-deck accuracy/retention breakdowns, reversible soft-delete trash, and in-session undo/redo where every bulk operation (moves, deletes, swaps, category/type changes) is a single exact, transactional step.

## Documentation
- [Architecture](ARCHITECTURE.md)
- [Build Instructions (Android Studio & GitHub Actions)](BUILD_INSTRUCTIONS.md)
- [Feature Status](FEATURE_STATUS.md)
