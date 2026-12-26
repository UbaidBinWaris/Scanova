import { MAX_TITLE_LENGTH, type Document } from '@scanova/contracts/documents';
import { tagKey } from './filters';
import { normaliseTags } from './validation';

/** A tag of the selected documents, and whether every one of them has it. */
export interface SharedTag {
  readonly tag: string;
  readonly onAll: boolean;
}

/** The tags of several documents together, the ones they all have first. */
export function sharedTags(documents: readonly Pick<Document, 'tags'>[]): SharedTag[] {
  const counts = new Map<string, { tag: string; count: number }>();
  for (const { tags } of documents) {
    for (const tag of normaliseTags(tags)) {
      const known = counts.get(tagKey(tag));
      counts.set(tagKey(tag), { tag: known?.tag ?? tag, count: (known?.count ?? 0) + 1 });
    }
  }
  return [...counts.values()]
    .map(({ tag, count }) => ({ tag, onAll: count === documents.length }))
    .sort((a, b) => Number(b.onAll) - Number(a.onAll) || a.tag.localeCompare(b.tag));
}

export interface TagChange {
  /** Tags every document gets, unless it has them. */
  readonly add: readonly string[];
  /** Tags taken from every document that has them. */
  readonly remove: readonly string[];
}

/** The new tags of each document that a change touches; the others are left out. */
export function planTags(
  documents: readonly Pick<Document, 'id' | 'tags'>[],
  { add, remove }: TagChange,
): { id: string; tags: string[] }[] {
  const removed = new Set(remove.map(tagKey));
  return documents.flatMap(({ id, tags }) => {
    const next = normaliseTags([...tags.filter((tag) => !removed.has(tagKey(tag))), ...add]);
    const same = next.length === tags.length && next.every((tag, index) => tag === tags[index]);
    return same ? [] : [{ id, tags: next }];
  });
}

export type RenameMode = 'number' | 'prefix';

/**
 * New titles for several documents: one name with a number behind it ("Lease 01", "Lease 02"),
 * counted from the oldest scan, or the same words in front of the titles they have. They
 * always fit the title's length.
 */
export function planTitles(
  documents: readonly Pick<Document, 'id' | 'title' | 'capturedAt'>[],
  mode: RenameMode,
  words: string,
): { id: string; title: string; before: string }[] {
  const text = words.trim().replace(/\s+/gu, ' ');
  if (text === '') {
    return [];
  }
  if (mode === 'prefix') {
    return documents.map(({ id, title }) => ({
      id,
      title: shorten(`${text} ${title}`, MAX_TITLE_LENGTH),
      before: title,
    }));
  }
  const digits = String(documents.length).length;
  const oldestFirst = [...documents].sort((a, b) => a.capturedAt.localeCompare(b.capturedAt));
  return oldestFirst.map(({ id, title: before }, index) => {
    const number = documents.length === 1 ? '' : ` ${String(index + 1).padStart(digits, '0')}`;
    return { id, title: `${shorten(text, MAX_TITLE_LENGTH - number.length)}${number}`, before };
  });
}

/** Cuts without splitting a character that takes two code units, such as an emoji. */
function shorten(text: string, length: number): string {
  if (text.length <= length) {
    return text;
  }
  const cut = text.slice(0, length);
  return (/[\uD800-\uDBFF]$/u.test(cut) ? cut.slice(0, -1) : cut).trimEnd();
}
