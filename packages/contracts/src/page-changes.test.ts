import { describe, expect, it } from 'vitest';
import {
  MAX_PAGE_CHANGES_LENGTH,
  PdfUploadHeadersSchema,
  formatPageChanges,
  parsePageChanges,
  type KeptPage,
  type PageChanges,
} from './page-changes.js';

const kept = (from: number, turn: KeptPage['turn'] = 0): KeptPage => ({ from, turn });

describe('page changes', () => {
  it('are written short and read back the same', () => {
    const cases: [PageChanges, string][] = [
      [{ pageCount: 1, pages: [kept(1, 270)] }, '1:1@270'],
      [{ pageCount: 6, pages: [kept(1), kept(2), kept(3), kept(6), kept(4, 90)] }, '6:1-3,6,4@90'],
      // A range ends where the order or the turn does.
      [
        { pageCount: 5, pages: [kept(1, 180), kept(2, 180), kept(3), kept(5), kept(4)] },
        '5:1-2@180,3,5,4',
      ],
    ];
    for (const [changes, text] of cases) {
      expect(formatPageChanges(changes)).toBe(text);
      expect(parsePageChanges(text)).toEqual(changes);
    }
  });

  it('are refused when they do not describe a PDF', () => {
    for (const text of [
      '',
      '3',
      '3:',
      ':1',
      '3:0',
      '3:4',
      '3:1-4',
      '3:2-1',
      '3:1,1',
      '3:1-2,2',
      '3:1,',
      '3:,1',
      '3:1@45',
      '3:1@0',
      '3:1 ,2',
      '3:1;2',
      '10001:1',
      `9000:${'1,'.repeat(MAX_PAGE_CHANGES_LENGTH)}2`,
    ]) {
      expect(parsePageChanges(text), text.slice(0, 20)).toBeNull();
    }
  });

  it('come with the PDF they were made from, or not at all', () => {
    const upload = { 'content-length': '10', 'x-content-sha256': 'A'.repeat(64) };
    expect(PdfUploadHeadersSchema.parse({ ...upload, host: 'example.test' })).toEqual({
      'content-length': 10,
      'x-content-sha256': 'a'.repeat(64),
    });
    expect(
      PdfUploadHeadersSchema.parse({
        ...upload,
        'x-base-sha256': 'B'.repeat(64),
        'x-page-changes': '2:2,1',
      }),
    ).toMatchObject({
      'x-base-sha256': 'b'.repeat(64),
      'x-page-changes': { pageCount: 2, pages: [kept(2), kept(1)] },
    });
    for (const headers of [
      { 'x-page-changes': '2:2,1' },
      { 'x-base-sha256': 'b'.repeat(64) },
      { 'x-base-sha256': 'b'.repeat(64), 'x-page-changes': '2:3' },
      { 'x-base-sha256': 'no', 'x-page-changes': '2:2,1' },
    ]) {
      expect(PdfUploadHeadersSchema.safeParse({ ...upload, ...headers }).success).toBe(false);
    }
  });
});
