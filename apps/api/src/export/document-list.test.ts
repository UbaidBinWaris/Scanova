import type { Document } from '@scanova/contracts/documents';
import { describe, expect, it } from 'vitest';
import { documentList, problemList, type ExportedDocument } from './document-list.js';

function row(
  changes: Partial<Document> = {},
  rest: Partial<Omit<ExportedDocument, 'document'>> = {},
): ExportedDocument {
  return {
    document: {
      id: '6f1d7c1e-2f3a-4b5c-8d9e-0a1b2c3d4e5f',
      title: 'Lease',
      tags: [],
      folder: null,
      favorite: false,
      private: false,
      note: '',
      reminder: null,
      pageCount: 2,
      sizeBytes: 10,
      contentSha256: null,
      status: 'READY',
      ocrStatus: 'DONE',
      hasSearchablePdf: true,
      hasPreview: true,
      capturedAt: '2026-12-26T08:42:54.000Z',
      createdAt: '2026-12-26T08:42:54.000Z',
      updatedAt: '2026-12-26T08:42:54.000Z',
      trashedAt: null,
      deletedAt: null,
      pagesUpdatedAt: null,
      ...changes,
    },
    file: 'Lease.pdf',
    problem: null,
    ...rest,
  };
}

const lines = (documents: ExportedDocument[]): string[] =>
  documentList(documents).toString('utf8').split('\r\n');

describe('documentList', () => {
  it('lists what a PDF cannot carry, as UTF-8 that Excel recognises', () => {
    const [head, first] = lines([
      row(
        {
          folder: 'Home',
          tags: ['rent', 'signed'],
          favorite: true,
          note: 'He said "yes",\nin March',
          reminder: { date: '2027-01-31', kind: 'EXPIRY', daysBefore: 30 },
        },
        { file: 'Home/Lease.pdf' },
      ),
    ]);
    expect(head).toBe(
      '\ufeffFile,Title,Folder,Tags,Favourite,Scanned (UTC),Pages,Note,Reminder date,Reminder about,Remind days before,Problem',
    );
    expect(first).toBe(
      'Home/Lease.pdf,Lease,Home,"rent, signed",Yes,2026-12-26 08:42,2,"He said ""yes"",\nin March",2027-01-31,Expires,30,',
    );
  });

  it('never hands a formula to a spreadsheet program', () => {
    const [, first] = lines([row({ title: '=HYPERLINK("http://x")', note: '-1+2' })]);
    expect(first).toContain(`"'=HYPERLINK(""http://x"")"`);
    expect(first).toContain(`,'-1+2,`);
  });
});

describe('problemList', () => {
  it('is only written when something is missing', () => {
    expect(problemList([row()])).toBeNull();
    const text = problemList([
      row(),
      row({ title: 'Old\nscan' }, { file: null, problem: 'UNREADABLE' }),
    ])?.toString('utf8');
    expect(text).toContain('- Old scan: The server could not read the file.');
    expect(text).not.toContain('Lease');
  });
});
