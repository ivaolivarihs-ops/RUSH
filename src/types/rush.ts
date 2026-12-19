export type RushThemeKey =
  | 'soft_apricot'
  | 'light_glossy_pink'
  | 'platinum_slate'
  | 'deep_burgundy'
  | 'muted_violet'
  | 'dark_amethyst'
  | 'dark_glassy_gloss';

export type CardType = 'BASIC' | 'CLOZE' | 'MULTIPLE_CHOICE';
export type StudyCardFilter = 'FLASHCARDS' | 'MCQ';
export type CardStatus = 'NEW' | 'LEARNING' | 'REVIEW' | 'RELEARNING';
export type CramDifficulty = 'NONE' | 'EASY' | 'MODERATE' | 'DIFFICULT';
export type ReviewRating = 'AGAIN' | 'HARD' | 'GOOD' | 'EASY';
export type DeckSourceType = 'LOCAL' | 'QUIZLET' | 'BACKUP';

export type NoteBlockType =
  | 'HEADING'
  | 'PARAGRAPH'
  | 'BULLET_LIST'
  | 'NUMBERED_LIST'
  | 'BLOCKQUOTE'
  | 'CODE_BLOCK'
  | 'DIVIDER'
  | 'TABLE'
  | 'IMAGE'
  | 'DOCUMENT';

export type NoteTextAlign = 'LEFT' | 'CENTER' | 'RIGHT';

export interface McqChoice {
  label: string;
  text: string;
}

export interface CardTypeMetadata {
  manualOverride?: boolean;
  mcq?: {
    question?: string;
    choices: McqChoice[];
    correctLabel: string;
    rationale?: string;
  };
}

export interface CategoryEntity {
  id: string;
  name: string;
  parentCategoryId: string | null;
  description: string;
  colorHex: string;
  sortOrder: number;
  createdAt: number;
  updatedAt: number;
  deletedAt: number | null;
}

export interface DeckEntity {
  id: string;
  title: string;
  description: string;
  categoryId: string | null;
  parentDeckId: string | null;
  isMainDeck: boolean;
  coverIcon: string;
  sourceType: DeckSourceType;
  sourceUrl: string | null;
  isPinned: boolean;
  isFavorite: boolean;
  isArchived: boolean;
  sortOrder: number;
  createdAt: number;
  updatedAt: number;
  lastStudiedAt: number | null;
  deletedAt: number | null;
}

export interface CardEntity {
  id: string;
  deckId: string;
  front: string;
  back: string;
  notes: string;
  categoryId: string | null;
  cardType: CardType;
  typeMetadataJson: string | null;
  isFavorite: boolean;
  cramDifficulty: CramDifficulty;
  cramReviewCount: number;
  lastCramStudiedAt: number | null;
  status: CardStatus;
  difficulty: number;
  stability: number;
  intervalDays: number;
  previousIntervalDays: number;
  learningStepIndex: number;
  reviewCount: number;
  correctCount: number;
  lapses: number;
  lastReviewedAt: number | null;
  dueAt: number | null;
  sortOrder: number;
  createdAt: number;
  updatedAt: number;
  deletedAt: number | null;
}

export interface CardImageEntity {
  id: string;
  cardId: string;
  side: 'FRONT' | 'BACK';
  fileName: string;
  mimeType: string;
  sizeBytes: number;
  sha256: string;
  sortOrder: number;
  createdAt: number;
}

export interface ReviewHistoryEntity {
  id: string;
  cardId: string;
  deckId: string;
  rating: ReviewRating;
  previousIntervalDays: number;
  newIntervalDays: number;
  dueAt: number | null;
  difficultyAfter: number;
  stabilityAfter: number;
  reviewedAt: number;
  sessionId: string;
  durationMs: number;
  deletedAt: number | null;
}

export interface NoteBlock {
  id: string;
  type: NoteBlockType;
  text: string;
  headingLevel: number;
  align: NoteTextAlign;
  tableRows: string[][];
  tableColumnWidthsDp: number[];
  displayWidthFraction: number;
  attachmentFileName?: string | null;
  attachmentDisplayName?: string | null;
  attachmentMimeType?: string | null;
  attachmentSizeBytes: number;
  attachmentSha256?: string | null;
  imageWidth: number;
  imageHeight: number;
}

export interface NoteRichDocument {
  version: number;
  blocks: NoteBlock[];
}

export interface DeckNoteEntity {
  id: string;
  deckId: string;
  title: string;
  contentJson: string;
  plainTextPreview: string;
  contentHash: string;
  sortOrder: number;
  createdAt: number;
  updatedAt: number;
  deletedAt: number | null;
}

export interface StoredAttachmentMeta {
  fileName: string;
  displayName: string;
  mimeType: string;
  sizeBytes: number;
  sha256: string;
  createdAt: number;
}

export interface AppSettings {
  themeKey: RushThemeKey;
  timerEnabled: boolean;
  timerSeconds: number;
  lastDiagnosticAt: number | null;
}

export interface RushCollection {
  categories: CategoryEntity[];
  decks: DeckEntity[];
  cards: CardEntity[];
  cardImages: CardImageEntity[];
  reviewHistory: ReviewHistoryEntity[];
  deckNotes: DeckNoteEntity[];
  settings: AppSettings;
}

export type ExportFormat = 'RUSHFILE' | 'APKG' | 'CSV' | 'TSV' | 'TXT' | 'JSON';

export type Route =
  | { name: 'home' }
  | { name: 'all_decks' }
  | { name: 'deck'; deckId: string }
  | { name: 'notes'; deckId: string }
  | { name: 'review'; deckId: string; mode: 'RECALL' | 'CRAM'; filter: StudyCardFilter; cramFilter?: CramDifficulty }
  | { name: 'categories' }
  | { name: 'search' }
  | { name: 'export'; preselectedDeckId?: string }
  | { name: 'import' }
  | { name: 'settings' };
