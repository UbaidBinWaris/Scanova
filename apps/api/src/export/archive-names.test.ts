import { describe, expect, it } from 'vitest';
import { ArchiveNames, safeName } from './archive-names.js';

// ArchiveNamesTest.kt has the same examples: the phone and the server name files alike.
describe('safeName', () => {
  it.each([
    ['Lease/2026: (signed)?', 'Lease 2026 (signed)'],
    ['  ..Invoice..  ', 'Invoice'],
    ['../../etc/passwd', 'etc passwd'],
    ['Line\nbreak\tand  spaces', 'Line break and spaces'],
    ['invoice\u202efdp.exe', 'invoice fdp.exe'],
    ['Miete 🏠 für März', 'Miete 🏠 für März'],
    ['CON', '_CON'],
    ['com1.2026', '_com1.2026'],
    ['Contract', 'Contract'],
  ])('turns %j into %j', (title, expected) => {
    expect(safeName(title, 'Document')).toBe(expected);
  });

  it.each(['', '///', '...', ' . ', '\ud800'])('uses the fallback for %j', (title) => {
    expect(safeName(title, 'Document')).toBe('Document');
  });

  it('shortens long titles without cutting a character in half', () => {
    expect(safeName('x'.repeat(300), 'Document')).toBe('x'.repeat(100));
    const house = safeName('🏠'.repeat(80), 'Document');
    expect(house).toBe('🏠'.repeat(50));
    expect(Buffer.byteLength(house)).toBe(200);
  });
});

describe('ArchiveNames', () => {
  it('files documents in folders and never gives a path twice', () => {
    const names = new ArchiveNames(['Documents.csv']);
    expect(names.pdf(null, 'Receipt')).toBe('Receipt.pdf');
    expect(names.pdf(null, 'receipt')).toBe('receipt (2).pdf');
    expect(names.pdf('Taxes', 'Receipt')).toBe('Taxes/Receipt.pdf');
    expect(names.pdf('Taxes', 'Receipt?')).toBe('Taxes/Receipt (2).pdf');
    expect(names.pdf('Taxes', 'Receipt')).toBe('Taxes/Receipt (3).pdf');
  });

  it('keeps folders apart that would become one on other computers', () => {
    const names = new ArchiveNames(['Documents.csv']);
    expect(names.pdf('Taxes', 'A')).toBe('Taxes/A.pdf');
    expect(names.pdf('taxes', 'A')).toBe('taxes (2)/A.pdf');
    expect(names.pdf('A/B', 'A')).toBe('A B/A.pdf');
    expect(names.pdf('A:B', 'A')).toBe('A B (2)/A.pdf');
    expect(names.pdf('Taxes', 'B')).toBe('Taxes/B.pdf');
  });

  it('leaves the names alone that the archive uses itself', () => {
    const names = new ArchiveNames(['Documents.csv']);
    expect(names.pdf('Documents.csv', 'A')).toBe('Documents.csv (2)/A.pdf');
  });
});
