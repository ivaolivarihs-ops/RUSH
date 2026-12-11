# RUSH Architecture

## 1. Module & Package Layout
- `com.rush.flashcards.data.local`: Room database (`RushDatabase`), type converters, 5 entities (`CategoryEntity`, `DeckEntity`, `CardEntity`, `ReviewHistoryEntity`, `AppSettingsEntity`), and reactive `Flow`-based DAOs.
- `com.rush.flashcards.data.backup`: `.apkj` portable archive specification (`ApkjFormat.kt`) and `ApkjBackupManager.kt`.
- `com.rush.flashcards.data.importer`: `QuizletImporter.kt` (OkHttp + `__NEXT_DATA__` / HTML parser + manual text fallback).
- `com.rush.flashcards.data.repository`: `RushRepository.kt` (atomic Room transactions, duplicate-safe restore, search orchestration).
- `com.rush.flashcards.domain`: `DeckOrganizer.kt` (Anki-inspired sorting & queue prioritization) and `StudyEventHook.kt` (clean Phase 2 extension point; zero dragon/RPG code).
- `com.rush.flashcards.ui`: Material 3 theme, `RushViewModel`, `ModalNavigationDrawer` shell, and Jetpack Compose screens.

## 2. Database Schema & Deck Independence
- `categories` (`id` PK, `name`, `colorHex`, `sortOrder`)
- `decks` (`id` PK, `title`, `categoryId` FK `SET_NULL`, `sourceType`, `sourceUrl`, `isFavorite`, `lastStudiedAt`)
- `cards` (`id` PK, `deckId` FK `CASCADE`, `front`, `back`, `isFavorite`, `status`, `reviewCount`, `correctCount`, `incorrectCount`, `lastReviewedAt`)
- `review_history` (`id` PK, `cardId` FK `CASCADE`, `deckId` FK `CASCADE`, `result`, `reviewedAt`, `sessionId`)
- `app_settings` (`key` PK, `value`)

Deleting a `CategoryEntity` sets `categoryId = NULL` on its decks without deleting the decks. Deleting a `DeckEntity` cascades only to its own `cards` and `review_history`.

## 3. `.apkj` Backup Archive Format (v1)
An `.apkj` file is a standard ZIP archive containing:
1. `manifest.json`: `format` (`"RUSH_APKJ_ARCHIVE"`), `formatVersion` (`1`), `scope` (`FULL` or `SELECTED_DECKS`), `deckCount`, `cardCount`, `historyCount`, and `payloadSha256`.
2. `payload.json`: Serialized JSON snapshot of `categories`, `decks`, `cards`, `reviewHistory`, and `settings`.

On restore, `RushRepository.restoreFromPayload` verifies the SHA-256 checksum and uses `OnConflictStrategy.IGNORE` by deterministic UUID so importing the same `.apkj` twice never creates duplicate decks or merges unrelated decks.
