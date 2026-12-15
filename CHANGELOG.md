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

## [2026-12-15] — Documentation Synchronization for Expanded Undo/Redo & Flashcards/MCQ Study Filtering
- **Summary:** Synchronized `GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, and `CHANGELOG.md` with the current workspace (`RUSH-ede889b92500ddaf5d4e6a2954b6336708466abe`), documenting the expanded `UndoRedoManager` action set, grouped recording, and transactional undo/redo wiring alongside `StudyCardFilter` (`FLASHCARDS` / `MCQ`) deck stats, route query filtering, and queue filtering. Explicitly recorded that these features are present in the codebase but not build/runtime-verified, that Undo/Redo persistence across app restarts is incomplete, that interactive MCQ study UI in `ReviewerScreen` is not yet implemented, and that the `MIGRATION_8_9` index/column concern remains preserved.
- **Affected Files:**
  - `GEMINI.md` (updated rules/guardrails for Undo/Redo, `StudyCardFilter`, `MIGRATION_8_9`, and unverified build/test status)
  - `ARCHITECTURE.md` (updated module layout, `StudyCardFilter` / `DeckModeStats` / `?cardType=` routes, and expanded `UndoRedoManager` / `RushViewModel` / `RushRepository` flows)
  - `FEATURE_STATUS.md` (updated codebase status, partial features, test inventory count of 21 files vs. unexecuted tests, Undo/Redo restart-persistence gap, interactive MCQ UI limitation, and `MIGRATION_8_9` concern)
  - `CHANGELOG.md` (added `2026-12-15` synchronization entry)
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`); known `MIGRATION_8_9` concern (`index_categories_parentCategoryId` without preceding `ALTER TABLE categories ADD COLUMN parentCategoryId`) preserved as documented.
- **Verification:** Static source inspection completed across `UndoRedoManager.kt`, `RushViewModel.kt`, `RushRepository.kt`, `MainActivity.kt`, `Converters.kt`, `DeckOrganizer.kt`, `RushRoutes.kt`, `DeckDetailScreen.kt`, `ReviewerScreen.kt`, `UndoRedoManagerTest.kt`, and `StudyCardFilterNavigationTest.kt`. Existing test files (21 files under `app/src/test/java/com/rush/flashcards/`) were identified statically but **no tests were executed and no Gradle build was run** in this environment.

---

## [Baseline: Commit `ede889b92500ddaf5d4e6a2954b6336708466abe`] — Persistent Project Reference & Consolidated `:app` Baseline
- **Summary:** Established the persistent project documentation system (`GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`) at the repository root after auditing the `ede889b9` Android Studio archive. Recorded the consolidated `:app` module architecture, Room v9 schema, Card Type Detection system, and Interactive Move Mode implementation without altering application source code.
- **Affected Files (Documentation Added/Updated):**
  - `GEMINI.md` (created)
  - `ARCHITECTURE.md` (updated to reflect Room v9, `CardTypeDetector`, `InteractiveMoveSession`, and 20 unit test suites)
  - `FEATURE_STATUS.md` (updated with verified features, partial implementations, and architectural debt audit)
  - `CHANGELOG.md` (created)
- **Database / Migration Impact:** Baseline documented at `RushDatabase` `version = 9` (`MIGRATION_2_3` through `MIGRATION_8_9`); no schema changes introduced in this documentation update.
- **Verification:** Archive structure, 99 production files in `app/src/main/`, and 20 test suites in `app/src/test/` verified via static inspection; runtime Gradle execution deferred to CI (`.github/workflows/android.yml`).
