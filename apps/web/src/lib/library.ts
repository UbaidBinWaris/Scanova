import type { Document } from '@scanova/contracts/documents';

/** Which part of the library is on screen. Folder names are the user's own words. */
export type LibraryView =
  | { readonly kind: 'all' }
  | { readonly kind: 'favorites' }
  /** What has a reminder, by its day. */
  | { readonly kind: 'reminders' }
  | { readonly kind: 'folder'; readonly name: string }
  | { readonly kind: 'trash' };

export const ALL_DOCUMENTS: LibraryView = { kind: 'all' };

/** Reads the view from the address, e.g. `?view=trash` or `?folder=Taxes`. Anything else is "all". */
export function parseLibraryView(params: {
  readonly view: string | null;
  readonly folder: string | null;
}): LibraryView {
  if (params.folder !== null && params.folder.trim() !== '') {
    return { kind: 'folder', name: params.folder.trim().slice(0, 80) };
  }
  return params.view === 'favorites' || params.view === 'reminders' || params.view === 'trash'
    ? { kind: params.view }
    : ALL_DOCUMENTS;
}

/** The address parameters of a view: the inverse of [parseLibraryView]. */
export function libraryViewParams(view: LibraryView): Record<string, string> {
  switch (view.kind) {
    case 'all':
      return {};
    case 'folder':
      return { folder: view.name };
    case 'favorites':
    case 'reminders':
    case 'trash':
      return { view: view.kind };
  }
}

export function isSameView(a: LibraryView, b: LibraryView): boolean {
  return (
    a.kind === b.kind &&
    (a.kind !== 'folder' || (b.kind === 'folder' && isSameFolder(a.name, b.name)))
  );
}

/** "Taxes" and "taxes" are one folder: people type names by hand, on several devices. */
export function isSameFolder(a: string | null, b: string | null): boolean {
  return a === null || b === null ? a === b : folderKey(a) === folderKey(b);
}

function folderKey(name: string): string {
  return name.trim().normalize('NFC').toLocaleLowerCase('en');
}

export interface Folder {
  readonly name: string;
  readonly count: number;
}

const collator = new Intl.Collator(undefined, { sensitivity: 'base', numeric: true });

/** The folders in use, A to Z, with how many documents each holds. */
export function listFolders(documents: readonly Document[]): Folder[] {
  const folders = new Map<string, { name: string; count: number }>();
  for (const { folder } of documents) {
    if (folder === null) {
      continue;
    }
    const known = folders.get(folderKey(folder));
    if (known === undefined) {
      folders.set(folderKey(folder), { name: folder, count: 1 });
    } else {
      known.count += 1;
    }
  }
  return [...folders.values()].sort((a, b) => collator.compare(a.name, b.name));
}

/** The server draws a preview within seconds; after this long it is not worth asking again. */
const PREVIEW_WAIT_MS = 60_000;

/**
 * How soon to ask for the list again because a file that has just arrived has no preview
 * yet, or false when nothing is expected. Long lists are asked for less often.
 */
export function previewRefreshInterval(
  documents: readonly Document[],
  apiPages: number,
  now: number,
): number | false {
  const expected = documents.some(
    (document) =>
      !document.hasPreview && Math.abs(now - Date.parse(document.updatedAt)) < PREVIEW_WAIT_MS,
  );
  return expected ? (apiPages > 1 ? 20_000 : 4_000) : false;
}

/**
 * The address of a document. Opened from a search, it takes the words along after the
 * `#`, so the viewer can show where they are; that part is never sent to the server.
 */
export function documentHref(id: string, search = ''): string {
  return `/app/documents/${id}${search === '' ? '' : `#find=${encodeURIComponent(search)}`}`;
}

/**
 * The address of the small picture of a document's first page, or null while there is none.
 * It changes with the file, so a replaced file never shows the old picture.
 */
export function previewUrl(
  filesUrl: string,
  document: { readonly hasPreview: boolean; readonly contentSha256?: string | null },
): string | null {
  return document.hasPreview
    ? `${filesUrl}/preview?v=${document.contentSha256?.slice(0, 16) ?? ''}`
    : null;
}

/** The words an address asks to find in the document: the inverse of [documentHref]. */
export function searchFromHash(hash: string): string {
  return new URLSearchParams(hash.replace(/^#/, '')).get('find')?.trim().slice(0, 200) ?? '';
}

/** The documents a view shows. The trash is a separate server list, so it keeps everything it is given. */
export function filterByView(documents: readonly Document[], view: LibraryView): Document[] {
  switch (view.kind) {
    case 'favorites':
      return documents.filter((document) => document.favorite);
    case 'reminders':
      return documents.filter((document) => document.reminder !== null);
    case 'folder':
      return documents.filter((document) => isSameFolder(document.folder, view.name));
    case 'all':
    case 'trash':
      return [...documents];
  }
}
