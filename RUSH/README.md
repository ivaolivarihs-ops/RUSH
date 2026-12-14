# RUSH — Offline-First Android Flashcard & Study App

RUSH is a native Android application (Kotlin, Jetpack Compose, Material 3, Room SQLite) inspired by Quizlet and AnkiDroid. It prioritizes independent decks, persistent learning history, portable `.apkj` backups, and full offline functionality without mandatory cloud accounts.

## Key Features (Phase 1)
- **Independent Decks & Room SQLite Storage**: Every deck has a unique UUID; editing or deleting one deck never affects unrelated decks.
- **Quizlet URL Import + Text Fallback**: Imports public Quizlet study sets into new independent decks, with explicit handling for HTTP 403/anti-bot restrictions and a manual copy-paste fallback.
- **Portable `.apkj` Backup & Restore**: ZIP-based RUSH archive containing `manifest.json` (with SHA-256 checksum) and `payload.json` preserving decks, cards, favorites, categories, review history, and settings—supporting full or selective deck export/import with duplicate prevention.
- **Anki-Inspired Deck Organizer**: Major Categories, favorite pinning, and smart study queue ordering (`DIFFICULT` → `LEARNING` → `NEW` → `KNOWN`) with zero dragon/RPG mechanics.
- **Global Search**: Searches across deck titles, categories, card questions, card answers, and favorites.
- **Light & Dark Material 3 UI**: Styled with RUSH's midnight-purple and electric-violet palette, plus a full Navigation Drawer (Home, All Decks, Major Decks / Categories, Favorites, Recently Studied, Learning History, Import, Settings).

## Documentation
- [Architecture](ARCHITECTURE.md)
- [Build Instructions (APK & GitHub Actions)](BUILD_INSTRUCTIONS.md)
- [Feature Status (Completed vs. Phase 2)](FEATURE_STATUS.md)
