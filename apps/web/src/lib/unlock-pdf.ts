import type { PDFDocumentProxy } from 'pdfjs-dist';

export type OpenPdf = (data: Uint8Array, password?: string) => Promise<PDFDocumentProxy>;

/**
 * The PDF without its password: the same pages, text and form fields, written anew.
 * Happens where the PDF was opened, so the password goes nowhere.
 *
 * pdf.js keeps the lock when it rewrites one PDF, but a PDF put together from two has
 * none. So a blank page is added from a second PDF and taken off again. Both results
 * are opened without a password, which is also the proof that the lock is gone.
 */
export async function withoutPassword(
  pdf: PDFDocumentProxy,
  open: OpenPdf,
): Promise<Uint8Array<ArrayBuffer>> {
  const joined = await open(await pdf.extractPages([{ document: null }, { document: blankPdf() }]));
  try {
    const unlocked = Uint8Array.from(
      await joined.extractPages([{ document: null, excludePages: [pdf.numPages] }]),
    );
    const check = await open(unlocked.slice());
    try {
      if (check.numPages !== pdf.numPages) {
        throw new Error('Pages were lost while the password was taken off.');
      }
    } finally {
      await check.loadingTask.destroy();
    }
    return unlocked;
  } finally {
    await joined.loadingTask.destroy();
  }
}

/** The smallest PDF there is: one empty page. */
export function blankPdf(): Uint8Array<ArrayBuffer> {
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 10 10] >>',
  ];
  let file = '%PDF-1.4\n';
  let table = '0000000000 65535 f \n';
  objects.forEach((object, index) => {
    table += `${String(file.length).padStart(10, '0')} 00000 n \n`;
    file += `${index + 1} 0 obj\n${object}\nendobj\n`;
  });
  const size = objects.length + 1;
  const end = `trailer\n<< /Size ${size} /Root 1 0 R >>\nstartxref\n${file.length}\n%%EOF\n`;
  return new TextEncoder().encode(`${file}xref\n0 ${size}\n${table}${end}`);
}
