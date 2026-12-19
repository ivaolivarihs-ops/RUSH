import JSZip from 'jszip';
import type {
  CardEntity,
  CardType,
  CardTypeMetadata,
  DeckNoteEntity,
  McqChoice,
  NoteBlock,
  NoteBlockType,
  NoteRichDocument,
  NoteTextAlign,
} from '../types/rush';
import { createUuid, sha256Hex, syncFingerprint } from './sha256';

export function createNoteBlock(partial: Partial<NoteBlock> = {}): NoteBlock {
  return {
    id: partial.id || createUuid(),
    type: partial.type ?? 'PARAGRAPH',
    text: partial.text ?? '',
    headingLevel: Math.min(3, Math.max(1, partial.headingLevel ?? 1)),
    align: partial.align ?? 'LEFT',
    tableRows: partial.tableRows ?? [],
    tableColumnWidthsDp: partial.tableColumnWidthsDp ?? [],
    displayWidthFraction:
      typeof partial.displayWidthFraction === 'number' && Number.isFinite(partial.displayWidthFraction)
        ? Math.min(1, Math.max(0.28, partial.displayWidthFraction))
        : 1.0,
    attachmentFileName: partial.attachmentFileName ?? null,
    attachmentDisplayName: partial.attachmentDisplayName ?? null,
    attachmentMimeType: partial.attachmentMimeType ?? null,
    attachmentSizeBytes: Math.max(0, partial.attachmentSizeBytes ?? 0),
    attachmentSha256: partial.attachmentSha256 ?? null,
    imageWidth: Math.max(0, partial.imageWidth ?? 0),
    imageHeight: Math.max(0, partial.imageHeight ?? 0),
  };
}

export function emptyNoteDocument(): NoteRichDocument {
  return {
    version: 1,
    blocks: [createNoteBlock({ type: 'PARAGRAPH', text: '' })],
  };
}

export function sanitizeNoteDocument(doc: NoteRichDocument): NoteRichDocument {
  if (!doc || !Array.isArray(doc.blocks) || doc.blocks.length === 0) {
    return emptyNoteDocument();
  }
  const seen = new Set<string>();
  const sanitized: NoteBlock[] = doc.blocks.map((raw) => {
    const trimmed = (raw.id ?? '').trim();
    let id = trimmed;
    if (!id || seen.has(id)) {
      id = createUuid();
      while (seen.has(id)) id = createUuid();
    }
    seen.add(id);

    let tableRows = Array.isArray(raw.tableRows) ? raw.tableRows : [];
    if (raw.type === 'TABLE') {
      if (tableRows.length === 0) {
        tableRows = [
          ['Column 1', 'Column 2'],
          ['', ''],
        ];
      } else {
        const colCount = Math.max(1, ...tableRows.map((r) => (Array.isArray(r) ? r.length : 0)));
        tableRows = tableRows.map((row) => {
          const safe = Array.isArray(row) ? row.map((c) => String(c ?? '')) : [];
          if (safe.length < colCount) {
            return [...safe, ...Array(colCount - safe.length).fill('')];
          }
          return safe.slice(0, colCount);
        });
      }
    }

    const colWidths = Array.isArray(raw.tableColumnWidthsDp)
      ? raw.tableColumnWidthsDp.map((w) =>
          typeof w === 'number' && Number.isFinite(w) && w > 0 ? Math.min(360, Math.max(68, w)) : 132,
        )
      : [];

    const align: NoteTextAlign =
      raw.align === 'CENTER' || raw.align === 'RIGHT' ? raw.align : 'LEFT';

    const type: NoteBlockType = [
      'HEADING',
      'PARAGRAPH',
      'BULLET_LIST',
      'NUMBERED_LIST',
      'BLOCKQUOTE',
      'CODE_BLOCK',
      'DIVIDER',
      'TABLE',
      'IMAGE',
      'DOCUMENT',
    ].includes(raw.type)
      ? raw.type
      : 'PARAGRAPH';

    return createNoteBlock({
      ...raw,
      id,
      type,
      align,
      tableRows,
      tableColumnWidthsDp: colWidths,
    });
  });

  return {
    version: Math.max(1, doc.version || 1),
    blocks: sanitized,
  };
}

