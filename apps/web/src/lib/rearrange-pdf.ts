import type { KeptPage, PageTurn } from '@scanova/contracts/page-changes';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { readScanPdf, writeScanPdf, type ScanPage } from './scan-pdf';
import { withPageRotations } from './turn-pages';
import type { OpenPdf } from './unlock-pdf';

/** A picture of a page, turned clockwise. The browser's canvas does it; tests do without one. */
export type TurnPicture = (page: ScanPage, turn: Exclude<PageTurn, 0>) => Promise<ScanPage>;

/**
 * The PDF with its pages rearranged: those named, in this order, turned as said. A scan
 * stays a scan, with the pictures of all pages that are not turned untouched; any other
 * PDF keeps its text, links and fields.
 */
export async function rearrangedPdf(
  pdf: PDFDocumentProxy,
  file: Uint8Array<ArrayBuffer>,
  pages: readonly KeptPage[],
  tools: { readonly open: OpenPdf; readonly turnPicture: TurnPicture },
): Promise<Uint8Array<ArrayBuffer>> {
  const scan = readScanPdf(file);
  if (
    scan !== null &&
    scan.pages.length === pdf.numPages &&
    // A canvas has no print colours: such a page is turned the way other PDFs are.
    pages.every(({ from, turn }) => turn === 0 || scan.pages[from - 1]!.components !== 4)
  ) {
    const turned = await inTurn(pages, ({ from, turn }) => {
      const page = scan.pages[from - 1]!;
      return turn === 0 ? page : tools.turnPicture(page, turn);
    });
    const result = writeScanPdf({ info: scan.info, pages: turned });
    // The pictures themselves were turned.
    await check(pdf, result, pages, tools.open, () => 0);
    return result;
  }
  const result = await extracted(pdf, pages, tools.open);
  await check(pdf, result, pages, tools.open, (before, turn) => (before + turn) % 360);
  return result;
}

/** One after the other: a canvas for every page at once would need too much memory. */
async function inTurn<Item, Result>(
  items: readonly Item[],
  work: (item: Item) => Result | Promise<Result>,
): Promise<Result[]> {
  const results: Result[] = [];
  for (const item of items) {
    results.push(await work(item));
  }
  return results;
}

async function extracted(
  pdf: PDFDocumentProxy,
  pages: readonly KeptPage[],
  open: OpenPdf,
): Promise<Uint8Array<ArrayBuffer>> {
  // pdf.js takes the pages in their old order and is told the new place of each.
  const places = pages.map(({ from }, place) => ({ from, place })).sort((a, b) => a.from - b.from);
  const file = Uint8Array.from(
    await pdf.extractPages([
      {
        document: null,
        includePages: places.map(({ from }) => from - 1),
        pageIndices: places.map(({ place }) => place),
      },
    ]),
  );
  if (pages.every(({ turn }) => turn === 0)) {
    return file;
  }
  const written = await open(file.slice());
  try {
    const rotations = new Map<number, number>();
    for (const [place, { turn }] of pages.entries()) {
      if (turn !== 0) {
        const page = await written.getPage(place + 1);
        if (page.ref === null) {
          throw new Error('A page has no object of its own.');
        }
        rotations.set(page.ref.num, (page.rotate + turn) % 360);
      }
    }
    return withPageRotations(file, rotations);
  } finally {
    await written.loadingTask.destroy();
  }
}

/** Opens the result before it takes the place of the document: every page there, and turned as asked. */
async function check(
  before: PDFDocumentProxy,
  file: Uint8Array<ArrayBuffer>,
  pages: readonly KeptPage[],
  open: OpenPdf,
  rotation: (before: number, turn: PageTurn) => number,
): Promise<void> {
  const after = await open(file.slice());
  try {
    if (after.numPages !== pages.length) {
      throw new Error('Pages were lost while the PDF was written.');
    }
    for (const [place, { from, turn }] of pages.entries()) {
      const [was, is] = await Promise.all([before.getPage(from), after.getPage(place + 1)]);
      const [old, now] = [was.getViewport({ scale: 1 }), is.getViewport({ scale: 1 })];
      const [width, height] = turn % 180 === 0 ? [old.width, old.height] : [old.height, old.width];
      // Proportions, not sizes: a picture's page is written anew and may differ by a hair.
      if (
        is.rotate !== rotation(was.rotate, turn) ||
        Math.abs(now.width / now.height / (width / height) - 1) > 0.01
      ) {
        throw new Error('A page did not come out as asked.');
      }
      was.cleanup();
      is.cleanup();
    }
  } finally {
    await after.loadingTask.destroy();
  }
}
