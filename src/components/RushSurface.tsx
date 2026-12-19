import React from 'react';
import { RUSH_APKG_ICON_URL, getThemeByKey } from '../data/themes';
import type { RushThemeKey } from '../types/rush';

export function RushBrandIcon({
  themeKey,
  size = 36,
  className = '',
}: {
  themeKey: RushThemeKey;
  size?: number;
  className?: string;
}) {
  const theme = getThemeByKey(themeKey);
  const radius = Math.round(size * 0.22);
  return (
    <img
      src={theme.iconUrl}
      alt={`RUSH ${theme.displayName} icon`}
      width={size}
      height={size}
      referrerPolicy="no-referrer"
      className={`object-cover shrink-0 select-none ${className}`}
      style={{ width: size, height: size, borderRadius: radius }}
    />
  );
}

/**
 * Exact RUSH export/package icon asset (`rush_apkg_icon.webp`) shared between
 * `.rushfile` and `.apkg` exports and imports for visual consistency.
 */
export function RushExportIconBadge({
  size = 32,
  label = 'RUSH package icon',
  className = '',
}: {
  size?: number;
  label?: string;
  className?: string;
}) {
  const radius = Math.round(size * 0.22);
  return (
    <img
      src={RUSH_APKG_ICON_URL}
      alt={label}
      width={size}
      height={size}
      referrerPolicy="no-referrer"
      className={`object-cover shrink-0 select-none ring-1 ring-white/25 shadow-sm ${className}`}
      style={{ width: size, height: size, borderRadius: radius }}
    />
  );
}

/**
 * Safe inline markdown renderer (`**bold**`, `*italic*`, `__underline__`, `` `code` ``)
 * with optional case-insensitive search highlighting. Never uses raw HTML injection.
 */
export function FormattedInlineText({
  text,
  searchQuery = '',
}: {
  text: string;
  searchQuery?: string;
}) {
  const tokens = parseInlineTokens(text);
  const q = searchQuery.trim().toLowerCase();

  const renderWithHighlight = (chunk: string, keyPrefix: string) => {
    if (!q) return chunk;
    const lower = chunk.toLowerCase();
    const parts: React.ReactNode[] = [];
    let start = 0;
    let idx = lower.indexOf(q, start);
    let n = 0;
    while (idx !== -1) {
      if (idx > start) parts.push(chunk.slice(start, idx));
      parts.push(
        <mark
          key={`${keyPrefix}-m-${n++}`}
          className="rounded px-0.5 bg-amber-300 text-neutral-900"
        >
          {chunk.slice(idx, idx + q.length)}
        </mark>,
      );
      start = idx + q.length;
      idx = lower.indexOf(q, start);
    }
    if (start < chunk.length) parts.push(chunk.slice(start));
    return parts;
  };

  return (
    <>
      {tokens.map((tok, i) => {
        const key = `t-${i}`;
        const content = renderWithHighlight(tok.text, key);
        if (tok.code) {
          return (
            <code
              key={key}
              className="font-mono text-[0.9em] px-1 py-0.5 rounded"
              style={{ backgroundColor: 'var(--rush-surface-2)' }}
            >
              {content}
            </code>
          );
        }
        if (tok.bold && tok.italic) {
          return (
            <strong key={key} className="font-semibold italic">
              {content}
            </strong>
          );
        }
        if (tok.bold) {
          return (
            <strong key={key} className="font-semibold">
              {content}
            </strong>
          );
        }
        if (tok.italic) {
          return (
            <em key={key} className="italic">
              {content}
            </em>
          );
        }
        if (tok.underline) {
          return (
            <span key={key} className="underline underline-offset-2">
              {content}
            </span>
          );
        }
        return <React.Fragment key={key}>{content}</React.Fragment>;
      })}
    </>
  );
}

interface InlineToken {
  text: string;
  bold?: boolean;
  italic?: boolean;
  underline?: boolean;
  code?: boolean;
}

function parseInlineTokens(source: string): InlineToken[] {
  const result: InlineToken[] = [];
  const regex = /(\*\*\*[^*]+?\*\*\*|\*\*[^*]+?\*\*|__[^_]+?__|`[^`]+?`|\*[^*\s][^*]*?\*)/g;
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(source)) !== null) {
    if (m.index > last) {
      result.push({ text: source.slice(last, m.index) });
    }
    const raw = m[0];
    if (raw.startsWith('***') && raw.endsWith('***')) {
      result.push({ text: raw.slice(3, -3), bold: true, italic: true });
    } else if (raw.startsWith('**') && raw.endsWith('**')) {
      result.push({ text: raw.slice(2, -2), bold: true });
    } else if (raw.startsWith('__') && raw.endsWith('__')) {
      result.push({ text: raw.slice(2, -2), underline: true });
    } else if (raw.startsWith('`') && raw.endsWith('`')) {
      result.push({ text: raw.slice(1, -1), code: true });
    } else if (raw.startsWith('*') && raw.endsWith('*')) {
      result.push({ text: raw.slice(1, -1), italic: true });
    } else {
      result.push({ text: raw });
    }
    last = m.index + raw.length;
  }
  if (last < source.length) {
    result.push({ text: source.slice(last) });
  }
  return result;
}