export function decodeNoteDocument(rawJson: string | null | undefined): NoteRichDocument {
  if (!rawJson || !rawJson.trim()) return emptyNoteDocument();
  try {
    const parsed = JSON.parse(rawJson) as NoteRichDocument;
    if (parsed && Array.isArray(parsed.blocks)) {
      return sanitizeNoteDocument(parsed);
    }
  } catch {
    // Fall through to plain text wrapper
  }
  return {
    version: 1,
    blocks: [createNoteBlock({ type: 'PARAGRAPH', text: rawJson })],
  };
}

export function encodeNoteDocument(doc: NoteRichDocument): string {
  return JSON.stringify(sanitizeNoteDocument(doc));
}

export function flattenNoteBlocks(doc: NoteRichDocument, maxDepth = 4): NoteBlock[] {
  const out: NoteBlock[] = [];
  const walk = (current: NoteRichDocument, depth: number) => {
    for (const block of current.blocks) {
      out.push(block);
      const trimmed = block.text.trim();
      if (
        depth < maxDepth &&
        block.type === 'DOCUMENT' &&
        trimmed.startsWith('{') &&
        trimmed.includes('"blocks"')
      ) {
        try {
          const nested = JSON.parse(trimmed) as NoteRichDocument;
          if (nested && Array.isArray(nested.blocks)) {
            walk(sanitizeNoteDocument(nested), depth + 1);
          }
        } catch {
          // Ignore invalid nested JSON
        }
      }
    }
  };
  walk(doc, 0);
  return out;
}

export function extractAttachmentFileNames(doc: NoteRichDocument): string[] {
  const names = new Set<string>();
  for (const block of flattenNoteBlocks(doc)) {
    const name = block.attachmentFileName?.trim();
    if (name) names.add(name);
  }
  return Array.from(names);
}

