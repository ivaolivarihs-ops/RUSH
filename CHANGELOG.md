# CHANGELOG.md — RUSH Project Change Log

## Entry Format
Use the following structure when recording future updates:
```markdown
## [YYYY-MM-DD] — <Short Feature / Fix Title>
- **Summary:** Concise description of what changed and why.
- **Affected Files:** List of created, modified, or deleted paths under `app/src/`.
- **Database / Migration Impact:** None, or describe schema version bump and `Migration(x, y)`.
- **CI Build Fix:** Fixed raw multiline string literal at `NoteComponents.kt:1082` (replaced unescaped newline in empty-outline message with `\n\n`) and audited all 19 modified/created `.kt` files for zero unescaped single-line string newlines.
- **Verification:** Unit tests added/updated and build checks performed.
```

---

## [2026-12-17] — MCQ Cram White Selection, Manual RIGHT/WRONG Evaluation, Session Recovery & Results; Read-Only Deck Notes & Word-Style Navigation Pane
- **Summary:**
  - **MCQ Cram Selection & Manual Evaluation:** Removed automatic green/red highlighting when selecting an answer or revealing rationale in Multiple Choice Cram; selected options now display a crisp white outline, white outer glow, and selection dot that remain visible after revealing rationale. Added **WRONG** (left, red) and **RIGHT** (right, green) manual evaluation buttons after rationale reveal, applying red/green evaluation styling only after manual evaluation and allowing evaluation changes without duplicate scoring records.
  - **Persistent MCQ Cram Session Recovery & Results:** Added Room persistence (`cram_sessions` and `cram_question_states` with `UNIQUE(sessionId, cardId)`), `CramSessionEngine`, backup/sync payload support (`ApkjPayload`, `RushSyncPayload`), and a **CONTINUE** / **RESET** recovery popup when starting Multiple Choice Cram with an unfinished session for that deck/difficulty filter scope. **CONTINUE** restores exact queue order, index, selected answer, rationale visibility, prior evaluations, and score; **RESET** starts fresh from 0; completed sessions never trigger recovery. Added the Cram Results screen showing Total Questions, Correct, Wrong, Final Score (`X/100`), and Accuracy percentage (counting only manually evaluated answers), with **REVIEW ANSWERS** (including inline RIGHT/WRONG re-evaluation), **RESTART**, and **BACK TO DECK**.
  - **Deck Notes Read-Only Editing & Word-Style Navigation Pane:** Switched Deck Notes to open in read-only mode by default (`isPreviewMode = true`), removed 350ms debounced/dispose auto-save overwrites, locked title/captions/tables/attachment deletions in read-only mode, added explicit **Edit** and **Save** actions (returning to read-only after saving), and added an Unsaved Changes (**Save** / **Discard** / **Cancel**) guard on exit. Added `NoteOutlineManager` and a collapsible right-docked `DeckNotesNavigationPane` (hidden by default, toggled from the right side of the Notes top bar) with strict Markdown `# ` / `## ` / `### ` heading detection on typing or pasting (never misclassifying ordinary paragraphs or `#hashtags`), hierarchical H1–H3 indentation, duplicate-heading safety via `NoteBlock.id`, click-to-scroll, live outline updates, and active-section highlighting.
