import { z } from 'zod';
import { MAX_PAGE_COUNT, UploadHeadersSchema } from './documents.js';

/** Clockwise quarter turns, in degrees. */
export const PAGE_TURNS = [0, 90, 180, 270] as const;
export type PageTurn = (typeof PAGE_TURNS)[number];

/** A page of the new PDF: which page of the old one it is (from 1), and how far it was turned. */
export interface KeptPage {
  readonly from: number;
  readonly turn: PageTurn;
}

/** How a PDF was made from the one before: its pages in the new order. A page not named is deleted. */
export interface PageChanges {
  /** How many pages the old PDF has. */
  readonly pageCount: number;
  readonly pages: readonly KeptPage[];
}

/**
 * Longest `X-Page-Changes`. Neighbouring pages are written as one range, so real
 * changes are short; all headers of a request together may take 16 KiB.
 */
export const MAX_PAGE_CHANGES_LENGTH = 8192;

const PAGE_CHANGES = /^(\d{1,5}):(\d{1,5}(?:-\d{1,5})?(?:@(?:90|180|270))?(?:,|$))+$/u;

/**
 * As a header, e.g. `6:1-3,6,4@90`: of six pages the first three, then the sixth,
 * then the fourth turned clockwise; the fifth is deleted.
 */
export function formatPageChanges(changes: PageChanges): string {
  const parts: string[] = [];
  let index = 0;
  while (index < changes.pages.length) {
    const first = changes.pages[index]!;
    let last = first;
    for (
      let next = changes.pages[index + 1];
      next !== undefined && next.from === last.from + 1 && next.turn === first.turn;
      next = changes.pages[index + 1]
    ) {
      last = next;
      index += 1;
    }
    index += 1;
    const range = last === first ? `${first.from}` : `${first.from}-${last.from}`;
    parts.push(first.turn === 0 ? range : `${range}@${first.turn}`);
  }
  return `${changes.pageCount}:${parts.join(',')}`;
}

/** Null when it is not a valid description: every page at most once, and at least one left. */
export function parsePageChanges(text: string): PageChanges | null {
  if (text.length > MAX_PAGE_CHANGES_LENGTH || !PAGE_CHANGES.test(text) || text.endsWith(',')) {
    return null;
  }
  const [count = '', list = ''] = text.split(':');
  const pageCount = Number(count);
  if (pageCount > MAX_PAGE_COUNT) {
    return null;
  }
  const seen = new Set<number>();
  const pages: KeptPage[] = [];
  for (const part of list.split(',')) {
    const [range = '', degrees = '0'] = part.split('@');
    const [first = 0, last = first] = range.split('-').map(Number);
    if (first < 1 || last < first || last > pageCount) {
      return null;
    }
    const turn = PAGE_TURNS.find((candidate) => candidate === Number(degrees)) ?? 0;
    for (let from = first; from <= last; from += 1) {
      if (seen.has(from)) {
        return null;
      }
      seen.add(from);
      pages.push({ from, turn });
    }
  }
  return { pageCount, pages };
}

/**
 * Headers of `PUT /documents/:id/file`. The last two belong together and say that the
 * new PDF is the stored one with its pages rearranged: the page list (recipes and
 * originals) then changes with it, in the same moment. If the stored PDF is not the
 * one named any more, nothing changes (`DOCUMENT_CHANGED`).
 */
export const PdfUploadHeadersSchema = UploadHeadersSchema.extend({
  /** SHA-256 of the PDF the new one was made from. */
  'x-base-sha256': UploadHeadersSchema.shape['x-content-sha256'].optional(),
  'x-page-changes': z
    .string()
    .max(MAX_PAGE_CHANGES_LENGTH)
    .transform((text, context): PageChanges => {
      const changes = parsePageChanges(text);
      if (changes === null) {
        context.addIssue({ code: 'custom', message: 'must describe how the pages changed' });
        return z.NEVER;
      }
      return changes;
    })
    .optional(),
}).refine(
  (headers) =>
    (headers['x-base-sha256'] === undefined) === (headers['x-page-changes'] === undefined),
  { message: 'belongs together with X-Base-SHA256', path: ['x-page-changes'] },
);
export type PdfUploadHeaders = z.infer<typeof PdfUploadHeadersSchema>;