export function buildPlainTextPreview(doc: NoteRichDocument, maxLength = 320): string {
  const parts: string[] = [];
  for (const block of flattenNoteBlocks(doc)) {
    if (block.type === 'TABLE') {
      for (const row of block.tableRows) {
        const line = row.map((c) => c.trim()).join(' | ').trim();
        if (line) parts.push(line);
      }
    } else if (block.type === 'IMAGE') {
      const cap = block.text.trim() || block.attachmentDisplayName || '';
      if (cap) parts.push(cap);
    } else if (block.type === 'DIVIDER') {
      continue;
    } else if (block.type === 'DOCUMENT') {
      const name = block.attachmentDisplayName?.trim() || '';
      if (name) parts.push(name);
      const embedded = block.text.trim().startsWith('{') && block.text.includes('"blocks"');
      if (block.text.trim() && !embedded) parts.push(block.text.trim());
    } else if (block.text.trim()) {
      parts.push(block.text.trim());
    }
  }
  const cleaned = parts
    .join('\n')
    .replace(/\*\*\*(.+?)\*\*\*/g, '$1')
    .replace(/\*\*(.+?)\*\*/g, '$1')
    .replace(/__(.+?)__/g, '$1')
    .replace(/`([^`\n]+)`/g, '$1')
    .replace(/(?<!\*)\*([^\s*](?:[^*\n]*?[^\s*])?)\*(?!\*)/g, '$1')
    .trim();
  return cleaned.length <= maxLength ? cleaned : `${cleaned.slice(0, maxLength).trimEnd()}...`;
}

export function canonicalNoteHashInput(title: string, doc: NoteRichDocument): string {
  const safe = sanitizeNoteDocument(doc);
  let out = `${title.trim().toLowerCase()}\u001e`;
  for (const b of safe.blocks) {
    out += `${b.type}|${b.headingLevel}|${b.align}|${b.text.trim()}|`;
    for (const r of b.tableRows) {
      out += `${r.map((c) => c.trim()).join('\u001f')};`;
    }
    out += `|${b.attachmentSha256 || b.attachmentFileName || ''}|${b.attachmentDisplayName || ''}\n`;
  }
  return out;
}

export async function computeNoteContentHash(title: string, doc: NoteRichDocument): Promise<string> {
  return sha256Hex(canonicalNoteHashInput(title, doc));
}

export function computeNoteContentHashSync(title: string, doc: NoteRichDocument): string {
  return syncFingerprint(canonicalNoteHashInput(title, doc));
}

/**
 * Returns the primary DOCUMENT block if a DeckNote represents an uploaded PDF/DOC/DOCX file
 * that should open directly inside the in-app RUSH Document Viewer on a single tap.
 */
export function getDirectDocumentBlock(note: DeckNoteEntity): NoteBlock | null {
  const doc = decodeNoteDocument(note.contentJson);
  const firstDoc = doc.blocks.find((b) => b.type === 'DOCUMENT' && !!b.attachmentFileName);
  if (!firstDoc) return null;
  const nonDocSubstantialBlocks = doc.blocks.filter(
    (b) => b.id !== firstDoc.id && b.type !== 'DOCUMENT',
  );
  // Treat as direct-opening uploaded document when the note is primarily a document upload
  // (no separate hand-authored note blocks beyond the uploaded document itself).
  const isDocFile = isSupportedDocumentFile(
    firstDoc.attachmentDisplayName || firstDoc.attachmentFileName || '',
    firstDoc.attachmentMimeType || '',
  );
  if (!isDocFile) return null;
  if (nonDocSubstantialBlocks.length === 0) return firstDoc;
  // Also allow direct open if the note only contains empty paragraph placeholders
  const hasRealText = nonDocSubstantialBlocks.some((b) => b.text.trim().length > 0 || b.type === 'TABLE' || b.type === 'IMAGE');
  return hasRealText ? null : firstDoc;
}

export function isSupportedDocumentFile(fileName: string, mimeType = ''): boolean {
  const lower = fileName.toLowerCase();
  const mime = mimeType.toLowerCase();
  return (
    lower.endsWith('.pdf') ||
    lower.endsWith('.doc') ||
    lower.endsWith('.docx') ||
    mime.includes('pdf') ||
    mime.includes('msword') ||
    mime.includes('wordprocessingml')
  );
}

export function getDocumentKind(fileName: string, mimeType = ''): 'PDF' | 'DOCX' | 'DOC' | 'FILE' {
  const lower = fileName.toLowerCase();
  const mime = mimeType.toLowerCase();
  if (lower.endsWith('.pdf') || mime.includes('pdf')) return 'PDF';
  if (lower.endsWith('.docx') || mime.includes('wordprocessingml')) return 'DOCX';
  if (lower.endsWith('.doc') || mime.includes('msword')) return 'DOC';
  return 'FILE';
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

/**
 * Lightweight browser & Node DOCX parser using JSZip + XML token extraction.
 * Preserves headings, paragraphs, bold/italic markers, bullet lists, and tables
 * without loading heavy third-party DOM/Word libraries (4GB RAM safe).
 */
export async function parseDocxArrayBufferToBlocks(buffer: ArrayBuffer | Uint8Array): Promise<NoteBlock[]> {
  const zip = await JSZip.loadAsync(buffer);
  const xmlEntry = zip.file('word/document.xml');
  if (!xmlEntry) {
    throw new Error('Invalid DOCX archive: missing word/document.xml');
  }
  const xml = await xmlEntry.async('text');
  return parseWordDocumentXml(xml);
}

export function parseWordDocumentXml(xml: string): NoteBlock[] {
  const blocks: NoteBlock[] = [];
  // Extract top-level tables and paragraphs in document order
  const bodyMatch = xml.match(/<w:body[^>]*>([\s\S]*?)<\/w:body>/i);
  const body = bodyMatch ? bodyMatch[1] : xml;

  const decodeEntities = (s: string) =>
    s
      .replace(/&amp;/g, '&')
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>')
      .replace(/&quot;/g, '"')
      .replace(/&apos;/g, "'");

  const extractParagraphText = (pXml: string): string => {
    const runs = pXml.match(/<w:r[\s>][\s\S]*?<\/w:r>/g) ?? [];
    if (runs.length === 0) {
      const texts = pXml.match(/<w:t[^>]*>([\s\S]*?)<\/w:t>/g) ?? [];
      return texts.map((t) => decodeEntities(t.replace(/<[^>]+>/g, ''))).join('');
    }
    return runs
      .map((run) => {
        const isBold = /<w:b(?:\s+w:val="(?:true|1)")?\s*\/>/i.test(run);
        const isItalic = /<w:i(?:\s+w:val="(?:true|1)")?\s*\/>/i.test(run);
        const isUnderline = /<w:u\s+w:val="(?!none)[^"]+"/i.test(run);
        const tMatches = run.match(/<w:t[^>]*>([\s\S]*?)<\/w:t>/g) ?? [];
        const raw = tMatches.map((t) => decodeEntities(t.replace(/<[^>]+>/g, ''))).join('');
        if (!raw) return '';
        let styled = raw;
        if (raw.trim()) {
          if (isBold && isItalic) styled = `***${raw.trim()}***`;
          else if (isBold) styled = `**${raw.trim()}**`;
          else if (isItalic) styled = `*${raw.trim()}*`;
          if (isUnderline) styled = `__${styled}__`;
          const lead = raw.match(/^\s*/)?.[0] ?? '';
          const trail = raw.match(/\s*$/)?.[0] ?? '';
          styled = `${lead}${styled}${trail}`;
        }
        return styled;
      })
      .join('');
  };

  const tokenRegex = /<w:tbl[\s>][\s\S]*?<\/w:tbl>|<w:p[\s>][\s\S]*?<\/w:p>/g;
  let match: RegExpExecArray | null;
  while ((match = tokenRegex.exec(body)) !== null) {
    const chunk = match[0];
    if (chunk.startsWith('<w:tbl')) {
      const rows = chunk.match(/<w:tr[\s>][\s\S]*?<\/w:tr>/g) ?? [];
      const tableRows: string[][] = [];
      for (const row of rows) {
        const cells = row.match(/<w:tc[\s>][\s\S]*?<\/w:tc>/g) ?? [];
        const parsedCells = cells.map((cell) => {
          const ps = cell.match(/<w:p[\s>][\s\S]*?<\/w:p>/g) ?? [];
          return ps
            .map((p) => extractParagraphText(p).replace(/\*\*|__|[*]/g, '').trim())
            .filter(Boolean)
            .join(' ');
        });
        if (parsedCells.length > 0) tableRows.push(parsedCells);
      }
      if (tableRows.length > 0) {
        blocks.push(createNoteBlock({ type: 'TABLE', tableRows }));
      }
    } else {
      const text = extractParagraphText(chunk).trim();
      if (!text) continue;
      const headingMatch = chunk.match(/<w:pStyle\s+w:val="Heading([1-3])"/i);
      const isTitle = /<w:pStyle\s+w:val="Title"/i.test(chunk);
      const isList = /<w:numPr[\s>]/i.test(chunk);
      const alignMatch = chunk.match(/<w:jc\s+w:val="(center|right)"/i);
      const align: NoteTextAlign =
        alignMatch?.[1]?.toLowerCase() === 'center'
          ? 'CENTER'
          : alignMatch?.[1]?.toLowerCase() === 'right'
            ? 'RIGHT'
            : 'LEFT';

      if (isTitle) {
        blocks.push(createNoteBlock({ type: 'HEADING', headingLevel: 1, text, align }));
      } else if (headingMatch) {
        blocks.push(
          createNoteBlock({
            type: 'HEADING',
            headingLevel: parseInt(headingMatch[1], 10),
            text,
            align,
          }),
        );
      } else if (isList) {
        blocks.push(createNoteBlock({ type: 'BULLET_LIST', text, align }));
      } else {
        blocks.push(createNoteBlock({ type: 'PARAGRAPH', text, align }));
      }
    }
  }
  return blocks;
}

/**
 * Extracts readable text runs from legacy binary `.doc` files without loading Office runtimes.
 */
export function extractLegacyDocBlocks(bytes: Uint8Array): NoteBlock[] {
  let rawText = '';
  for (let i = 0; i < Math.min(bytes.length, 512_000); i++) {
    const b = bytes[i];
    if (b === 10 || b === 13 || b === 9 || (b >= 32 && b <= 126)) {
      rawText += String.fromCharCode(b);
    } else {
      rawText += '\n';
    }
  }
  const lines = rawText
    .split(/\r?\n+/)
    .map((line) => line.replace(/\s+/g, ' ').trim())
    .filter((line) => {
      if (line.length < 4) return false;
      const letters = (line.match(/[A-Za-z0-9]/g) ?? []).length;
      return letters / line.length >= 0.65 && !/^[A-Z0-9_]{20,}$/.test(line);
    });

  // Deduplicate adjacent noise
  const filtered = lines.filter((line) => !/^(Root Entry|WordDocument|SummaryInformation|Microsoft|Times New Roman|Normal\.dot)/i.test(line));
  if (filtered.length === 0) return [];
  return filtered.slice(0, 200).map((line, idx) =>
    createNoteBlock({
      type: idx === 0 && line.length < 80 ? 'HEADING' : 'PARAGRAPH',
      headingLevel: 2,
      text: line,
    }),
  );
}

/**
 * Extracts readable text runs from simple/uncompressed PDF content streams
 * as a lightweight fallback when the browser or Android WebView lacks an inline PDF plugin.
 */
export function extractPdfTextBlocks(bytes: Uint8Array): NoteBlock[] {
  const decoder = new TextDecoder('latin1');
  const raw = decoder.decode(bytes.subarray(0, Math.min(bytes.length, 512_000)));
  const lines: string[] = [];

  const unescapePdfString = (s: string) =>
    s
      .replace(/\\n/g, '\n')
      .replace(/\\r/g, '\r')
      .replace(/\\t/g, '\t')
      .replace(/\\\(/g, '(')
      .replace(/\\\)/g, ')')
      .replace(/\\\\/g, '\\')
      .replace(/\\([0-7]{1,3})/g, (_, oct: string) => String.fromCharCode(parseInt(oct, 8)));

  // Match literal strings inside `(...) Tj` or `[...] TJ`
  const blockRegex = /\(((?:\\.|[^\\()])+)\)\s*Tj|\[((?:[^\]])*?)\]\s*TJ/g;
  let match: RegExpExecArray | null;
  while ((match = blockRegex.exec(raw)) !== null) {
    if (match[1] !== undefined) {
      const text = unescapePdfString(match[1]).replace(/\s+/g, ' ').trim();
      if (text) lines.push(text);
    } else if (match[2] !== undefined) {
      const parts: string[] = [];
      const inner = /\(((?:\\.|[^\\()])+)\)/g;
      let im: RegExpExecArray | null;
      while ((im = inner.exec(match[2])) !== null) {
        parts.push(unescapePdfString(im[1]));
      }
      const joined = parts.join('').replace(/\s+/g, ' ').trim();
      if (joined) lines.push(joined);
    }
  }

  const deduped: string[] = [];
  for (const l of lines) {
    if (l.length < 2) continue;
    if (deduped[deduped.length - 1] !== l) deduped.push(l);
  }

  return deduped.slice(0, 300).map((line, idx) =>
    createNoteBlock({
      type: idx === 0 && line.length < 90 ? 'HEADING' : 'PARAGRAPH',
      headingLevel: idx === 0 ? 1 : 2,
      text: line,
    }),
  );
}

/**
 * Parses `{{c1::answer::hint}}` cloze syntax into segments for interactive review.
 */
export interface ClozeSegment {
  text: string;
  isCloze: boolean;
  index?: number;
  hint?: string;
}

export function hasClozeSyntax(text: string): boolean {
  return /\{\{c\d+::[^}]+?\}\}/i.test(text);
}

export function parseClozeSegments(text: string): ClozeSegment[] {
  const regex = /\{\{c(\d+)::([^:}]+?)(?:::([^}]+?))?\}\}/gi;
  const result: ClozeSegment[] = [];
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      result.push({ text: text.slice(lastIndex, match.index), isCloze: false });
    }
    result.push({
      text: match[2],
      isCloze: true,
      index: parseInt(match[1], 10),
      hint: match[3],
    });
    lastIndex = match.index + match[0].length;
  }
  if (lastIndex < text.length) {
    result.push({ text: text.slice(lastIndex), isCloze: false });
  }
  return result;
}

export function parseCardTypeMetadata(rawJson: string | null | undefined): CardTypeMetadata | null {
  if (!rawJson) return null;
  try {
    return JSON.parse(rawJson) as CardTypeMetadata;
  } catch {
    return null;
  }
}

export function detectMcqChoicesFromFront(front: string): { question: string; choices: McqChoice[] } | null {
  const lines = front.split(/\r?\n/);
  const choiceStart = lines.findIndex((l) => /^\s*A[.)]\s+.+/i.test(l));
  if (choiceStart === -1) return null;
  const choices: McqChoice[] = [];
  for (let i = choiceStart; i < lines.length; i++) {
    const m = lines[i].match(/^\s*([A-H])[.)]\s+(.+)/i);
    if (m) {
      choices.push({ label: m[1].toUpperCase(), text: m[2].trim() });
    }
  }
  if (choices.length < 2) return null;
  const question = lines.slice(0, choiceStart).join('\n').trim();
  return { question: question || front.trim(), choices };
}

export function resolveEffectiveCardType(card: Pick<CardEntity, 'front' | 'cardType' | 'typeMetadataJson'>): CardType {
  const meta = parseCardTypeMetadata(card.typeMetadataJson);
  if (meta?.manualOverride) {
    return card.cardType;
  }
  if (card.cardType === 'MULTIPLE_CHOICE' || (meta?.mcq?.choices && meta.mcq.choices.length >= 2)) {
    return 'MULTIPLE_CHOICE';
  }
  if (card.cardType === 'CLOZE' || hasClozeSyntax(card.front)) {
    return 'CLOZE';
  }
  if (detectMcqChoicesFromFront(card.front)) {
    return 'MULTIPLE_CHOICE';
  }
  return 'BASIC';
}

export function resolveMcqMetadata(card: CardEntity): {
  question: string;
  choices: McqChoice[];
  correctLabel: string;
  rationale: string;
} | null {
  const effective = resolveEffectiveCardType(card);
  if (effective !== 'MULTIPLE_CHOICE') return null;

  const meta = parseCardTypeMetadata(card.typeMetadataJson);
  if (meta?.mcq && meta.mcq.choices.length >= 2) {
    return {
      question: meta.mcq.question || card.front,
      choices: meta.mcq.choices,
      correctLabel: meta.mcq.correctLabel.toUpperCase(),
      rationale: meta.mcq.rationale || '',
    };
  }

  const detected = detectMcqChoicesFromFront(card.front);
  if (!detected) return null;
  const backLabelMatch = card.back.trim().match(/^([A-H])(?:\b|[.)])/i);
  return {
    question: detected.question,
    choices: detected.choices,
    correctLabel: backLabelMatch ? backLabelMatch[1].toUpperCase() : 'A',
    rationale: card.back.trim(),
  };
}