- **Affected Files (Created / Modified / Deleted):**
  - **Created:**
    - `app/src/main/java/com/rush/flashcards/data/local/entity/CramSessionEntity.kt`
    - `app/src/main/java/com/rush/flashcards/data/local/dao/CramSessionDao.kt`
    - `app/src/main/java/com/rush/flashcards/domain/CramSessionEngine.kt`
    - `app/src/main/java/com/rush/flashcards/domain/NoteOutlineManager.kt`
    - `app/src/test/java/com/rush/flashcards/CramSessionEngineTest.kt`
    - `app/src/test/java/com/rush/flashcards/NoteOutlineManagerTest.kt`
  - **Modified:**
    - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
    - `app/src/main/java/com/rush/flashcards/data/backup/ApkjBackupManager.kt`
    - `app/src/main/java/com/rush/flashcards/data/backup/ApkjFormat.kt`
    - `app/src/main/java/com/rush/flashcards/data/drive/RushSyncMetadata.kt`
    - `app/src/main/java/com/rush/flashcards/data/local/RushDatabase.kt`
    - `app/src/main/java/com/rush/flashcards/data/local/entity/Converters.kt`
    - `app/src/main/java/com/rush/flashcards/data/repository/RushRepository.kt`
    - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
    - `app/src/main/java/com/rush/flashcards/ui/components/NoteComponents.kt`
    - `app/src/main/java/com/rush/flashcards/ui/navigation/RushRoutes.kt`
    - `app/src/main/java/com/rush/flashcards/ui/screens/DeckDetailScreen.kt`
    - `app/src/main/java/com/rush/flashcards/ui/screens/DeckNotesScreen.kt`
    - `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt`
    - `CHANGELOG.md`
  - **Deleted:** None
- **Database / Migration Impact:** Bumped `RushDatabase` `version = 11` -> `12` with `MIGRATION_11_12` creating `cram_sessions` and `cram_question_states` (`CASCADE` foreign keys and `UNIQUE` index on `(sessionId, cardId)`).
- **Verification:** Added JVM unit tests (`CramSessionEngineTest`, `NoteOutlineManagerTest`) and verified delimiter balance, Room `MIGRATION_11_12` schema parity, route/ViewModel/screen signatures, and ZIP archive integrity via Python static checks; **Android Gradle build and JUnit test execution were not run** because JDK, Gradle, and the Android SDK are not installed in this container.

---

## [2026-12-17] — Rounded App Icons, APKG Icon & Categorization/Notes Packaging, Full MCQ Answer Reveal & Offline Deck Notes
- **Summary:** Standardized Material icons across all screens and UI components to crisp `Icons.Rounded.*` and `Icons.AutoMirrored.Rounded.*` alongside uniform `2.0f`-stroke `RushIcons`. Integrated exact APKG icon asset (`app/src/main/assets/rush_apkg_icon.webp`) via `RushApkgIconBadge` and `.apkg` archive bundling; upgraded APKG export/backup to automatically include RUSH categorization (`rush_categories_meta.json`: category hierarchy, decks, cards) and deck-scoped notes + `rush_notes_media/*` without prompting on export, while showing `Include Categorization` vs `Skip Categorization` on APKG import only when categorization metadata is detected. Enhanced `ReviewerScreen` post-answer MCQ reveal (`buildMcqBackRevealSections`) to show distinct `Answer Details`, `Rationale`, `Notes`, and back-side images cleanly below unchanged green/red option highlights. Added Offline Notes Per Deck (`RushDatabase` v11 `deck_notes`, `MIGRATION_10_11`, `NoteDao`, `NoteAttachmentStorage` SHA-256 deduplication, `NoteDocumentParser` DOCX/DOC/PDF extraction, `NoteComponents` with lazy `PdfRenderer` + bounded `LruCache` viewer and editable tables/images, `DeckNotesScreen`, and `Icons.Rounded.MenuBook` entry point directly below `MoreVert` on `DeckDetailScreen`).
- **Affected Files:**
  - `app/src/main/assets/rush_apkg_icon.webp`, `app/src/main/res/xml/file_paths.xml`
  - `app/src/main/java/com/rush/flashcards/RushApplication.kt`, `MainActivity.kt`, `ui/RushViewModel.kt`, `ui/navigation/RushRoutes.kt`
  - `app/src/main/java/com/rush/flashcards/data/local/{RushDatabase.kt,NoteAttachmentStorage.kt,dao/NoteDao.kt,entity/DeckNoteEntity.kt}`
  - `app/src/main/java/com/rush/flashcards/data/{export/ApkgPackageManager.kt,importer/NoteDocumentParser.kt,backup/ApkjFormat.kt,backup/ApkjBackupManager.kt,drive/RushSyncMetadata.kt,repository/RushRepository.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/components/{RushIcons.kt,RushSurface.kt,NoteComponents.kt,CardEditorDialog.kt,DeckCard.kt,FormattedCardText.kt,InteractiveMoveBar.kt,LightweightDestinationPicker.kt,MoveListItems.kt,MoveModeContainer.kt,QuizletWebViewDialog.kt,StudyHeatmap.kt,StudyTimerBar.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{DeckDetailScreen.kt,DeckNotesScreen.kt,ReviewerScreen.kt,ImportScreen.kt,ExportScreen.kt,AllDecksScreen.kt,CategoriesScreen.kt,CreateScreen.kt,FavoritesScreen.kt,HomeScreen.kt,LearningHistoryScreen.kt,RecentlyStudiedScreen.kt,SettingsScreen.kt,TrashScreen.kt}`
  - `app/src/test/java/com/rush/flashcards/{ApkgCategoryAndDuplicateTest.kt,DeckNotesAndApkgTest.kt}`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** Bumped `RushDatabase` `version = 10` -> `11` with `MIGRATION_10_11` creating `deck_notes` (`CASCADE` FK to `decks.id` and `deckId`, `deletedAt`, `contentHash` indexes).
