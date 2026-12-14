# RUSH Phase 1 — Feature Status

## Completed in Source Code
- **Main Navigation & Drawer**: Home, All Decks, Major Decks / Categories, Favorites, Recently Studied, Learning History, Import, Settings, plus Global Search button in the TopAppBar.
- **Local Room SQLite Storage**: Independent decks, categories, flashcards, favorites, review history, and settings.
- **`.apkj` Backup & Restore**: Full export, single-deck export, archive inspection, selective deck restore, SHA-256 integrity check, and duplicate prevention.
- **Quizlet Importer**: URL validation, `__NEXT_DATA__` & HTML parsing, explicit HTTP 403/anti-bot error handling, and manual text/CSV copy-paste fallback.
- **Anki-Inspired Organizer**: Category grouping, favorite pinning, and Difficult-first study queue (`StudyEventHook` ready for Phase 2, zero dragon/RPG features).
- **Flashcard Reviewer**: Flip card, Known / Difficult / Skip actions, card favorite toggle, and persistent review history.
- **Unit Tests**: `ApkjBackupManagerTest`, `QuizletImporterTest`, and `DeckOrganizerTest`.
- **App Icon**: Converted user-supplied RUSH icon into `mipmap-mdpi` through `mipmap-xxxhdpi` + `ic_rush_logo.png`.

## Pending / Needs Local Android SDK or User References
- **Compiled `.apk` Binary**: Not compiled in the offline sandbox (requires Android SDK 35 & Gradle dependency download via Android Studio or the included GitHub Actions workflow).
- **Anki Add-on Specifics & Search Button Placement**: Implemented with standard Material 3 TopAppBar search and clean organizer defaults; can be tailored once you share your Anki add-on code and search UI reference.
