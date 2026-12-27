import type { Document } from '@scanova/contracts/documents';
import { addDays, isDay, localDay } from './days';

/**
 * The kinds of document the phone recognises. It says so with a tag, which is why
 * filtering by type is filtering by tag (DocumentType.kt in the Android app).
 */
export const DOCUMENT_TYPES = [
  'Receipt',
  'Invoice',
  'Bill',
  'ID card',
  'Business card',
  'Certificate',
  'Letter',
  'Form',
  'Bank statement',
  'Prescription',
  'Ticket',
] as const;

export const SCAN_PERIODS = {
  any: 'Any time',
  week: 'Last 7 days',
  month: 'Last 30 days',
  'this-year': 'This year',
  'last-year': 'Last year',
  dates: 'Chosen dates',
} as const;
export type ScanPeriod = keyof typeof SCAN_PERIODS;

export function isScanPeriod(value: unknown): value is ScanPeriod {
  return typeof value === 'string' && Object.hasOwn(SCAN_PERIODS, value);
}

export interface DocumentFilter {
  /** A type or a tag of the person's own; null: any. */
  readonly tag: string | null;
  readonly scanned: ScanPeriod;
  /** The first and the last day of `dates`; either may be left open. */
  readonly from: string | null;
  readonly to: string | null;
}

export const NO_FILTER: DocumentFilter = { tag: null, scanned: 'any', from: null, to: null };

export function isFiltering(filter: DocumentFilter): boolean {
  return filter.tag !== null || filter.scanned !== 'any';
}

/** The first and the last day a filter lets through, where the person is; null: no limit. */
export function scannedBetween(
  filter: DocumentFilter,
  today: string,
): { readonly from: string | null; readonly to: string | null } {
  const year = Number(today.slice(0, 4));
  switch (filter.scanned) {
    case 'any':
      return { from: null, to: null };
    case 'week':
      return { from: addDays(today, -6), to: null };
    case 'month':
      return { from: addDays(today, -29), to: null };
    case 'this-year':
      return { from: `${year}-01-01`, to: null };
    case 'last-year':
      return { from: `${year - 1}-01-01`, to: `${year - 1}-12-31` };
    case 'dates':
      // Typed the wrong way round, the two days still mean the time between them.
      return filter.from !== null && filter.to !== null && filter.from > filter.to
        ? { from: filter.to, to: filter.from }
        : { from: filter.from, to: filter.to };
  }
}

export function filterDocuments(
  documents: readonly Document[],
  filter: DocumentFilter,
  today: string = localDay(),
): Document[] {
  const { from, to } = scannedBetween(filter, today);
  const tag = filter.tag === null ? null : tagKey(filter.tag);
  return documents.filter((document) => {
    const day = localDay(new Date(document.capturedAt));
    return (
      (tag === null || document.tags.some((candidate) => tagKey(candidate) === tag)) &&
      (from === null || day >= from) &&
      (to === null || day <= to)
    );
  });
}

export function tagKey(tag: string): string {
  return tag.trim().normalize('NFC').toLocaleLowerCase('en');
}

/** The tags in use, to choose from: the types, in their fixed order, and the person's own, A to Z. */
export function listTags(documents: readonly Document[]): {
  readonly types: readonly string[];
  readonly own: readonly string[];
} {
  const used = new Map<string, string>();
  for (const { tags } of documents) {
    for (const tag of tags) {
      if (!used.has(tagKey(tag))) {
        used.set(tagKey(tag), tag);
      }
    }
  }
  const types = DOCUMENT_TYPES.filter((type) => used.delete(tagKey(type)));
  return { types, own: [...used.values()].sort((a, b) => a.localeCompare(b)) };
}

/** Reads the filter from the address; what makes no sense counts as not set. */
export function parseFilter(params: { get(name: string): string | null }): DocumentFilter {
  const tag = params.get('tag')?.trim().slice(0, 64) ?? '';
  const scanned = params.get('scanned');
  const period = isScanPeriod(scanned) ? scanned : 'any';
  const day = (name: string): string | null => {
    const value = params.get(name);
    return period === 'dates' && isDay(value) ? value : null;
  };
  return { tag: tag === '' ? null : tag, scanned: period, from: day('from'), to: day('to') };
}

/** The address parameters of a filter: the inverse of [parseFilter]. */
export function filterParams(filter: DocumentFilter): Record<string, string> {
  return {
    ...(filter.tag === null ? {} : { tag: filter.tag }),
    ...(filter.scanned === 'any' ? {} : { scanned: filter.scanned }),
    ...(filter.scanned === 'dates' && filter.from !== null ? { from: filter.from } : {}),
    ...(filter.scanned === 'dates' && filter.to !== null ? { to: filter.to } : {}),
  };
}
