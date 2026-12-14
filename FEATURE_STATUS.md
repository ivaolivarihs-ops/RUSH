# RUSH — Feature & Consolidation Status

## Consolidated & Implemented in `app/src/`
- **Standardized Single-Module Project Structure**: All production sources reside in `app/src/main/` and all 18 unit test suites reside in `app/src/test/`. Stale uncompiled root duplicates (`main/`, `test/`) and the legacy `RUSH-Android/` snapshot have been removed.
- **Core Navigation & Screens**: Home, All Decks, Categories, Favorites, Recently Studied, Learning History, Reviewer, Create, Import, Export, Trash, Settings, and Global Search.
- **Hierarchical Decks & Room Schema v8**: Independent decks and nested subdecks with migrations `2→3` through `7→8`, chunked 500-ID batch queries, and soft-delete Trash recovery.
- **Navigation-Based Multi-Select Move Mode**: Off-main-thread `DestinationSearchIndex` and `LightweightDestinationPickerSheet` with debounced name search, recent destinations, and linear-time cycle prevention (`DeckOrganizer.collectDescendantDeckIdsIndexed`).
- **FSRS & Cram Study Modes**: Full spaced-repetition scheduling (`FsrsScheduler`) plus non-destructive Cram mode, Cloze deletion support (`ClozeParser`), formatted text, and local card images (`CardImageStorage`).
- **Anki `.apkg` (including Zstd `anki21b`), `.apkj`, Quizlet & Bulk Import/Export**: Full round-trip archive support with unified `YYYY-MM-DD hh-mm-ss AM/PM RUSH.apkg` naming.
- **Google Drive Backup & Auto-Sync**: OAuth integration, folder/link resolution, incremental metadata manifest (`.rushmeta.json`), and snapshot cleanup retention.
- **Unit Test Coverage (18 Suites)**: Covers FSRS scheduling, `.apkg`/`.apkj` import/export, Anki 2.1b Zstd decoding, Google Drive backup naming & sync metadata, multi-select move indexing & performance, deck paging/category deletion, Quizlet/bulk importers, Cloze parser, analytics engine, and undo/redo.

## Requires Verification via GitHub Actions / Android SDK
- Full Gradle compilation (`gradle assembleDebug`) and execution of all 18 JVM unit test suites (`gradle testDebugUnitTest`) in CI, as the consolidation environment does not execute Gradle or the Android SDK.