- **Verification:** Static Kotlin/XML checks, asset SHA-256 verification, and Vite/TypeScript build & lint verification completed; **no Android Gradle build (`assembleDebug`) or JUnit test execution (`testDebugUnitTest`) was run** in this Node-only environment.

---

## [2026-12-16] — Smart Weekly Diagnostic Assessment, Isolated 60s Timer, Offline Category Classifier & Home Red Due Border
- **Summary:** Implemented the end-to-end Smart Weekly Diagnostic Assessment reusing existing Multiple Choice flashcards (`CardTypeDetector.resolveEffectiveCardType`). Added Room v10 tables (`diagnostic_assessments`, `diagnostic_question_results`) + `MIGRATION_9_10`, `DiagnosticEngine` (45% Difficult / 30% Moderate / 25% Never Taken adaptive mix with dynamic shortfall redistribution, Easy exclusion, <20 handling, pool rotation, `OfflineCategoryClassifier` keyword matcher without duplicate categories, `MIN_CATEGORY_SAMPLE = 3` category performance scoring separated from uncategorized misses, week-over-week trends, recurring mistakes, and deck recommendations), an isolated timestamp-persisted 60s countdown timer (`01:00` -> `00:01`) that marks expired questions Unanswered on resume without altering `StudyTimerBar`/RECALL/CRAM, the `HomeScreen` `Smart Weekly Diagnostic Assessment` card directly beneath `StudyHeatmap` with an outer-only red due border cleared solely upon completion, three diagnostic Compose screens (`DiagnosticIntroScreen`, `DiagnosticAssessmentScreen`, `DiagnosticResultsScreen` with one-tap uncategorized assignment and Open Deck review links), `.apkj` + Google Drive sync support (`RushSyncMetadata`, `ApkjFormat`), and JVM unit tests (`DiagnosticEngineTest`).
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/data/local/RushDatabase.kt` (v10, `MIGRATION_9_10`)
  - `app/src/main/java/com/rush/flashcards/data/local/entity/{Converters.kt,DiagnosticEntity.kt}`
  - `app/src/main/java/com/rush/flashcards/data/local/dao/{CardDao.kt,DiagnosticDao.kt}`
  - `app/src/main/java/com/rush/flashcards/data/backup/{ApkjFormat.kt,ApkjBackupManager.kt}`
  - `app/src/main/java/com/rush/flashcards/data/drive/RushSyncMetadata.kt`
  - `app/src/main/java/com/rush/flashcards/data/repository/RushRepository.kt`
  - `app/src/main/java/com/rush/flashcards/domain/DiagnosticEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/{RushViewModel.kt,navigation/RushRoutes.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{HomeScreen.kt,DiagnosticIntroScreen.kt,DiagnosticAssessmentScreen.kt,DiagnosticResultsScreen.kt}`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/test/java/com/rush/flashcards/DiagnosticEngineTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** Bumped `RushDatabase` `version = 9` -> `10` with `MIGRATION_9_10` (ensures `categories.parentCategoryId` if missing, adds `diagnostic_assessments` and `diagnostic_question_results` with indexes and `CASCADE` on `assessmentId`).
- **Verification:** Static Kotlin syntax, import/signature checks, and JSZip bundle verification completed; **no Android Gradle build (`assembleDebug`) or JUnit test execution (`testDebugUnitTest`) was run** in this environment.

---

## [2026-12-16] — Zero-Flash Saved Theme Startup, Updated Exterior/Soft Apricot Icons, Adaptive Launcher Sizing & Dark Theme White Typography
- **Summary:** Eliminated the brief Soft Apricot flash on cold start by adding synchronous SharedPreferences persistence (`RushThemePreferences`) alongside Room `app_settings`, gating `MainActivity`'s first Compose render via `RushViewModel.isThemeReady`, and setting the window background & status bar contrast in `MainActivity.onCreate` before `setContent` using the cached theme. Replaced the old foreground icon (`media_a582fc72...`) completely across all launcher and adaptive resources: `ic_rush_icon_soft_apricot.png` now uses the specified Soft Apricot artwork (`step_341_media_6.webp`), and exterior launcher assets (`mipmap-{mdpi..xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png` + seamless warm-apricot `ic_launcher_background.xml`) now use `media_4ad7c7f61e0ae8e9c19ef41af5adea4b.png` filling the launcher aperture cleanly with no white borders. Also preserved full dark-theme white typography contrast, `RushGlassSubSurface` styling across Statistics/DeckDetail/Reviewer/Settings/Import, and an empty overwrite stub at `ui/components/MoveListItems.kt` alongside `ui/move/MoveListItems.kt`.
- **Affected Files:**
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
  - `app/src/main/java/com/rush/flashcards/ui/theme/{Theme.kt,RushThemePreferences.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/components/{RushSurface.kt,CardEditorDialog.kt,DeckCard.kt,DifficultyIndicatorBar.kt,InteractiveMoveBar.kt,LightweightDestinationPicker.kt,QuizletWebViewDialog.kt,StudyHeatmap.kt,StudyTimerBar.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/move/MoveListItems.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{DeckDetailScreen.kt,LearningHistoryScreen.kt,ReviewerScreen.kt,ImportScreen.kt,SettingsScreen.kt,CreateScreen.kt,ExportScreen.kt}`
  - `app/src/main/res/mipmap-anydpi-v26/{ic_launcher.xml,ic_launcher_round.xml}`
  - `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png`
  - `app/src/main/res/drawable/{ic_adaptive_launcher_*.xml,ic_adaptive_bg_*.xml}`
  - `app/src/main/res/drawable-nodpi/ic_adaptive_fg_*.png`
  - `app/src/test/java/com/rush/flashcards/ThemeTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`).
- **Verification:** Static Kotlin bracket/import checks, XML parsing on manifest and adaptive icon resources, `identify` PNG verification, and JSZip archive tests completed; **no Android Gradle build or JUnit test execution was run** in this environment.

---

## [2026-12-15] — Themes, Per-Theme Bespoke Icons, Dynamic Launcher Switching, Collapsible Panel, and Dark Glassy White Hierarchy
- **Summary:** Replaced the legacy violet launcher icons with the light Soft Apricot icon as default (`ic_rush_icon_soft_apricot.png` + `mipmap-*`), added all 7 custom theme-matched rounded squircle icons (`ic_rush_icon_{soft_apricot,light_glossy_pink,platinum_slate,deep_burgundy,muted_violet,dark_amethyst,dark_glassy_gloss}.png`), updated `RushIconStyle` and `RushBrandIcon` across the Theme Gallery, live preview card, navigation drawer, and Home bar, added `<activity-alias>` launcher switching in `AndroidManifest.xml` + `RushLauncherIconManager` wired into `RushViewModel.setThemeMode`, added 4 new themes including a monochrome smoked-glass `Dark Glassy Gloss` theme with bright/soft/muted white typography & icon hierarchy (zero blue/violet tint), made `SettingsScreen` Theme Customization smoothly collapsible via a `Hide` / `Show Themes` button, and modernized cards, transparent screen `Scaffold`s, backdrops, and rounded shapes using `RushAmbientBackdrop` and `RushModernCard`.
- **Affected Files:**
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/java/com/rush/flashcards/ui/theme/{Color.kt,Theme.kt,RushLauncherIconManager.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
  - `app/src/main/java/com/rush/flashcards/ui/components/{RushSurface.kt,DeckCard.kt}`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{HomeScreen,SettingsScreen,DeckDetailScreen,ReviewerScreen,AllDecksScreen,CategoriesScreen,CreateScreen,ExportScreen,ImportScreen,RecentlyStudiedScreen,SearchScreen,TrashScreen}.kt`
  - `app/src/main/res/drawable/{ic_rush_icon_soft_apricot.png,ic_rush_icon_light_glossy_pink.png,ic_rush_icon_platinum_slate.png,ic_rush_icon_deep_burgundy.png,ic_rush_icon_muted_violet.png,ic_rush_icon_dark_amethyst.png,ic_rush_icon_dark_glassy_gloss.png,ic_launcher_background.xml}`
  - `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png`
  - `app/src/test/java/com/rush/flashcards/ThemeTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`).
- **Verification:** Static Kotlin/XML inspection across all modified files and visual/transparency inspection of all generated PNG icon assets completed; **no Gradle build or unit test execution was run** in this environment.

---

## [2026-12-15] — RUSH Statistics Targeted Upgrade (Coverage, Frequency & Battery-Health Grid Cards)
- **Summary:** Upgraded `AnalyticsEngine` and `LearningHistoryScreen` while keeping `StudyHeatmap`, `Learning Progress`, `Recommended to Review`, and `Categorical Learning Progress` completely untouched. Added zero-activity deck retention, explicit `availableCards`/`attemptedCards`/`unstudiedCards` tracking across Recall and Cram, separate study coverage (`coveragePercent`) for `Least Reviewed Major Decks` / `Least Reviewed Subdecks`, peer-normalized study frequency (`activityPercent`) for `Most Repeated Major Decks` / `Most Repeated Subdecks`, minimum Recall attempt threshold (`MIN_REVIEWS_FOR_PERFORMANCE = 3`) with `INSUFFICIENT_DATA`/`UNSTUDIED` categories so low-attempt or unstudied decks are never misclassified as strong or weak, and responsive battery-health rounded card grids displaying short `deck.title` names with direct navigation to `deck.id`.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/domain/AnalyticsEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/LearningHistoryScreen.kt`
  - `app/src/test/java/com/rush/flashcards/AnalyticsEngineTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`).
- **Verification:** Static source inspection completed across modified files; **no Gradle build (`assembleDebug`) or unit test execution (`testDebugUnitTest`) was run** in this environment (`java`/`gradle` are not installed).

---

## [2026-12-15] — Interactive MCQ Reviewer Classification Guard, Rounded Icons & Two-Step Study Format Documentation
- **Summary:** Hardened `ReviewerScreen` MCQ classification via `resolveReviewerMcqMetadata(card)` -> `CardTypeDetector.resolveEffectiveCardType(card)` so explicit MCQs and un-overridden legacy `BASIC` MCQs render interactively while manually overridden `BASIC` or `CLOZE` cards (`manualOverride = true`) cannot render as MCQs; updated `StudyCardFilterNavigationTest` with format-filter and legacy/override MCQ classification tests; switched `MainActivity` drawer, top app bar, and sync status icons to `Icons.Rounded.*` / `Icons.AutoMirrored.Rounded.*`; and synchronized project documentation with the active `:app` codebase (including two-step `StudyFormatSelector`, `RushIcons`, interactive `ReviewerScreen` MCQ UI, and explicit missing wrapper/CI file reporting).
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt` (added `resolveReviewerMcqMetadata(card)` backed by `CardTypeDetector.resolveEffectiveCardType(card)` so manually overridden `BASIC`/`CLOZE` cards never render as MCQs)
  - `app/src/test/java/com/rush/flashcards/StudyCardFilterNavigationTest.kt` (updated `resolveEffectiveStudyCardFilter` assertions for non-null `StudyCardFilter` preservation and added `resolveReviewerMcqMetadata` / `CardTypeDetector.resolveEffectiveCardType` tests for legacy MCQs and manual `BASIC`/`CLOZE` overrides)
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt` (replaced `Icons.Filled.*` / `Icons.AutoMirrored.Filled.*` imports and call sites with `Icons.Rounded.*` / `Icons.AutoMirrored.Rounded.*`)
  - `GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md` (synchronized documentation with active implementation and repository inventory)
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`; known `MIGRATION_8_9` concern preserved as documented).
- **Verification:** Static source inspection completed across `ReviewerScreen.kt`, `CardTypeDetector.kt`, `StudyCardFilterNavigationTest.kt`, `MainActivity.kt`, `DeckOrganizer.kt`, `DeckDetailScreen.kt`, `RushIcons.kt`, and `app/build.gradle.kts`. Updated unit tests in `StudyCardFilterNavigationTest.kt` (21 total test files in `app/src/test/java/com/rush/flashcards/`) were verified statically but **no Gradle build or unit test execution was run** in this environment.

---

## [2026-12-15] — Documentation Synchronization for Expanded Undo/Redo & Flashcards/MCQ Study Filtering
- **Summary:** Synchronized `GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, and `CHANGELOG.md` with the current workspace (`RUSH-ede889b92500ddaf5d4e6a2954b6336708466abe`), documenting the expanded `UndoRedoManager` action set, grouped recording, and transactional undo/redo wiring alongside `StudyCardFilter` (`FLASHCARDS` / `MCQ`) deck stats, route query filtering, and queue filtering. Explicitly recorded that these features are present in the codebase but not build/runtime-verified, that Undo/Redo persistence across app restarts is incomplete, and that the `MIGRATION_8_9` index/column concern remains preserved.
- **Affected Files:**
  - `GEMINI.md`
  - `ARCHITECTURE.md`
  - `FEATURE_STATUS.md`
  - `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`); known `MIGRATION_8_9` concern (`index_categories_parentCategoryId` without preceding `ALTER TABLE categories ADD COLUMN parentCategoryId`) preserved as documented.
- **Verification:** Static source inspection completed; **no tests were executed and no Gradle build was run** in this environment.

---

## [Baseline: Commit `ede889b92500ddaf5d4e6a2954b6336708466abe`] — Persistent Project Reference & Consolidated `:app` Baseline
- **Summary:** Established the persistent project documentation system (`GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`) at the repository root after auditing the `ede889b9` Android Studio archive. Recorded the consolidated `:app` module architecture, Room v9 schema, Card Type Detection system, and Interactive Move Mode implementation without altering application source code.
- **Affected Files (Documentation Added/Updated):**
  - `GEMINI.md`
  - `ARCHITECTURE.md`
  - `FEATURE_STATUS.md`
  - `CHANGELOG.md`
- **Database / Migration Impact:** Baseline documented at `RushDatabase` `version = 9` (`MIGRATION_2_3` through `MIGRATION_8_9`); no schema changes introduced in this documentation update.
- **Verification:** Archive structure and active `:app` sources verified via static inspection; **no Gradle build or test execution was run** in this environment.
