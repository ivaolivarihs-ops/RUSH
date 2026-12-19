import test from 'node:test';
import assert from 'node:assert/strict';
import JSZip from 'jszip';
import type { RushCollection, DeckNoteEntity } from '../types/rush';
import {
  buildPlainTextPreview,
  computeNoteContentHash,
  createNoteBlock,
  encodeNoteDocument,
  extractLegacyDocBlocks,
  getDirectDocumentBlock,
  parseClozeSegments,
  parseDocxArrayBufferToBlocks,
  resolveEffectiveCardType,
  resolveMcqMetadata,
  sanitizeNoteDocument,
} from './noteCodec';
import {
  RUSHFILE_CURRENT_VERSION,
  RUSHFILE_FORMAT_ID,
  RUSHFILE_MANIFEST_ENTRY,
  RUSHFILE_PAYLOAD_ENTRY,
  RushFileError,
  applyImportPayloadToCollection,
  buildApkgArchive,
  buildRushFileArchive,
  buildTextExport,
  inspectApkgArchive,
  inspectRushFileArchive,
  type BinaryAttachmentRecord,
} from './rushfileEngine';

function createTestCollection(): {
  collection: RushCollection;
  attachments: Map<string, BinaryAttachmentRecord>;
} {
  const now = 1700000000000;
  const pdfBytes = new TextEncoder().encode('%PDF-1.4\n1 0 obj << /Type /Catalog >> endobj\n%%EOF');
  const imgBytes = new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13]);

  const attachments = new Map<string, BinaryAttachmentRecord>([
    [
      'lecture1.pdf',
      {
        fileName: 'lecture1.pdf',
        displayName: 'Cardiac Cycle Lecture.pdf',
        mimeType: 'application/pdf',
        bytes: pdfBytes,
      },
    ],
    [
      'heart_diagram.png',
      {
        fileName: 'heart_diagram.png',
        displayName: 'heart_diagram.png',
        mimeType: 'image/png',
        bytes: imgBytes,
      },
    ],
  ]);

  const docNoteContent = encodeNoteDocument({
    version: 1,
    blocks: [
      createNoteBlock({
        id: 'doc-blk-1',
        type: 'DOCUMENT',
        text: 'PDF document preserved',
        attachmentFileName: 'lecture1.pdf',
        attachmentDisplayName: 'Cardiac Cycle Lecture.pdf',
        attachmentMimeType: 'application/pdf',
        attachmentSizeBytes: pdfBytes.byteLength,
      }),
    ],
  });

  const richNoteContent = encodeNoteDocument({
    version: 1,
    blocks: [
      createNoteBlock({ id: 'b1', type: 'HEADING', headingLevel: 1, text: 'Cardiac Physiology' }),
      createNoteBlock({ id: 'b2', type: 'PARAGRAPH', text: '**Preload** determines end-diastolic volume.' }),
      createNoteBlock({
        id: 'b3',
        type: 'TABLE',
        tableRows: [
          ['Phase', 'Valves'],
          ['Systole', 'AV closed, Semilunar open'],
        ],
      }),
      createNoteBlock({
        id: 'b4',
        type: 'IMAGE',
        text: 'Cross-section diagram',
        attachmentFileName: 'heart_diagram.png',
        attachmentDisplayName: 'heart_diagram.png',
        attachmentMimeType: 'image/png',
        attachmentSizeBytes: imgBytes.byteLength,
      }),
    ],
  });

  const collection: RushCollection = {
    categories: [
      {
        id: 'cat-med',
        name: 'Medicine',
        parentCategoryId: null,
        description: 'Medical subjects',
        colorHex: '#A53860',
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'cat-cardio',
        name: 'Cardiology',
        parentCategoryId: 'cat-med',
        description: 'Heart and circulation',
        colorHex: '#DA627D',
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
    decks: [
      {
        id: 'deck-1',
        title: 'Cardiology Essentials',
        description: 'Core physiology',
        categoryId: 'cat-cardio',
        parentDeckId: null,
        isMainDeck: true,
        coverIcon: 'heart',
        sourceType: 'LOCAL',
        sourceUrl: null,
        isPinned: true,
        isFavorite: true,
        isArchived: false,
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        lastStudiedAt: now,
        deletedAt: null,
      },
    ],
    cards: [
      {
        id: 'card-basic',
        deckId: 'deck-1',
        front: 'What is normal resting HR?',
        back: '60-100 bpm',
        notes: 'Adult baseline',
        categoryId: 'cat-cardio',
        cardType: 'BASIC',
        typeMetadataJson: null,
        isFavorite: false,
        cramDifficulty: 'EASY',
        cramReviewCount: 2,
        lastCramStudiedAt: now,
        status: 'REVIEW',
        difficulty: 4.2,
        stability: 12.5,
        intervalDays: 10,
        previousIntervalDays: 4,
        learningStepIndex: 0,
        reviewCount: 5,
        correctCount: 5,
        lapses: 0,
        lastReviewedAt: now,
        dueAt: now + 86400000,
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'card-cloze',
        deckId: 'deck-1',
        front: 'The {{c1::SA node::pacemaker}} sets normal sinus rhythm.',
        back: 'Located in right atrium',
        notes: '',
        categoryId: 'cat-cardio',
        cardType: 'CLOZE',
        typeMetadataJson: null,
        isFavorite: true,
        cramDifficulty: 'MODERATE',
        cramReviewCount: 1,
        lastCramStudiedAt: now,
        status: 'NEW',
        difficulty: 5.0,
        stability: 0,
        intervalDays: 0,
        previousIntervalDays: 0,
        learningStepIndex: 0,
        reviewCount: 0,
        correctCount: 0,
        lapses: 0,
        lastReviewedAt: null,
        dueAt: null,
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'card-mcq',
        deckId: 'deck-1',
        front: 'Which valve lies between the LA and LV?',
        back: 'B. Mitral valve',
        notes: 'Also known as bicuspid valve',
        categoryId: 'cat-cardio',
        cardType: 'MULTIPLE_CHOICE',
        typeMetadataJson: JSON.stringify({
          manualOverride: true,
          mcq: {
            question: 'Which valve lies between the LA and LV?',
            choices: [
              { label: 'A', text: 'Tricuspid' },
              { label: 'B', text: 'Mitral' },
              { label: 'C', text: 'Aortic' },
              { label: 'D', text: 'Pulmonic' },
            ],
            correctLabel: 'B',
            rationale: 'The mitral (bicuspid) valve guards the left AV orifice.',
          },
        }),
        isFavorite: false,
        cramDifficulty: 'DIFFICULT',
        cramReviewCount: 3,
        lastCramStudiedAt: now,
        status: 'LEARNING',
        difficulty: 6.1,
        stability: 1.5,
        intervalDays: 1,
        previousIntervalDays: 0,
        learningStepIndex: 1,
        reviewCount: 2,
        correctCount: 1,
        lapses: 1,
        lastReviewedAt: now,
        dueAt: now + 3600000,
        sortOrder: 2,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
    cardImages: [
      {
        id: 'ci-1',
        cardId: 'card-basic',
        side: 'BACK',
        fileName: 'heart_diagram.png',
        mimeType: 'image/png',
        sizeBytes: imgBytes.byteLength,
        sha256: '',
        sortOrder: 0,
        createdAt: now,
      },
    ],
    reviewHistory: [
      {
        id: 'rh-1',
        cardId: 'card-basic',
        deckId: 'deck-1',
        rating: 'GOOD',
        previousIntervalDays: 4,
        newIntervalDays: 10,
        dueAt: now + 86400000,
        difficultyAfter: 4.2,
        stabilityAfter: 12.5,
        reviewedAt: now,
        sessionId: 'sess-1',
        durationMs: 3200,
        deletedAt: null,
      },
    ],
    deckNotes: [
      {
        id: 'note-doc',
        deckId: 'deck-1',
        title: 'Cardiac Cycle Lecture',
        contentJson: docNoteContent,
        plainTextPreview: 'Cardiac Cycle Lecture.pdf',
        contentHash: '',
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'note-rich',
        deckId: 'deck-1',
        title: 'Cardiac Physiology Notes',
        contentJson: richNoteContent,
        plainTextPreview: 'Cardiac Physiology',
        contentHash: '',
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
    settings: {
      themeKey: 'soft_apricot',
      timerEnabled: false,
      timerSeconds: 30,
      lastDiagnosticAt: null,
    },
  };

  return { collection, attachments };
}

test('getDirectDocumentBlock identifies uploaded PDF/DOC/DOCX notes for single-tap open', () => {
  const { collection } = createTestCollection();
  const docNote = collection.deckNotes[0];
  const richNote = collection.deckNotes[1];

  const direct = getDirectDocumentBlock(docNote);
  assert.ok(direct);
  assert.equal(direct.attachmentDisplayName, 'Cardiac Cycle Lecture.pdf');

  // Rich note with headings, tables, images opens in Note Editor instead
  assert.equal(getDirectDocumentBlock(richNote), null);

  // DOCX single-file note also qualifies for direct single-tap open
  const docxNote: DeckNoteEntity = {
    ...docNote,
    id: 'note-docx',
    contentJson: encodeNoteDocument({
      version: 1,
      blocks: [
        createNoteBlock({
          type: 'DOCUMENT',
          attachmentFileName: 'syllabus.docx',
          attachmentDisplayName: 'Course Syllabus.docx',
          attachmentMimeType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        }),
      ],
    }),
  };
  assert.ok(getDirectDocumentBlock(docxNote));
});

test('noteCodec sanitizes duplicate block IDs, clamps widths, and computes stable SHA-256 hash', async () => {
  const doc = sanitizeNoteDocument({
    version: 1,
    blocks: [
      createNoteBlock({ id: 'dup', type: 'HEADING', headingLevel: 9, text: 'Title', displayWidthFraction: 99 }),
      createNoteBlock({ id: 'dup', type: 'TABLE', tableRows: [['A', 'B'], ['only-one']] }),
    ],
  });
  assert.notEqual(doc.blocks[0].id, doc.blocks[1].id);
  assert.equal(doc.blocks[0].headingLevel, 3);
  assert.equal(doc.blocks[0].displayWidthFraction, 1);
  assert.equal(doc.blocks[1].tableRows[1].length, 2);

  const h1 = await computeNoteContentHash('My Note', doc);
  const h2 = await computeNoteContentHash('  my note ', doc);
  assert.equal(h1, h2);
  assert.equal(h1.length, 64);

  const preview = buildPlainTextPreview(doc);
  assert.ok(preview.includes('Title'));
  assert.ok(preview.includes('A | B'));
});

test('parseDocxArrayBufferToBlocks extracts headings, bold runs, lists, and tables', async () => {
  const zip = new JSZip();
  zip.file(
    'word/document.xml',
    `<?xml version="1.0" encoding="UTF-8"?>
    <w:document><w:body>
      <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Neuro Anatomy</w:t></w:r></w:p>
      <w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Cerebellum</w:t></w:r><w:r><w:t> coordinates balance.</w:t></w:r></w:p>
      <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>Pons</w:t></w:r></w:p>
      <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Lobe</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Function</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
    </w:body></w:document>`,
  );
  const bytes = await zip.generateAsync({ type: 'uint8array' });
  const blocks = await parseDocxArrayBufferToBlocks(bytes);
  assert.equal(blocks[0].type, 'HEADING');
  assert.equal(blocks[0].text, 'Neuro Anatomy');
  assert.equal(blocks[1].type, 'PARAGRAPH');
  assert.ok(blocks[1].text.includes('**Cerebellum**'));
  assert.equal(blocks[2].type, 'BULLET_LIST');
  assert.equal(blocks[3].type, 'TABLE');
  assert.deepEqual(blocks[3].tableRows[0], ['Lobe', 'Function']);
});

test('extractLegacyDocBlocks extracts readable text from binary DOC payload', () => {
  const sample = new TextEncoder().encode('\x00\x01Pharmacology Review\x00\x02Beta blockers lower heart rate.\x00\xff');
  const blocks = extractLegacyDocBlocks(sample);
  assert.ok(blocks.length >= 2);
  assert.ok(blocks[0].text.includes('Pharmacology Review'));
});

test('Cloze parser and card type resolver handle BASIC, CLOZE, MCQ, and manualOverride', () => {
  const { collection } = createTestCollection();
  assert.equal(resolveEffectiveCardType(collection.cards[0]), 'BASIC');
  assert.equal(resolveEffectiveCardType(collection.cards[1]), 'CLOZE');
  assert.equal(resolveEffectiveCardType(collection.cards[2]), 'MULTIPLE_CHOICE');

  const mcq = resolveMcqMetadata(collection.cards[2]);
  assert.ok(mcq);
  assert.equal(mcq.correctLabel, 'B');
  assert.equal(mcq.choices.length, 4);

  // Manual override prevents auto-MCQ rendering
  const overridden = {
    ...collection.cards[2],
    cardType: 'BASIC' as const,
    typeMetadataJson: JSON.stringify({ manualOverride: true }),
  };
  assert.equal(resolveEffectiveCardType(overridden), 'BASIC');

  const segs = parseClozeSegments('The {{c1::SA node::pacemaker}} fires first.');
  assert.equal(segs.length, 3);
  assert.equal(segs[1].isCloze, true);
  assert.equal(segs[1].text, 'SA node');
  assert.equal(segs[1].hint, 'pacemaker');
});

test('.rushfile round-trip preserves all RUSH data, card types, categories, notes, and binary attachments', async () => {
  const { collection, attachments } = createTestCollection();

  const { blobBytes, manifest } = await buildRushFileArchive({
    collection,
    deckIds: null,
    includeProgress: true,
    readAttachment: async (name) => attachments.get(name) ?? null,
    iconBytes: new Uint8Array([1, 2, 3, 4]),
  });

  assert.equal(manifest.format, RUSHFILE_FORMAT_ID);
  assert.equal(manifest.formatVersion, RUSHFILE_CURRENT_VERSION);
  assert.equal(manifest.deckCount, 1);
  assert.equal(manifest.cardCount, 3);
  assert.deepEqual(manifest.cardTypeBreakdown, { basic: 1, cloze: 1, multipleChoice: 1 });
  assert.equal(manifest.categoryCount, 2);
  assert.equal(manifest.noteCount, 2);
  assert.equal(manifest.attachmentCount, 2);

  const inspected = await inspectRushFileArchive(blobBytes);
  assert.equal(inspected.payload.decks.length, 1);
  assert.equal(inspected.payload.cards.length, 3);
  assert.equal(inspected.payload.cards[2].cardType, 'MULTIPLE_CHOICE');
  assert.ok(inspected.payload.cards[2].typeMetadataJson?.includes('Mitral'));
  assert.equal(inspected.payload.categories.length, 2);
  assert.equal(inspected.payload.categories[1].parentCategoryId, 'cat-med');
  assert.equal(inspected.payload.deckNotes.length, 2);
  assert.equal(inspected.attachments.size, 2);
  assert.deepEqual(inspected.attachments.get('lecture1.pdf')?.bytes, attachments.get('lecture1.pdf')?.bytes);

  // Restore into an empty collection
  const emptyCollection: RushCollection = {
    categories: [],
    decks: [],
    cards: [],
    cardImages: [],
    reviewHistory: [],
    deckNotes: [],
    settings: collection.settings,
  };
  const { nextCollection, summary } = await applyImportPayloadToCollection({
    existing: emptyCollection,
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: inspected.attachments.size,
  });

  assert.equal(summary.decksAdded, 1);
  assert.equal(summary.cardsAdded, 3);
  assert.equal(summary.categoriesAdded, 2);
  assert.equal(summary.notesAdded, 2);
  assert.equal(summary.historyRestored, 1);
  assert.equal(nextCollection.cards.find((c) => c.id === 'card-mcq')?.cardType, 'MULTIPLE_CHOICE');
});

test('.rushfile validator rejects corrupted, wrong-format, incompatible version, and tampered archives', async () => {
  // 1. Corrupted bytes
  await assert.rejects(
    () => inspectRushFileArchive(new Uint8Array([0, 1, 2, 3, 4])),
    (err: unknown) => err instanceof RushFileError && err.code === 'CORRUPTED_ARCHIVE',
  );

  // 2. Missing manifest
  const noManifestZip = new JSZip();
  noManifestZip.file('other.txt', 'hello');
  const noManifestBytes = await noManifestZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(noManifestBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'MISSING_MANIFEST',
  );

  // 3. Incompatible future version
  const { collection, attachments } = createTestCollection();
  const { blobBytes } = await buildRushFileArchive({
    collection,
    deckIds: null,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });
  const futureZip = await JSZip.loadAsync(blobBytes);
  const manifestObj = JSON.parse(await futureZip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  manifestObj.formatVersion = 99;
  futureZip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(manifestObj));
  const futureBytes = await futureZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(futureBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'INCOMPATIBLE_VERSION',
  );

  // 4. Tampered payload (SHA-256 mismatch)
  const tamperZip = await JSZip.loadAsync(blobBytes);
  const payloadText = await tamperZip.file(RUSHFILE_PAYLOAD_ENTRY)!.async('text');
  tamperZip.file(RUSHFILE_PAYLOAD_ENTRY, payloadText.replace('Cardiology Essentials', 'TAMPERED'));
  const tamperBytes = await tamperZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(tamperBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'CHECKSUM_MISMATCH',
  );

  // 5. Wrong format ID
  const wrongFmtZip = await JSZip.loadAsync(blobBytes);
  const m2 = JSON.parse(await wrongFmtZip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  m2.format = 'OTHER_APP_BACKUP';
  wrongFmtZip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(m2));
  const wrongFmtBytes = await wrongFmtZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(wrongFmtBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'UNSUPPORTED_FORMAT',
  );
});

test('.apkg compatibility export and import preserves cards, categories, notes, and text exports', async () => {
  const { collection, attachments } = createTestCollection();
  const { blobBytes } = await buildApkgArchive({
    collection,
    deckIds: null,
    includeProgress: false,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });

  const inspected = await inspectApkgArchive(blobBytes);
  assert.equal(inspected.format, 'APKG');
  assert.equal(inspected.hasCategorizationMetadata, true);
  assert.equal(inspected.hasNotesMetadata, true);
  assert.equal(inspected.hasProgress, false);
  assert.equal(inspected.deckCount, 1);
  assert.equal(inspected.cardCount, 3);
  assert.equal(inspected.payload.cards[0].reviewCount, 0);
  assert.equal(inspected.noteCount, 2);

  // Duplicate skip strategy prevents duplicate decks/cards/notes
  const { summary } = await applyImportPayloadToCollection({
    existing: collection,
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  assert.equal(summary.decksSkipped, 1);
  assert.equal(summary.cardsSkipped, 3);
  assert.equal(summary.notesSkipped, 2);

  // Text exports work
  const csv = buildTextExport('CSV', collection.decks, collection.cards);
  assert.ok(csv.content.startsWith('Front,Back,Notes,CardType,Deck'));
  assert.ok(csv.content.includes('MULTIPLE_CHOICE'));
});
