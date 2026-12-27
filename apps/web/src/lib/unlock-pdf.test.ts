import { readFile } from 'node:fs/promises';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { beforeAll, describe, expect, it } from 'vitest';
import { pdfJsForTests } from './test-pdfjs';
import { blankPdf, withoutPassword, type OpenPdf } from './unlock-pdf';

/** What the sample form was locked with. */
const PASSWORD = 'blue tree';

let open: OpenPdf;

beforeAll(async () => {
  open = await pdfJsForTests();
});

async function lockedForm(): Promise<Uint8Array> {
  return new Uint8Array(await readFile(new URL('./fixtures/form-locked.pdf', import.meta.url)));
}

async function firstPage(pdf: PDFDocumentProxy): Promise<string> {
  const { items } = await (await pdf.getPage(1)).getTextContent();
  return items.map((item) => ('str' in item ? item.str : '')).join('|');
}

describe('withoutPassword', () => {
  it('writes the same PDF, with its form fields, that opens without a password', async () => {
    await expect(open(await lockedForm())).rejects.toMatchObject({ name: 'PasswordException' });
    const locked = await open(await lockedForm(), PASSWORD);
    const bytes = await withoutPassword(locked, open);
    expect(new TextDecoder('latin1').decode(bytes)).not.toContain('/Encrypt');

    const unlocked = await open(bytes);
    expect(unlocked.numPages).toBe(locked.numPages);
    expect(await firstPage(unlocked)).toContain('Library membership form');
    expect(await firstPage(unlocked)).toBe(await firstPage(locked));
    const names = [...((await unlocked.getFieldObjects()) ?? new Map()).keys()];
    expect(names).toEqual([...((await locked.getFieldObjects()) ?? new Map()).keys()]);
    expect(names).toContain('address');
  });
});

describe('blankPdf', () => {
  it('is a sound PDF of one page', async () => {
    const pdf = await open(blankPdf());
    expect(pdf.numPages).toBe(1);
  });
});
