# CHANGELOG.md — RUSH Project Change Log

## Entry Format
Use the following structure when recording future updates:
```markdown
## [YYYY-MM-DD] — <Short Feature / Fix Title>
- **Summary:** Concise description of what changed and why.
- **Affected Files:** List of created, modified, or deleted paths under `app/src/`.
- **Database / Migration Impact:** None, or describe schema version bump and `Migration(x, y)`.
- **Verification:** Unit tests added/updated and build checks performed.
```

---

## [2026-12-15] — Themes, Light & Glossy App Icons, and UI Modernization
- **Summary:** Replaced all violet app launcher icons with the light RUSH icon (`ic_rush_logo.png`, `ic_launcher_background.xml`, and `mipmap-*` densities), added `ic_rush_logo_glossy_pink.png` for Light Glossy Pink and obsidian glass badge styling for Dark Glassy Gloss, introduced dynamic theme-matched `RushBrandIcon` across the Theme Gallery, navigation drawer, and Home bar (with zero violet icons), added 4 new themes (`Deep Burgundy / Rose`, `Muted Violet / Dark Purple`, `Dark Glassy Gloss`, `Light Glossy Pink`) alongside existing themes with smooth color transitions, and modernized cards, transparent screen `Scaffold`s, backdrops, and rounded shapes across the app using `RushAmbientBackdrop` and `RushModernCard`.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/ui/theme/Color.kt`, `Theme.kt`
  - `app/src/main/java/com/rush/flashcards/ui/components/RushSurface.kt`, `DeckCard.kt`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{HomeScreen,SettingsScreen,DeckDetailScreen,ReviewerScreen,AllDecksScreen,CategoriesScreen,CreateScreen,ExportScreen,ImportScreen,RecentlyStudiedScreen,SearchScreen,TrashScreen}.kt`
  - `app/src/main/res/drawable/{ic_rush_logo.png,ic_rush_logo_glossy_pink.png,ic_launcher_background.xml}`
  - `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png`
  - `app/src/test/java/com/rush/flashcards/ThemeTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`).
- **Verification:** Static source inspection across all modified Kotlin/XML files and visual inspection of generated PNG icon assets completed; **no Gradle build or unit test execution was run** in this environment.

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
