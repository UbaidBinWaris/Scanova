/**
 * PDFs in the form the phone app writes them (`PdfWriter`): every page is one JPEG from
 * edge to edge, its bytes stored as they are. A phone takes the page pictures out of such
 * a file unchanged (`WrittenPdfImages`); from any other PDF it has to draw them anew,
 * which costs quality. So what was a scan stays one, whatever is done to it here.
 *
 * Both sides read the file line by line: change nothing here that `PdfWriter` does not do.
 */

/** Short side of A4 in PDF points (1/72 inch). */
const A4_SHORT_SIDE = 595.28;

/** What the phone app calls itself in its files, and knows them by (`PdfOrigin`). */
const PRODUCER = 'Scanova';

export interface ScanPage {
  readonly jpeg: Uint8Array<ArrayBuffer>;
  readonly width: number;
  readonly height: number;
  /** 1: grey, 3: colour, 4: print colours. */
  readonly components: number;
}

export interface ScanPdf {
  readonly pages: readonly ScanPage[];
  /** The file's own description (title, date), as it stands in it. */
  readonly info: string;
}

const COLOR_SPACES = new Map([
  ['/DeviceGray', 1],
  ['/DeviceRGB', 3],
  ['/DeviceCMYK', 4],
]);

/** Null for a PDF that was not written this way: its pages are more than pictures. */
export function readScanPdf(file: Uint8Array<ArrayBuffer>): ScanPdf | null {
  let position = 0;
  const line = (): string | null => {
    const end = file.indexOf(0x0a, position);
    if (end === -1) {
      return null;
    }
    // Only the beginning tells lines apart; the longest one, the list of pages, is not needed.
    const text = latin1(file.subarray(position, Math.min(end, position + 4096)));
    position = end + 1;
    return text;
  };
  /** The bytes of the stream whose dictionary was just read. */
  const stream = (dictionary: string): Uint8Array<ArrayBuffer> | null => {
    const length = Number(/\/Length (\d{1,10})/u.exec(dictionary)?.[1]);
    if (line() !== 'stream' || !(position + length <= file.length)) {
      return null;
    }
    const start = position;
    position += length;
    return file.subarray(start, position);
  };

  if (line()?.startsWith('%PDF-') !== true) {
    return null;
  }
  const pages: ScanPage[] = [];
  for (let text = line(); text !== null; text = line()) {
    if (text.startsWith('<< /Type /XObject /Subtype /Image ')) {
      const width = Number(/\/Width (\d{1,6}) /u.exec(text)?.[1]);
      const height = Number(/\/Height (\d{1,6}) /u.exec(text)?.[1]);
      const components = COLOR_SPACES.get(/\/ColorSpace (\/\w+)/u.exec(text)?.[1] ?? '');
      const jpeg = text.includes('/Filter /DCTDecode') ? stream(text) : null;
      if (jpeg === null || components === undefined || !(width > 0 && height > 0)) {
        return null;
      }
      pages.push({ jpeg, width, height, components });
    } else if (text.startsWith('<< /Length ')) {
      if (stream(text) === null) {
        return null;
      }
    } else if (text.startsWith('<< /Type /Pages /Count ')) {
      const count = Number(/^<< \/Type \/Pages \/Count (\d{1,7}) /u.exec(text)?.[1]);
      line(); // endobj
      line(); // 3 0 obj
      const info = line();
      return count === pages.length && info?.startsWith(`<< /Producer (${PRODUCER}) `) === true
        ? { pages, info }
        : null;
    }
  }
  return null;
}

/** The description of a new file. */
export function scanInfo(createdAt: Date): string {
  const digits = createdAt.toISOString().replace(/\D/gu, '').slice(0, 14);
  return `<< /Producer (${PRODUCER}) /CreationDate (D:${digits}Z) >>`;
}

export function writeScanPdf({ pages, info }: ScanPdf): Uint8Array<ArrayBuffer> {
  const encoder = new TextEncoder();
  const parts: Uint8Array[] = [];
  // Where each object starts, by its number; 1 to 3 are written last.
  const offsets: number[] = [];
  let length = 0;
  const write = (part: string | Uint8Array): void => {
    const bytes = typeof part === 'string' ? encoder.encode(part) : part;
    parts.push(bytes);
    length += bytes.length;
  };
  const object = (number: number, dictionary: string, data?: string | Uint8Array): void => {
    offsets[number] = length;
    write(`${number} 0 obj\n${dictionary}\n`);
    if (data !== undefined) {
      write('stream\n');
      write(data);
      write('\nendstream\n');
    }
    write('endobj\n');
  };

  write('%PDF-1.7\n');
  // Marks the file as binary for programs that would treat it as text.
  write(Uint8Array.of(0x25, 0xe2, 0xe3, 0xcf, 0xd3, 0x0a));
  const pageObjects: number[] = [];
  let next = 4;
  for (const page of pages) {
    const [image, content, sheet] = [next, next + 1, next + 2];
    next += 3;
    // The page takes the picture's proportions, its shorter side as wide as A4.
    const scale = A4_SHORT_SIDE / Math.min(page.width, page.height);
    const width = (page.width * scale).toFixed(2);
    const height = (page.height * scale).toFixed(2);
    const colorSpace =
      [...COLOR_SPACES].find(([, components]) => components === page.components)?.[0] ??
      '/DeviceRGB';
    // Print colours are stored inverted in JPEGs; this turns them back.
    const decode = page.components === 4 ? ' /Decode [1 0 1 0 1 0 1 0]' : '';
    object(
      image,
      `<< /Type /XObject /Subtype /Image /Width ${page.width} /Height ${page.height} ` +
        `/ColorSpace ${colorSpace} /BitsPerComponent 8 /Filter /DCTDecode${decode} ` +
        `/Length ${page.jpeg.length} >>`,
      page.jpeg,
    );
    const drawing = `q ${width} 0 0 ${height} 0 0 cm /Im0 Do Q\n`;
    object(content, `<< /Length ${drawing.length} >>`, drawing);
    object(
      sheet,
      `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${width} ${height}] ` +
        `/Resources << /XObject << /Im0 ${image} 0 R >> >> /Contents ${content} 0 R >>`,
    );
    pageObjects.push(sheet);
  }
  object(1, '<< /Type /Catalog /Pages 2 0 R >>');
  const kids = pageObjects.map((number) => `${number} 0 R`).join(' ');
  object(2, `<< /Type /Pages /Count ${pages.length} /Kids [${kids}] >>`);
  object(3, info);

  const table = length;
  const entries = Array.from(
    { length: next - 1 },
    (_, index) => `${String(offsets[index + 1]).padStart(10, '0')} 00000 n\r\n`,
  );
  write(`xref\n0 ${next}\n0000000000 65535 f\r\n${entries.join('')}`);
  write(`trailer\n<< /Size ${next} /Root 1 0 R /Info 3 0 R >>\nstartxref\n${table}\n%%EOF\n`);
  return joined(parts, length);
}

/** One byte is one character, whatever the bytes are. */
export function latin1(bytes: Uint8Array): string {
  let text = '';
  for (let start = 0; start < bytes.length; start += 8192) {
    text += String.fromCharCode(...bytes.subarray(start, start + 8192));
  }
  return text;
}

export function joined(parts: readonly Uint8Array[], length: number): Uint8Array<ArrayBuffer> {
  const file = new Uint8Array(length);
  let position = 0;
  for (const part of parts) {
    file.set(part, position);
    position += part.length;
  }
  return file;
}
