# RUSH Architecture

## 1. Consolidated Gradle Module & Package Layout
The project follows the standard Android Gradle layout under `:app` (`app/src/main/` and `app/src/test/`):
- `com.rush.flashcards.data.local`: Room database (`RushDatabase`, schema v8), `Converters`, `CardImageStorage`, 7 entities (`CategoryEntity`, `DeckEntity`, `CardEntity`, `CardImageEntity`, `ReviewHistoryEntity`, `AppSettingsEntity`, `ActivityLogEntity`), and reactive `Flow`-based DAOs.
- `com.rush.flashcards.data.backup`: `.apkj` native portable archive specification (`ApkjFormat.kt`) and `ApkjBackupManager.kt`.
- `com.rush.flashcards.data.export`: Anki `.apkg` importer/exporter (`ApkgPackageManager.kt`, supporting SQLite `collection.anki2` and Zstd `collection.anki21b`) and multi-format `DeckExporter.kt` (`.apkg`, CSV, TSV, TXT).
- `com.rush.flashcards.data.drive`: Google Drive REST v3 backup & auto-sync (`GoogleDriveApiClient.kt`, `GoogleDriveAuthHelper.kt`, `GoogleDriveBackupCoordinator.kt`, `GoogleDriveLinkParser.kt`, `RushSyncMetadata.kt`, `GoogleDriveModels.kt`).
- `com.rush.flashcards.data.importer`: `QuizletImporter.kt` (`__NEXT_DATA__` / HTML parser + manual fallback) and `BulkImporter.kt` (CSV/TSV/Anki text).
- `com.rush.flashcards.data.repository`: `RushRepository.kt` (atomic Room transactions, chunked 500-ID SQLite operations, duplicate-safe restore, destination index observation).
- `com.rush.flashcards.domain`:
  - `FsrsScheduler.kt`: FSRS spaced-repetition interval/stability/difficulty calculations.
  - `DeckOrganizer.kt`: Hierarchical deck sorting, breadcrumb/path generation, and indexed subtree cycle detection (`collectDescendantDeckIdsIndexed`).
  - `DestinationIndex.kt`: Precomputed, immutable `DestinationSearchIndex` for fast off-main-thread destination filtering.
  - `ClozeParser.kt`: Cloze deletion (`{{c1::answer::hint}}`) parser and occlusion renderer.
  - `AnalyticsEngine.kt`: Study heatmap, retention, and deck mastery metrics.
  - `UndoRedoManager.kt`: Reversible study/card action stack.
  - `StudyEventHook.kt`: Clean extension hook for study events.
- `com.rush.flashcards.ui`: Material 3 theme (`Theme.kt`, `Color.kt`), `RushViewModel.kt`, `RushRoutes.kt`, reusable components (`LightweightDestinationPicker.kt`, `DeckCard.kt`, `CardEditorDialog.kt`, `FormattedCardText.kt`, `DifficultyIndicatorBar.kt`, `StudyHeatmap.kt`, `StudyTimerBar.kt`, `QuizletWebViewDialog.kt`), and Jetpack Compose screens.

## 2. Database Schema (Version 8) & Migrations
`RushDatabase` (`rush_flashcards.db`) defines 7 tables with explicit migrations (`MIGRATION_2_3` through `MIGRATION_7_8`):
- `categories` (`id` PK, `name`, `colorHex`, `sortOrder`, `deletedAt`)
- `decks` (`id` PK, `title`, `categoryId` FK `SET_NULL`, `parentDeckId` indexed self-reference, `isMainDeck`, `sourceType`, `sourceUrl`, `isFavorite`, `isArchived`, `sortOrder`, `lastStudiedAt`, `activityClearedAt`, `deletedAt`)
- `cards` (`id` PK, `deckId` FK `CASCADE`, `front`, `back`, `notes`, `tags`, `isFavorite`, `status`, `difficulty`, `stability`, `intervalDays`, `dueAt`, `lapses`, `cramDifficulty`, `cramReviewCount`, `lastCramStudiedAt`, `reviewCount`, `correctCount`, `incorrectCount`, `lastReviewedAt`, `sortOrder`, `createdAt`, `updatedAt`, `deletedAt`)
- `card_images` (`id` PK, `cardId` FK `CASCADE`, `side`, `fileName`, `mimeType`, `sortOrder`)
- `review_history` (`id` PK, `cardId` FK `CASCADE`, `deckId` FK `CASCADE`, `result`, `reviewedAt`, `sessionId`, `deletedAt`)
- `app_settings` (`key` PK, `value`)
- `activity_logs` (`id` PK, `type`, `itemName`, `deckId`, `deckPath`, `details`, `timestamp`)

## 3. Backup & Sync Formats
1. **Standardized `.apkg` Archives (`YYYY-MM-DD hh-mm-ss AM/PM RUSH.apkg`)**:
   - Generated consistently via `GoogleDriveBackupCoordinator.buildStandardBackupFilename(...)` for manual exports, local backups, and Google Drive auto-sync (with `(2)`, `(3)` collision suffixes if needed).
   - Paired on Google Drive with `.rushmeta.json` (`RushSyncMetadata`) containing SHA-256 digests, device/app metadata, and counts so remote sync checks avoid downloading full archives unnecessarily.
2. **Native `.apkj` Archives**:
   - ZIP archive containing `manifest.json` (`format = "RUSH_APKJ_ARCHIVE"`, `payloadSha256`) and `payload.json` plus bundled card media, restored idempotently by deterministic UUID.
