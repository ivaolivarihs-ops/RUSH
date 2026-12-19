# Changelog

All notable changes in this changes-only update to the RUSH Flashcards web application are documented below.

## Added

### Draggable Fast Scrollbar
- Added `src/components/DraggableFastScrollbar.tsx` for minimal, right-edge fast navigation across Deck Notes lists, rich note reading/editing views, and the direct document viewer.
- Supports pointer-captured thumb dragging, click-to-jump on the rail, keyboard navigation, and a floating active-section/percentage tooltip while scrolling.
- Restricts `touch-action: none` and `user-select: none` to the scrollbar rail so text selection, editing, tables, and images inside notes remain unaffected.

### Direct Single-Tap Document Opening
- Added `src/components/DocumentViewerModal.tsx` so tapping any uploaded PDF, DOC, or DOCX card (or anywhere on its card body) opens the document immediately inside RUSH without an intermediate preview screen.
- Preserved isolated overflow menu actions (`Add / Edit Study Notes`, `Download Original`, `Rename`, `Delete`) with `role="menu"`/`role="menuitem"`, `stopPropagation()`, and `Escape` dismissal so management controls never trigger accidental document opens.
- Added `extractPdfTextBlocks` in `src/utils/noteCodec.ts` as a lightweight fallback text reader when `navigator.pdfViewerEnabled` is `false` (for example, Android WebView or headless browsers without an inline PDF plugin), preventing unwanted automatic downloads while keeping the original PDF binary intact.

### Full-Fidelity `.rushfile` Format & Maintained `.apkg` Compatibility
- Added `src/utils/rushfileEngine.ts` implementing the versioned `.rushfile` ZIP archive format (`RUSH_FULL_ARCHIVE`, `formatVersion: 1`, `minReaderVersion: 1`) preserving decks, cards (`BASIC`, `CLOZE`, `MULTIPLE_CHOICE`, and `manualOverride`), categories, FSRS scheduling and review history, rich notes, original PDF/DOC/DOCX attachments, card images, and SHA-256 checksums.
- Deduplicates shared attachment entries by `fileName` inside `.rushfile` archives to reduce memory and storage overhead on lower-RAM devices.
- Added structured validation and error handling (`RushFileError`) for corrupted archives, missing/invalid manifests, unsupported formats, incompatible versions, missing/invalid payloads, SHA-256 checksum mismatches, and missing attachments.
- Retained `.apkg` export and import compatibility alongside `.rushfile` (plus CSV, TSV, TXT, and JSON text exports), using the existing RUSH export icon (`rush_apkg_icon.webp`) for both `.rushfile` and `.apkg` formats.
- Added `src/utils/rushfileEngine.test.ts` with 8 unit tests covering direct document detection, note sanitization/hashing, DOCX XML parsing, legacy DOC extraction, Cloze/MCQ resolution, `.rushfile` round-trips, validation rejection paths, and `.apkg`/text export compatibility.

### Supporting Web App Modules
- Added `src/types/rush.ts`, `src/data/themes.ts`, `src/data/seedData.ts`, `src/utils/sha256.ts`, `src/utils/storage.ts` (IndexedDB binary storage with bounded LRU object URL cache of 24 entries), and modular UI views under `src/components/`: `RushSurface.tsx`, `DeckNotesView.tsx`, `NoteEditorView.tsx`, `ExportImportViews.tsx`, `DeckDetailView.tsx`, `ReviewerView.tsx`, and `SecondaryViews.tsx`.

## Changed
- Updated `package.json` and `bun.lock` to add `jszip` (`^3.10.2`) for client-side `.rushfile`, `.apkg`, and `.docx` ZIP handling.
- Updated `index.html` title and metadata tags for RUSH Flashcards & Deck Notes and loaded `Plus Jakarta Sans` and `JetBrains Mono`.
- Updated `src/index.css` with Tailwind CSS v4 imports, RUSH theme semantic variables, surface classes, and minimal scrollbar rules.
- Updated `src/App.tsx` with the complete responsive RUSH workspace shell (desktop sidebar, mobile bottom navigation, CRUD handlers, routing, and notifications).
- Consolidated Deck Detail's header to show a single labeled `Deck Notes (N)` action button.
- Stripped redundant leading titles from note preview snippets in Deck Notes cards.
- Tightened the mobile Home header so the `+ New` button aligns beside the RUSH title row.

## Deleted
- None.

## Notes on Original Android/Kotlin Files
- The original Android Kotlin/Compose files stored as flattened reference assets under `public/assets/aistudio/` were left unmodified because this environment runs Node.js/Vite without a JDK or Gradle installation.
