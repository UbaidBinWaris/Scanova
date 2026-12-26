import type { Document } from '@scanova/contracts/documents';
import { describe, expect, it } from 'vitest';
import {
  documentHref,
  filterByView,
  isSameFolder,
  libraryViewParams,
  listFolders,
  parseLibraryView,
  previewRefreshInterval,
  searchFromHash,
  type LibraryView,
} from './library';
import { testDocument } from './test-document';

function document(title: string, folder: string | null, favorite = false): Document {
  return testDocument({ title, folder, favorite });
}

const documents = [
  document('lease', 'Home'),
  document('bill', 'taxes', true),
  document('receipt', 'Taxes'),
  document('note', null),
];

describe('waiting for previews', () => {
  const now = Date.parse('2026-12-25T00:00:30.000Z');
  const drawn = { ...document('drawn', null), hasPreview: true };

  it('asks again soon while a file that has just arrived has no preview', () => {
    expect(previewRefreshInterval([drawn, document('new', null)], 1, now)).toBe(4_000);
    // A long list is several requests, so it is asked for less often.
    expect(previewRefreshInterval([drawn, document('new', null)], 3, now)).toBe(20_000);
  });

  it('stops when every preview is there, or none has come for a minute', () => {
    expect(previewRefreshInterval([], 1, now)).toBe(false);
    expect(previewRefreshInterval([drawn], 1, now)).toBe(false);
    expect(previewRefreshInterval([document('locked', null)], 1, now + 60_000)).toBe(false);
  });
});

describe('library views', () => {
  it('lists folders A to Z and counts names that differ only in case together', () => {
    expect(listFolders(documents)).toEqual([
      { name: 'Home', count: 1 },
      { name: 'taxes', count: 2 },
    ]);
    expect(isSameFolder(' Taxes ', 'taxes')).toBe(true);
    expect(isSameFolder(null, 'taxes')).toBe(false);
    expect(isSameFolder(null, null)).toBe(true);
  });

  it('shows what belongs to a view', () => {
    const titles = (view: LibraryView): string[] =>
      filterByView(documents, view).map((item) => item.title);
    expect(titles({ kind: 'all' })).toEqual(['lease', 'bill', 'receipt', 'note']);
    expect(titles({ kind: 'favorites' })).toEqual(['bill']);
    expect(titles({ kind: 'folder', name: 'TAXES' })).toEqual(['bill', 'receipt']);
  });

  it('keeps the view in the address, whatever the folder is called', () => {
    const views: LibraryView[] = [
      { kind: 'all' },
      { kind: 'favorites' },
      { kind: 'trash' },
      { kind: 'folder', name: 'trash & recycling?' },
    ];
    for (const view of views) {
      const params = new URLSearchParams(new URLSearchParams(libraryViewParams(view)).toString());
      expect(parseLibraryView({ view: params.get('view'), folder: params.get('folder') })).toEqual(
        view,
      );
    }
    expect(parseLibraryView({ view: 'nonsense', folder: '  ' })).toEqual({ kind: 'all' });
  });
});

describe('opening a document from a search', () => {
  it('takes the words along where the server does not see them', () => {
    const href = documentHref('x1', 'R&D 50% #2');
    expect(new URL(href, 'https://scanova.test').search).toBe('');
    expect(searchFromHash(new URL(href, 'https://scanova.test').hash)).toBe('R&D 50% #2');
  });

  it('is the plain address without a search', () => {
    expect(documentHref('x1')).toBe('/app/documents/x1');
    expect(searchFromHash('')).toBe('');
    expect(searchFromHash('#main')).toBe('');
  });
});
