import { DocumentSchema, MAX_TITLE_LENGTH, type Document } from '@scanova/contracts/documents';
import { ErrorEnvelopeSchema } from '@scanova/contracts/envelope';
import { z } from 'zod';

/** What the file chooser offers. What a file really is, is decided when it is read. */
export const UPLOAD_ACCEPT = 'application/pdf,image/*,.pdf';

/** A file that cannot be uploaded, with the reason in words for the person who chose it. */
export class UploadError extends Error {
  public constructor(
    message: string,
    public readonly options: {
      /** The server is busy: worth trying again by itself after this long. */
      readonly retryAfterSeconds?: number;
      readonly sessionEnded?: boolean;
      /** The PDF is locked: it can be uploaded once its password is typed. */
      readonly needsPassword?: boolean;
      /** The document is not the one this file was made from any more. */
      readonly documentChanged?: boolean;
    } = {},
  ) {
    super(message);
    this.name = 'UploadError';
  }
}

export interface PreparedUpload {
  readonly title: string;
  readonly pageCount: number;
  readonly capturedAt: string;
  readonly bytes: Uint8Array<ArrayBuffer>;
  readonly sha256Hex: string;
}

/** What is sent: a new document's file, or a stored one with its pages rearranged. */
export interface OutgoingFile extends Pick<PreparedUpload, 'bytes' | 'sha256Hex'> {
  /** The PDF it was made from, and how (`formatPageChanges`). */
  readonly madeFrom?: { readonly sha256Hex: string; readonly changes: string };
}

const PICTURE_NAME = /\.(?:jpe?g|png|webp|gif|bmp|avif|hei[cf])$/iu;

/** By type, or by name where the system does not know the type. Null: not something Scanova keeps. */
export function uploadKind(file: {
  readonly name: string;
  readonly type: string;
}): 'pdf' | 'picture' | null {
  const type = file.type.toLowerCase();
  if (type === 'application/pdf' || (type === '' && /\.pdf$/iu.test(file.name))) {
    return 'pdf';
  }
  // An SVG is a drawing program, not a picture: it can hold scripts and has no size of its own.
  if (type.startsWith('image/') && !type.startsWith('image/svg')) {
    return 'picture';
  }
  return type === '' && PICTURE_NAME.test(file.name) ? 'picture' : null;
}

/** "Rent contract.pdf" becomes "Rent contract". */
export function titleFromFileName(name: string): string {
  const base = name
    .normalize('NFC')
    .replace(/\.[A-Za-z0-9]{1,5}$/u, '')
    .replace(/\p{Cc}+/gu, ' ')
    .replace(/\s+/gu, ' ')
    .trim();
  let title = '';
  for (const character of base) {
    if (title.length + character.length > MAX_TITLE_LENGTH) {
      break;
    }
    title += character;
  }
  return title.trim() === '' ? 'Document' : title.trim();
}

export async function sha256Hex(bytes: Uint8Array<ArrayBuffer>): Promise<string> {
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes));
  return Array.from(digest, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

const StoredSchema = z.object({ data: DocumentSchema });

const SESSION_ENDED = new Set(['UNAUTHENTICATED', 'SESSION_REVOKED', 'ACCOUNT_DISABLED']);

/** Reads the answer to an upload: the stored document, or an [UploadError]. */
export function readUploadAnswer(
  status: number,
  body: string,
  retryAfter: string | null,
): Document {
  let json: unknown = null;
  try {
    json = JSON.parse(body);
  } catch {
    // Not from the app but from something in between; judged by its status below.
  }
  if (status >= 200 && status < 300) {
    const stored = StoredSchema.safeParse(json);
    if (stored.success) {
      return stored.data.data;
    }
    throw new UploadError('Something went wrong. Try again.');
  }
  const failure = ErrorEnvelopeSchema.safeParse(json);
  if (!failure.success) {
    throw new UploadError(
      status === 413 ? 'The file is too large.' : 'Something went wrong. Try again.',
    );
  }
  const { code, message } = failure.data.error;
  if (code === 'RATE_LIMITED') {
    const seconds = Number(retryAfter);
    throw new UploadError('The server is busy with other uploads. Try again shortly.', {
      retryAfterSeconds: Number.isFinite(seconds) && seconds > 0 ? Math.min(seconds, 60) : 10,
    });
  }
  throw new UploadError(message, {
    sessionEnded: status === 401 || SESSION_ENDED.has(code),
    documentChanged: code === 'DOCUMENT_CHANGED',
  });
}
