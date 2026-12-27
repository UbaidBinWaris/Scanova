import { MAX_PAGE_COUNT } from '@scanova/contracts/documents';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { formatBytes } from './format';
import { openPdf } from './pdf';
import { scanInfo, writeScanPdf } from './scan-pdf';
import { withoutPassword } from './unlock-pdf';
import {
  sha256Hex,
  titleFromFileName,
  UploadError,
  uploadKind,
  type PreparedUpload,
} from './upload';

/** Longest side of a picture: enough to print A4 at 300 dpi, and within what phone browsers can draw. */
const MAX_PICTURE_SIDE = 4096;
const PICTURE_QUALITY = 0.92;

/**
 * Reads a chosen file (in the browser only) and makes it ready to send: a PDF as it
 * is, a locked one without its [password], a picture as a PDF of one page. Throws an
 * [UploadError] that says what is wrong.
 */
export async function prepareUpload(
  file: File,
  maxBytes: number,
  password?: string,
): Promise<PreparedUpload> {
  const kind = uploadKind(file);
  if (kind === null) {
    throw new UploadError('Only PDF files and pictures can be uploaded.');
  }
  if (kind === 'pdf' && file.size > maxBytes) {
    throw tooLarge(maxBytes);
  }
  const { bytes, pageCount } =
    kind === 'pdf'
      ? await readPdf(await readFile(file), password)
      : { bytes: await pictureAsPdf(file), pageCount: 1 };
  if (bytes.length > maxBytes) {
    throw tooLarge(maxBytes);
  }
  return {
    title: titleFromFileName(file.name),
    pageCount,
    capturedAt: new Date(Math.min(file.lastModified, Date.now())).toISOString(),
    bytes,
    sha256Hex: await sha256Hex(bytes),
  };
}

function tooLarge(maxBytes: number): UploadError {
  return new UploadError(`This file is too large. Files can be up to ${formatBytes(maxBytes)}.`);
}

async function readFile(file: File): Promise<Uint8Array<ArrayBuffer>> {
  try {
    return new Uint8Array(await file.arrayBuffer());
  } catch {
    // Also what a dropped folder ends in.
    throw new UploadError('This file could not be read. Choose it again.');
  }
}

/** Counts the pages, and takes the password off a PDF that needs one to be opened. */
async function readPdf(
  bytes: Uint8Array<ArrayBuffer>,
  password: string | undefined,
): Promise<{ bytes: Uint8Array<ArrayBuffer>; pageCount: number }> {
  const pdf = await openChosenPdf(bytes, password);
  try {
    const pageCount = pdf.numPages;
    if (pageCount > MAX_PAGE_COUNT) {
      throw new UploadError(
        `This PDF has too many pages. Up to ${MAX_PAGE_COUNT.toLocaleString('en-US')} are possible.`,
      );
    }
    if (password === undefined) {
      return { bytes, pageCount };
    }
    const unlocked = await withoutPassword(pdf, openPdf).catch(() => {
      throw new UploadError(
        'The password is right, but this browser could not unlock the PDF. Save a copy without the password, then upload that.',
      );
    });
    return { bytes: unlocked, pageCount };
  } finally {
    await pdf.loadingTask.destroy();
  }
}

async function openChosenPdf(
  bytes: Uint8Array<ArrayBuffer>,
  password: string | undefined,
): Promise<PDFDocumentProxy> {
  try {
    // A copy, because pdf.js moves the bytes it is given to its worker.
    return await openPdf(bytes.slice(), password);
  } catch (error) {
    if (error instanceof Error && error.name === 'PasswordException') {
      throw new UploadError(
        password === undefined
          ? 'This PDF is locked with a password.'
          : 'That is not the password of this PDF. Try again.',
        { needsPassword: true },
      );
    }
    throw new UploadError('This file is damaged or not a PDF.');
  }
}

/**
 * Drawn again rather than copied: that turns the picture the way its camera meant it,
 * reads every format the browser knows, and leaves out where the photo was taken.
 */
async function pictureAsPdf(file: File): Promise<Uint8Array<ArrayBuffer>> {
  let picture: ImageBitmap;
  try {
    picture = await createImageBitmap(file, { imageOrientation: 'from-image' });
  } catch {
    throw new UploadError(
      'This picture could not be opened. Save it as JPEG or PNG and try again.',
    );
  }
  const canvas = document.createElement('canvas');
  try {
    const scale = Math.min(1, MAX_PICTURE_SIDE / Math.max(picture.width, picture.height));
    canvas.width = Math.max(1, Math.round(picture.width * scale));
    canvas.height = Math.max(1, Math.round(picture.height * scale));
    const drawing = canvas.getContext('2d');
    if (drawing === null) {
      throw new UploadError('This browser could not convert the picture.');
    }
    // Paper is white: without this, see-through parts would turn black.
    drawing.fillStyle = '#ffffff';
    drawing.fillRect(0, 0, canvas.width, canvas.height);
    drawing.imageSmoothingQuality = 'high';
    drawing.drawImage(picture, 0, 0, canvas.width, canvas.height);
    const jpeg = await new Promise<Blob | null>((resolve) => {
      canvas.toBlob(resolve, 'image/jpeg', PICTURE_QUALITY);
    });
    if (jpeg === null) {
      throw new UploadError('This browser could not convert the picture.');
    }
    return writeScanPdf({
      pages: [
        {
          jpeg: new Uint8Array(await jpeg.arrayBuffer()),
          width: canvas.width,
          height: canvas.height,
          components: 3,
        },
      ],
      info: scanInfo(new Date()),
    });
  } finally {
    picture.close();
    canvas.width = 0;
    canvas.height = 0;
  }
}
