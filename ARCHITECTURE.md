# ARCHITECTURE.md — RUSH Android App (`com.rush.flashcards`)

## 1. Active Project Structure
The Gradle project (`settings.gradle.kts` -> `include(":app")`) builds solely from `:app` (using root `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, and `gradle/wrapper/gradle-wrapper.properties`; `gradlew`, `gradlew.bat`, `gradle-wrapper.jar`, `app/debug.keystore`, and `.github/` workflows are not present in the workspace):
```text
app/
├── build.gradle.kts                  # Android application module (compileSdk 35, minSdk 26, targetSdk 35)
└── src/
    ├── main/
    │   ├── AndroidManifest.xml       # RushApplication, MainActivity, 7 theme-matched <activity-alias> launcher icons, FileProvider (${applicationId}.fileprovider)
    │   ├── java/com/rush/flashcards/
    │   │   ├── RushApplication.kt    # Manual singleton graph (Database, ImageStorage, Repository, DriveCoordinator)
    │   │   ├── MainActivity.kt       # Single-Activity Compose host, ModalNavigationDrawer (Rounded icons), NavHost, Undo/Redo & Move UI
    │   │   ├── data/
    │   │   │   ├── backup/           # ApkjFormat.kt, ApkjBackupManager.kt (.apkj ZIP + SHA-256 manifest)
    │   │   │   ├── drive/            # GoogleDriveApiClient, AuthHelper, BackupCoordinator, LinkParser, Models, RushSyncMetadata
    │   │   │   ├── export/           # ApkgPackageManager.kt (anki2 + zstd anki21b), DeckExporter.kt (.apkg/CSV/TSV/TXT)
    │   │   │   ├── importer/         # QuizletImporter.kt (__NEXT_DATA__/HTML + WebView fallback), BulkImporter.kt
    │   │   │   ├── local/            # RushDatabase.kt (v10), CardImageStorage.kt, dao/* (incl. DiagnosticDao), entity/* (incl. DiagnosticEntity)
    │   │   │   └── repository/       # RushRepository.kt (Room transactions, flows, tracked mutations, undo/redo, diagnostic lifecycle, sync)
    │   │   ├── domain/
    │   │   │   ├── AnalyticsEngine.kt        # Dashboard, heatmap, retention & per-deck mastery calculations
    │   │   │   ├── CardTypeDetector.kt       # Automatic & manual BASIC / CLOZE / MULTIPLE_CHOICE, resolveEffectiveCardType & filter matching
    │   │   │   ├── ClozeParser.kt            # {{c1::answer::hint}} parser and prompt/reveal formatter
    │   │   │   ├── DeckOrganizer.kt          # Hierarchy paths, sorting, filtered study queues, mode stats, cycle detection
    │   │   │   ├── DestinationIndex.kt       # Precomputed DestinationSearchIndex for fast move filtering
    │   │   │   ├── DiagnosticEngine.kt       # Weighted 45/30/25 MCQ diagnostic selection, OfflineCategoryClassifier, MIN_CATEGORY_SAMPLE=3 & timestamp timer
    │   │   │   ├── FsrsScheduler.kt          # FSRS spaced-repetition interval/stability/difficulty engine
    │   │   │   ├── InteractiveMoveSession.kt # Active String-ID move state & InteractiveMoveValidator
    │   │   │   ├── StudyEventHook.kt         # Extension hook interface for study lifecycle events
    │   │   │   ├── UndoRedoManager.kt        # @Serializable undo/redo stack, grouped edits, recursion guard & JSON helpers
    │   │   │   └── move/                     # Legacy/unwired Long-ID move helpers (see FEATURE_STATUS.md)
    │   │   └── ui/
    │   │       ├── RushViewModel.kt          # Central AndroidViewModel exposing StateFlows, Undo/Redo, Diagnostic & UI actions
    │   │       ├── navigation/RushRoutes.kt  # Route constants & argument builders (including ?cardType= filter & diagnostic routes)
    │   │       ├── screens/                  # 17 Compose screens (Home, DeckDetail, Reviewer with MCQ UI, DiagnosticIntro/Assessment/Results, Import, etc.)
    │   │       ├── components/               # CardEditorDialog, DeckCard, RushSurface (RushBrandIcon/RushAmbientBackdrop/RushModernCard/RushGlassSubSurface), RushIcons, InteractiveMoveBar, etc.
    │   │       ├── move/                     # Legacy/unwired Long-ID move UI components
    │   │       └── theme/                    # Color.kt, Theme.kt (7 themes + RushIconStyle + RushThemeTokens), RushThemePreferences.kt (synchronous cold-start theme cache), RushLauncherIconManager.kt (dynamic activity-alias switching)
    │   └── res/                      # Full-bleed adaptive & legacy mipmaps, <adaptive-icon> XMLs (ic_adaptive_launcher_*, ic_adaptive_bg_*, drawable-nodpi/ic_adaptive_fg_*), 7 in-app icons (ic_rush_icon_*.png), themes.xml, file_paths.xml
    └── test/java/com/rush/flashcards/ # 23 JVM unit test files in source tree (incl. ThemeTest & DiagnosticEngineTest)
```
*Note:* Root directories `main/`, `test/`, `RUSH/`, `RUSH-Android/`, `RUSH-Flashcards/`, `rush_manual_move_feature/`, `rush_move_mode_system/`, root `AnalyticsEngine.kt`, `rush_move_mode.patch`, and `.zip` archives are historical snapshots/artifacts not included in Gradle compilation. *(Note: Implementation details below reflect static code inspection; build/test execution was not run in this environment.)*

---

## 2. Database Schema (`RushDatabase`, Version 10) & Migrations
Database file: `rush_flashcards.db`. Type converters in `Converters.kt` map enums (`DeckSourceType`, `CardStatus`, `ReviewRating`, `CramDifficulty`, `StudyMode`, `CardType`, `ActivityType`, `DiagnosticAssessmentStatus`, `DiagnosticClassification`) to `String` (with `StudyCardFilter` also defined in `Converters.kt` for study-format filtering: `FLASHCARDS`, `MCQ`).

### Entities & Relationships
1. **`categories` (`CategoryEntity`)**: `id` (PK), `name`, `parentCategoryId` (nullable self-ref), `description`, `colorHex`, `sortOrder`, `createdAt`, `updatedAt`, `deletedAt`.
2. **`decks` (`DeckEntity`)**: `id` (PK), `title`, `description`, `categoryId` (FK -> `categories.id` `SET_NULL`), `parentDeckId` (indexed nullable self-ref), `isMainDeck`, `coverIcon`, `sourceType` (`LOCAL`/`QUIZLET`/`BACKUP`), `sourceUrl`, `isPinned`, `isFavorite`, `isArchived`, `sortOrder`, `activityClearedAt`, `createdAt`, `updatedAt`, `lastStudiedAt`, `deletedAt`.
3. **`cards` (`CardEntity`)**: `id` (PK), `deckId` (FK -> `decks.id` `CASCADE`), `front`, `back`, `notes`, `categoryId` (FK -> `categories.id` `SET_NULL`), `cardType` (`BASIC`/`CLOZE`/`MULTIPLE_CHOICE`), `typeMetadataJson` (JSON envelope for `manualOverride` and `McqMetadata`), `isFavorite`, `cramDifficulty` (`NONE`/`EASY`/`MODERATE`/`DIFFICULT`), `cramReviewCount`, `lastCramStudiedAt`, `status` (`NEW`/`LEARNING`/`REVIEW`/`RELEARNING`), `difficulty`, `stability`, `intervalDays`, `previousIntervalDays`, `learningStepIndex`, `reviewCount`, `correctCount`, `lapses`, `lastReviewedAt`, `dueAt`, `sortOrder`, `createdAt`, `updatedAt`, `deletedAt`.
4. **`card_images` (`CardImageEntity`)**: `id` (PK), `cardId` (FK -> `cards.id` `CASCADE`), `side` (`FRONT`/`BACK`), `fileName` (stored via `CardImageStorage`), `mimeType`, `sortOrder`, `createdAt`.
5. **`review_history` (`ReviewHistoryEntity`)**: `id` (PK), `cardId` (FK -> `cards.id` `CASCADE`), `deckId` (FK -> `decks.id` `CASCADE`), `rating` (`AGAIN`/`HARD`/`GOOD`/`EASY`), `previousIntervalDays`, `newIntervalDays`, `dueAt`, `difficultyAfter`, `stabilityAfter`, `reviewedAt`, `sessionId`, `durationMs`, `deletedAt`.
6. **`app_settings` (`AppSettingsEntity`)**: `key` (PK), `value` (`theme_mode`, `text_scale`, `timer_enabled`, `timer_seconds`, `diagnostic_last_completed_at`, Drive sync keys).
7. **`activity_logs` (`ActivityLogEntity`)**: `id` (PK), `type` (`ActivityType`), `itemName`, `deckId`, `deckPath`, `details`, `timestamp`.
8. **`diagnostic_assessments` (`DiagnosticAssessmentEntity`)**: `id` (PK), `startedAt`, `completedAt`, `status` (`IN_PROGRESS`/`COMPLETED`/`ABANDONED`), `currentQuestionIndex`, `totalQuestions`, `correctCount`, `incorrectCount`, `unansweredCount`, `accuracyPercent`, `difficultCount`, `moderateCount`, `neverTakenCount`, `discoveredCategorizedCount`, `discoveredUncategorizedCount`, `totalDurationMs`, `updatedAt`.
9. **`diagnostic_question_results` (`DiagnosticQuestionResultEntity`)**: `id` (PK), `assessmentId` (FK -> `diagnostic_assessments.id` `CASCADE`), `orderIndex`, `cardId`, `sourceDeckId`, `sourceDeckTitleSnapshot`, `questionTextSnapshot`, `choicesJsonSnapshot`, `correctAnswerSnapshot`, `rationaleSnapshot`, `selectedAnswer`, `isCorrect`, `isUnanswered`, `responseTimeMs`, `classificationSnapshot`, `categoryIdSnapshot`, `categoryNameSnapshot`, `wasPreviouslyAttempted`, `previousDiagnosticAppearances`, `wasAutoCategorized`, `needsManualCategorization`, `questionStartedAt`, `questionDeadlineAt`, `answeredAt`.

### Registered DAOs on `RushDatabase`
`CategoryDao`, `DeckDao`, `CardDao`, `CardImageDao`, `ReviewHistoryDao`, `SettingsDao`, `ActivityLogDao`, `DiagnosticDao`.

### Migration Chain (`MIGRATION_2_3` -> `MIGRATION_9_10`)
- **`2 -> 3`**: Adds `decks.parentDeckId` (indexed) and `decks.isMainDeck`.
- **`3 -> 4`**: Adds `cards.cramDifficulty` (indexed).
- **`4 -> 5`**: Adds `cards.cramReviewCount` and `cards.lastCramStudiedAt`.
- **`5 -> 6`**: Adds `decks.sortOrder` and `decks.activityClearedAt`.
- **`6 -> 7`**: Creates `activity_logs` table.
- **`7 -> 8`**: Adds composite indexes (`index_cards_deck_deleted_sort`, `index_cards_deleted_status_due`, `index_history_deleted_reviewed`, `index_categories_deleted_name`) and cleans up legacy `"Uncategorized"` category rows.
- **`8 -> 9`**: Adds `cards.categoryId` (FK `SET_NULL`), `cards.cardType` (default `'BASIC'`), `cards.typeMetadataJson`, and indexes `index_cards_categoryId`, `index_cards_cardType`, `index_cards_category_deleted`, `index_categories_parentCategoryId`.
- **`9 -> 10`**: Safely ensures `categories.parentCategoryId` exists via `PRAGMA table_info(categories)`, creates `diagnostic_assessments` and `diagnostic_question_results` with indexes and `CASCADE` on `assessmentId`.

---

## 3. Navigation & Screen Relationships (`RushRoutes` & `MainActivity`)
`MainActivity` hosts a `ModalNavigationDrawer` (using `Icons.Rounded.*` and `Icons.AutoMirrored.Rounded.*` across drawer items, top app bar actions, and `SyncStatusTopBarButton`) wrapping a `Scaffold` with top-bar Undo/Redo triggers (`canUndo` / `canRedo` bound to `vm::undo` and `vm::redo`), persistent `InteractiveMoveTopBanner` and `InteractiveMoveBottomBar` overlays, and a Compose `NavHost` (`startDestination = RushRoutes.HOME`):
- **Drawer Top-Level Routes:**
  - `home` (`HomeScreen`): Dashboard overview, study stats, `StudyHeatmap`, `SmartWeeklyDiagnosticCard` (with outer-only red border/glow when due or unfinished), pinned/recent decks, and quick navigation actions.
  - `all_decks` (`AllDecksScreen`): Full deck tree browser, reordering, multi-select move/delete.
  - `categories` (`CategoriesScreen`): Category CRUD and filtered deck browsing.
  - `favorites` (`FavoritesScreen`): Starred decks and favorite cards search.
  - `recently_studied` (`RecentlyStudiedScreen`): Recent study sessions & activity log feed.
  - `history` (`LearningHistoryScreen`): `StudyHeatmap`, collection learning progress, review recommendations, categorical learning progress, Study Improvement & Performance (with battery-health grid cards for `Needs More Attention` and `Performing Well`), `Least Reviewed` major decks/subdecks (study coverage), `Most Repeated` major decks/subdecks (study frequency), and review history management, styled with `RushModernCard` and `RushGlassSubSurface` rounded containers.
  - `import` (`ImportScreen`): `.apkg`/`.apkj` file picker, Quizlet single/bulk/folder importer (`QuizletWebViewDialog`), and bulk text/CSV parser.
  - `create` (`CreateScreen`): New deck/subdeck creation flow.
  - `export` (`ExportScreen`): Multi-deck export to `.apkg`, `.apkj`, CSV, TSV, or TXT.
  - `trash` (`TrashScreen`): Soft-deleted decks, cards, and categories with restore/permanent delete.
  - `settings` (`SettingsScreen`): Collapsible dynamic-icon Theme Gallery (`Hide` / `Show Themes` with animated expand/collapse and active summary), live preview card, 7 themes (including Deep Burgundy / Rose, Muted Violet / Dark Purple, Dark Glassy Gloss with monochrome white typography hierarchy, and Light Glossy Pink), text scale, study timer, FSRS scheduling parameters, and Google Drive backup/sync controls.
- **Contextual / Parameterized Routes:**
  - `search` (`SearchScreen`): Global search across decks and cards.
  - `deck/{deckId}` (`DeckDetailScreen`): Deck header, subdeck list, paginated card list (`activeDeckCards`), two-step `StudyFormatSelector` (`Flashcards` vs `Multiple Choice` using `RushIcons` and `DeckModeStats`) paired with `Recall` / `Cram` mode launchers, `CardEditorDialog`, front/back swap, and move mode triggers.
  - `review/{deckId}?cardType={cardType}` (`ReviewerScreen`): Single-deck FSRS recall study session with optional `StudyCardFilter` and interactive MCQ or Flashcard/Cloze rendering.
  - `review_main/{deckId}?cardType={cardType}` (`ReviewerScreen`): Recursive subtree FSRS recall study session across a deck and all nested subdecks with optional `StudyCardFilter`.
  - `review_cram/{deckId}/{filter}?cardType={cardType}` (`ReviewerScreen`): Non-destructive Cram session filtered by `CramDifficulty` (`ALL`, `NONE`, `EASY`, `MODERATE`, `DIFFICULT`) and optional `StudyCardFilter`.
  - `diagnostic/intro` (`DiagnosticIntroScreen`): Weekly diagnostic readiness preview, 45/30/25 weighted pool breakdown, start/resume launch, and past assessment history.
  - `diagnostic/session` (`DiagnosticAssessmentScreen`): Isolated 60s countdown per MCQ question (`01:00` -> `00:01`) persisted by deadline timestamp across background/process death, pause dialog, and auto-submit on completion.
  - `diagnostic/results?assessmentId={assessmentId}` (`DiagnosticResultsScreen`): Assessment accuracy, week-over-week trend, `MIN_CATEGORY_SAMPLE = 3` category performance bars, difficulty/discovery breakdown, quick manual category assignment for uncategorized items, recurring mistakes, Open Deck recommendations, and expandable answer review.

---

## 4. Core Workflows & Component Dependencies
```text
RushApplication
 ├── RushDatabase (Room v10) & CardImageStorage (internal files/card_images)
 ├── RushRepository (transactions, Flow aggregation, tracked batch ops, applyUndo/applyRedo, import/export)
 └── GoogleDriveBackupCoordinator (connectivity/mutation observer, Drive REST v3 sync)
       └── RushViewModel (StateFlows, paging, UndoRedoManager, InteractiveMoveSession)
             └── MainActivity -> Compose Screens & Components (RushIcons + Icons.Rounded)
```
- **Spaced Repetition, Cram & Two-Step Flashcards/MCQ Study Flow (`FsrsScheduler`, `DeckOrganizer`, `CardTypeDetector`, `DeckDetailScreen`, `ReviewerScreen`, `UndoRedoManager`):**
  - `DeckDetailScreen` computes `DeckModeStats` (`totalCards`, `flashcardCount`, `mcqCount`, and per-format due/new/cram counts), resolves a non-null `StudyCardFilter` via `DeckOrganizer.resolveEffectiveStudyCardFilter(...)`, renders `StudyFormatSelector` (`Flashcards` vs `Multiple Choice` with `RushIcons`), and launches `Recall` or `Cram` filtered to that format.
  - `DeckOrganizer.filterCardsByStudyType`, `buildStudyQueue`, `buildCombinedRecursiveQueue`, `buildCramQueue`, and `nextDueTimestamp` filter cards via `CardTypeDetector.matchesStudyFilter(card, cardFilter)` (matching explicit `CardType.MULTIPLE_CHOICE` and un-overridden legacy `BASIC` MCQs for `MCQ`, and `BASIC`/`CLOZE`/manual overrides for `FLASHCARDS`).
  - `ReviewerScreen` resolves MCQ rendering via `resolveReviewerMcqMetadata(card)` -> `CardTypeDetector.resolveEffectiveCardType(card)`:
    - When effective type is `MULTIPLE_CHOICE` with non-empty choices (explicit MCQ or legacy auto-detected `BASIC` MCQ), renders interactive choice cards (`A`..`H`), evaluates user selection (`Correct!`, `Incorrect`, or `Answer Revealed` banner with green/red feedback), displays the resolved correct answer, and reveals the `Rationale` (`mcqMetadata.rationale` or `card.notes`).
    - When `manualOverride = true` forces `CardType.BASIC` or `CardType.CLOZE`, `resolveEffectiveCardType(card)` prevents MCQ rendering even if residual `McqMetadata` or `A./B./C.` text exists.
  - `FsrsScheduler` computes next `stability`, `difficulty`, `intervalDays`, and `dueAt` for `AGAIN`/`HARD`/`GOOD`/`EASY` ratings, persisting `ReviewHistoryEntity` and recording a `ReviewAction` in `UndoRedoManager`.
  - Cram mode updates `cramDifficulty`, `cramReviewCount`, and `lastCramStudiedAt` without altering FSRS scheduling fields.
- **Expanded Undo/Redo Stack (`UndoRedoManager`, `RushViewModel`, `RushRepository`):**
  - `UndoRedoManager` tracks `@Serializable` `UndoableAction` entries (`ReviewAction`, `ToggleDeckFavorite`, `ToggleCardFavorite`, `SoftDeleteDeck`, `SoftDeleteCard`, `CreateCard`, `UpdateCards`, `MoveCards`, `CreateDeck`, `UpdateDecks`, `SoftDeleteDecksBatch`, `SoftDeleteCardsBatch`, `CategoryMutation`) up to `maxHistory = 50`.
  - `recordGrouped` merges rapid consecutive edits sharing a `groupKey` within `windowMs` (`1500L` default) for `UpdateCards`, `UpdateDecks`, and `CategoryMutation` while preserving the initial `before` state and latest `after` state.
  - `RushViewModel.undo()` and `redo()` execute `repo.applyUndo(action)` and `repo.applyRedo(action)` inside `db.withTransaction` while guarded by `withoutRecording` / `beginApplying()` / `endApplying()`. `UndoRedoManager.serializeState()` and `restoreSerializedState(...)` are implemented on the manager, but persistence across app restarts is not wired into `RushViewModel` / `AppSettingsEntity`.
- **Card Processing & Type Detection (`CardTypeDetector`, `ClozeParser`, `CardImageStorage`):**
  - `CardTypeDetector.detect` evaluates: (1) manual override flag, (2) structured MCQ fields, (3) consecutive `A.`, `B.`, `C.` (`..H.`) inline/multiline choices, (4) `ClozeParser.hasClozeSyntax(front)` (`{{cN::...}}`), defaulting otherwise to `BASIC`.
  - `ClozeParser` renders masked prompts (`[...]`) and revealed answers during review.
- **Interactive Move Mode (`InteractiveMoveSession`, `DestinationSearchIndex`, `LightweightDestinationPicker`):**
  - Users initiate `startMoveDecks` or `startMoveCards` in `RushViewModel`, navigate freely across `Home`, `AllDecks`, or `DeckDetail` (or pick directly via `LightweightDestinationPickerSheet`), and commit atomically via `RushRepository.moveDecksToParentTracked` / `moveCardsToDeckTracked` with cycle prevention (`DeckOrganizer.collectDescendantDeckIdsIndexed`).
- **Import, Export & Google Drive Sync:**
  - `ApkgPackageManager` reads/writes Anki `.apkg` archives (supporting legacy SQLite `collection.anki2` and Zstd-compressed `collection.anki21b` via `zstd-jni`) and bundles media.
  - `ApkjBackupManager` writes/restores native `.apkj` ZIP archives (`manifest.json` + `payload.json` + media) with SHA-256 verification and deterministic UUID upsert.
  - `GoogleDriveBackupCoordinator` syncs timestamped `YYYY-MM-DD hh-mm-ss AM/PM RUSH.apkg` files alongside `.rushmeta.json` (`RushSyncMetadata`) to avoid redundant archive downloads.
