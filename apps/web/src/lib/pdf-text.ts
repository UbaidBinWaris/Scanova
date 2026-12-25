import type { PDFDocumentProxy, PageViewport } from 'pdfjs-dist';
import type { TextItem } from 'pdfjs-dist/types/src/display/api';
import {
  toSearchablePage,
  type Measure,
  type PageBox,
  type SearchablePage,
  type TextRun,
} from './text-search';

/** How far letters such as "g" reach below the line, as a part of the text height. */
const DESCENT = 0.2;

/** The text of every page with its position, as the PDF itself has it (nothing is recognised here). */
export async function readPdfText(pdf: PDFDocumentProxy): Promise<SearchablePage[]> {
  const pages: SearchablePage[] = [];
  const measure = proportionalMeasure();
  for (let number = 1; number <= pdf.numPages; number += 1) {
    const page = await pdf.getPage(number);
    const viewport = page.getViewport({ scale: 1 });
    const { items } = await page.getTextContent();
    const runs = items
      .filter((item): item is TextItem => 'str' in item)
      .map((item): TextRun => ({
        text: item.str,
        box: boxOf(item, viewport),
        endsLine: item.hasEOL,
      }));
    pages.push(toSearchablePage(runs, measure));
  }
  return pages;
}

/**
 * Letter widths of an ordinary font. A recognised line is one run without a font of its
 * own, and in print an "i" is much narrower than an "m": close enough to mark a word in it.
 */
function proportionalMeasure(): Measure | undefined {
  const context = document.createElement('canvas').getContext('2d');
  if (context === null) {
    return undefined;
  }
  context.font = '100px Arial, Helvetica, sans-serif';
  return (text) => context.measureText(text).width;
}

/** The upright rectangle around a piece of text, also when the page or the text is turned. */
function boxOf(item: TextItem, viewport: PageViewport): PageBox {
  const [a = 0, b = 0, c = 0, d = 0, x = 0, y = 0] = item.transform as number[];
  const along = unit(a, b);
  const up = unit(c, d);
  const corners = [0, item.width].flatMap((right) =>
    [-DESCENT * item.height, item.height].map(
      (rise) =>
        viewport.convertToViewportPoint(
          x + along.x * right + up.x * rise,
          y + along.y * right + up.y * rise,
        ) as [number, number],
    ),
  );
  const xs = corners.map(([across]) => across / viewport.width);
  const ys = corners.map(([, down]) => down / viewport.height);
  const left = Math.min(...xs);
  const top = Math.min(...ys);
  return { left, top, width: Math.max(...xs) - left, height: Math.max(...ys) - top };
}

function unit(x: number, y: number): { x: number; y: number } {
  const length = Math.hypot(x, y);
  return length === 0 ? { x: 0, y: 0 } : { x: x / length, y: y / length };
}
