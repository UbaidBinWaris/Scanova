import { readFile } from 'node:fs/promises';
import type { KeptPage } from '@scanova/contracts/page-changes';
import { beforeAll, describe, expect, it } from 'vitest';
import { rearrangedPdf, type TurnPicture } from './rearrange-pdf';
import { readScanPdf, scanInfo, writeScanPdf, type ScanPage } from './scan-pdf';
import { pdfJsForTests } from './test-pdfjs';
import { withPageRotations } from './turn-pages';
import { blankPdf, withoutPassword, type OpenPdf } from './unlock-pdf';

let open: OpenPdf;

beforeAll(async () => {
  open = await pdfJsForTests();
});

/** Three pages of 30 × 40, 64 × 48 (grey) and 21 × 57 pixels, written by the phone app's `PdfWriter`. */
function phoneScan(): Promise<Uint8Array<ArrayBuffer>> {
  return fixture('./fixtures/scan-from-phone.pdf');
}

async function fixture(name: string): Promise<Uint8Array<ArrayBuffer>> {
  return Uint8Array.from(await readFile(new URL(name, import.meta.url)));
}

const kept = (from: number, turn: KeptPage['turn'] = 0): KeptPage => ({ from, turn });

const noPicture: TurnPicture = () => Promise.reject(new Error('No page is to be turned.'));

async function rearranged(
  file: Uint8Array<ArrayBuffer>,
  pages: readonly KeptPage[],
  turnPicture: TurnPicture = noPicture,
): Promise<Uint8Array<ArrayBuffer>> {
  const pdf = await open(file.slice());
  try {
    return await rearrangedPdf(pdf, file, pages, { open, turnPicture });
  } finally {
    await pdf.loadingTask.destroy();
  }
}

/** The library's form of one page, and three blank ones after it. */
async function formAndBlanks(): Promise<Uint8Array<ArrayBuffer>> {
  const locked = await open(await fixture('./fixtures/form-locked.pdf'), 'blue tree');
  const form = await open(await withoutPassword(locked, open));
  const blank = { document: blankPdf() };
  return Uint8Array.from(await form.extractPages([{ document: null }, blank, blank, blank]));
}

async function textOf(file: Uint8Array, page: number): Promise<string> {
  const { items } = await (await (await open(file.slice())).getPage(page)).getTextContent();
  return items.map((item) => ('str' in item ? item.str : '')).join('|');
}

describe('a scan', () => {
  it('is read and written exactly as the phone does it', async () => {
    const file = await phoneScan();
    const scan = readScanPdf(file);
    expect(scan?.pages.map(({ width, height, components }) => [width, height, components])).toEqual(
      [
        [30, 40, 3],
        [64, 48, 1],
        [21, 57, 3],
      ],
    );
    expect(Buffer.from(writeScanPdf(scan!)).equals(Buffer.from(file))).toBe(true);
  });

  it('keeps the pictures of its pages untouched in their new order', async () => {
    const file = await phoneScan();
    const result = await rearranged(file, [kept(3), kept(1)]);
    const before = readScanPdf(file)!;
    const after = readScanPdf(result)!;
    expect(after.info).toBe(before.info);
    expect(after.pages).toEqual([before.pages[2], before.pages[0]]);
    // The phone's side of this is WrittenPdfImagesTest, which reads this very file.
    const onThePhone = await fixture(
      '../../../android/core/data/src/test/resources/scan-rearranged-on-the-web.pdf',
    );
    expect(Buffer.from(result).equals(Buffer.from(onThePhone))).toBe(true);
  });

  it('gets a new picture for a turned page only', async () => {
    const file = await phoneScan();
    const asked: [ScanPage, number][] = [];
    // Stands in for the canvas: any picture that lies down.
    const lying = readScanPdf(file)!.pages[1]!;
    const result = await rearranged(file, [kept(1, 90), kept(3)], (page, turn) => {
      asked.push([page, turn]);
      return Promise.resolve({ ...lying, height: 48, width: 64 });
    });
    const { pages } = readScanPdf(file)!;
    expect(asked).toEqual([[pages[0], 90]]);
    expect(readScanPdf(result)!.pages).toEqual([lying, pages[2]]);
  });

  it('is not saved when a picture comes out the wrong way round', async () => {
    await expect(
      rearranged(await phoneScan(), [kept(1, 90)], (page) => Promise.resolve(page)),
    ).rejects.toThrow('did not come out as asked');
  });

  it('is told apart from any other PDF', async () => {
    const file = await phoneScan();
    expect(readScanPdf(blankPdf())).toBeNull();
    expect(readScanPdf(await formAndBlanks())).toBeNull();
    // Cut off, or with more pages said than there are.
    expect(readScanPdf(file.slice(0, 2000))).toBeNull();
    const text = Buffer.from(file).toString('latin1');
    for (const [found, instead] of [
      ['/Pages /Count 3', '/Pages /Count 4'],
      ['(Scanova)', '(Another)'],
      ['/Filter /DCTDecode', '/Filter /JPXDecode'],
    ] as const) {
      const changed = Uint8Array.from(Buffer.from(text.replace(found, instead), 'latin1'));
      expect(readScanPdf(changed), instead).toBeNull();
    }
  });

  it('can be a single picture from the web', async () => {
    const jpeg = Uint8Array.of(0xff, 0xd8, 0xff, 0x0a, 0x0d, 0xd9);
    const page = { jpeg, width: 3000, height: 4000, components: 3 };
    const info = scanInfo(new Date('2026-11-16T10:00:00.000Z'));
    const file = writeScanPdf({ pages: [page], info });
    const text = Buffer.from(file).toString('latin1');
    expect(info).toBe('<< /Producer (Scanova) /CreationDate (D:20261116100000Z) >>');
    // The short side is A4's.
    expect(text).toContain('/MediaBox [0 0 595.28 793.71]');
    expect(readScanPdf(file)).toEqual({ pages: [page], info });
    expect((await open(file)).numPages).toBe(1);
  });
});

describe('any other PDF', () => {
  it('keeps text and form fields, and is turned without a picture', async () => {
    const file = await formAndBlanks();
    const result = await rearranged(file, [kept(4), kept(2, 180), kept(1, 270)]);
    const pdf = await open(result.slice());
    const rotations = [];
    for (let page = 1; page <= pdf.numPages; page += 1) {
      rotations.push((await pdf.getPage(page)).rotate);
    }
    expect(rotations).toEqual([0, 180, 270]);
    expect(await textOf(result, 3)).toContain('Library membership form');
    expect([...(await pdf.getFieldObjects())!.keys()]).toContain('address');

    // Turned further next time, from where it is.
    const again = await open(await rearranged(result, [kept(3, 90), kept(2, 90)]));
    expect((await again.getPage(1)).rotate).toBe(0);
    expect((await again.getPage(2)).rotate).toBe(270);
  });

  it('is turned only when its objects are where pdf.js puts them', async () => {
    const file = await formAndBlanks();
    const page = await (await open(file.slice())).getPage(1);
    const number = page.ref!.num;
    expect(() => withPageRotations(file, new Map([[number + 1, 90]]))).toThrow();
    expect(() => withPageRotations(blankPdf(), new Map([[3, 90]]))).toThrow('table of objects');
  });
});
