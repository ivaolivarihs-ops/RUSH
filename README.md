# RUSH Changes-Only Package Notes

This package contains **only** the modified and newly added files from the RUSH Flashcards & Deck Notes web application update, preserving original project paths so it can be extracted directly into the repository root.

## Contents

### Modified Files (5)
- `package.json` — Added `jszip` (`^3.10.2`).
- `bun.lock` — Updated lockfile for `jszip`.
- `index.html` — Synced title, meta/OpenGraph tags, and fonts.
- `src/index.css` — RUSH semantic theme tokens and surface/scrollbar styling.
- `src/App.tsx` — Responsive app shell, persistence bootstrap, routing, and state handlers.

### Newly Added Files (19)
- `CHANGELOG.md`
- `README.md`
- `src/types/rush.ts`
- `src/data/themes.ts`
- `src/data/seedData.ts`
- `src/utils/sha256.ts`
- `src/utils/noteCodec.ts`
- `src/utils/rushfileEngine.ts`
- `src/utils/rushfileEngine.test.ts`
- `src/utils/storage.ts`
- `src/components/RushSurface.tsx`
- `src/components/DraggableFastScrollbar.tsx`
- `src/components/DocumentViewerModal.tsx`
- `src/components/NoteEditorView.tsx`
- `src/components/DeckNotesView.tsx`
- `src/components/ExportImportViews.tsx`
- `src/components/DeckDetailView.tsx`
- `src/components/ReviewerView.tsx`
- `src/components/SecondaryViews.tsx`

### Deleted Files (0)
- None.

### Excluded (Unchanged or Generated)
Unchanged template/reference files (`.env.example`, `.gitignore`, `metadata.json`, `tsconfig.json`, `vite.config.ts`, `src/main.tsx`, `public/assets/aistudio/*`) and generated directories (`node_modules/`, `dist/`, `.playwright-cli/`, `.aistudio/`) are excluded.

## `.rushfile` Format Overview (v1)
- Archive type: ZIP (`.rushfile`)
- Format ID: `RUSH_FULL_ARCHIVE` (`formatVersion: 1`, `minReaderVersion: 1`)
- Entries:
  - `manifest.json` — Version metadata, counts, card-type breakdown, payload SHA-256, and attachment manifest (paths, MIME types, sizes, SHA-256 digests).
  - `payload.json` — Categories, decks, cards (`BASIC` / `CLOZE` / `MULTIPLE_CHOICE`), card images, optional review history, and rich Deck Notes JSON.
  - `media/note_attachments/*` and `media/card_images/*` — Original binary PDF/DOC/DOCX files and images (deduplicated by `fileName`).
  - `rush_apkg_icon.webp` — Export icon entry when available.

## Verification & Build
After extracting into the repository root:

```bash
npm install
npx tsx --test src/utils/rushfileEngine.test.ts
npm run lint
npm run build
```

> **Note on Gradle / Native Android Build:** This deliverable targets the React/TypeScript/Vite web repository present at the workspace root. The original Android Kotlin/Compose files under `public/assets/aistudio/` are flattened reference snapshots and this container does not include Java/Gradle, so no Gradle build task could be executed here and no Kotlin files were modified or packaged.
