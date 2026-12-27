import { FIELDS } from './bindings.js';
import { blindIndexToken, tokenizeWords } from './blind-index.js';
import { CryptoError } from './errors.js';
import { decryptFieldToString, encryptField } from './field.js';
import { deriveFieldKey, type FieldBinding } from './hierarchy.js';

/** Upper bound of search tokens per document: keeps one huge OCR text from flooding the index. */
export const MAX_SEARCH_TOKENS_PER_DOCUMENT = 20_000;

export interface DocumentMetadata {
  readonly title: string;
  readonly tags: readonly string[];
  /** Null: not in a folder. */
  readonly folder: string | null;
  /** Null or empty: no note. */
  readonly note: string | null;
  /** The reminder as JSON text; null: none. */
  readonly reminder: string | null;
}

export interface SealedDocumentMetadata {
  readonly titleEnc: Buffer<ArrayBuffer>;
  readonly tagsEnc: Buffer<ArrayBuffer>;
  readonly folderEnc: Buffer<ArrayBuffer> | null;
  readonly noteEnc: Buffer<ArrayBuffer> | null;
  readonly reminderEnc: Buffer<ArrayBuffer> | null;
}

/**
 * Encrypts a document's title, tags, folder name, note and reminder under `HKDF(DOCUMENT key, "scanova/v1/field")`.
 * The derived key exists only for the duration of the call.
 */
export function sealDocumentMetadata(
  documentKey: Uint8Array,
  documentId: string,
  metadata: DocumentMetadata,
): SealedDocumentMetadata {
  const fieldKey = deriveFieldKey(documentKey);
  /** What the document does not have is stored as null, not as an encrypted nothing. */
  const optional = (binding: FieldBinding, value: string | null): Buffer<ArrayBuffer> | null =>
    value === null || value === '' ? null : encryptField(fieldKey, binding, value);
  try {
    return {
      titleEnc: encryptField(fieldKey, FIELDS.documentTitle(documentId), metadata.title),
      tagsEnc: encryptField(
        fieldKey,
        FIELDS.documentTags(documentId),
        JSON.stringify(metadata.tags),
      ),
      folderEnc: optional(FIELDS.documentFolder(documentId), metadata.folder),
      noteEnc: optional(FIELDS.documentNote(documentId), metadata.note),
      reminderEnc: optional(FIELDS.documentReminder(documentId), metadata.reminder),
    };
  } finally {
    fieldKey.fill(0);
  }
}

export function openDocumentMetadata(
  documentKey: Uint8Array,
  documentId: string,
  sealed: {
    readonly titleEnc: Uint8Array;
    readonly tagsEnc: Uint8Array;
    readonly folderEnc: Uint8Array | null;
    readonly noteEnc: Uint8Array | null;
    readonly reminderEnc: Uint8Array | null;
  },
): {
  title: string;
  tags: string[];
  folder: string | null;
  note: string | null;
  reminder: string | null;
} {
  const fieldKey = deriveFieldKey(documentKey);
  const optional = (binding: FieldBinding, value: Uint8Array | null): string | null =>
    value === null ? null : decryptFieldToString(fieldKey, binding, value);
  try {
    const tags: unknown = JSON.parse(
      decryptFieldToString(fieldKey, FIELDS.documentTags(documentId), sealed.tagsEnc),
    );
    if (!Array.isArray(tags) || !tags.every((tag): tag is string => typeof tag === 'string')) {
      throw new CryptoError('INVALID_FORMAT', 'Stored tags are not a list of strings.');
    }
    return {
      title: decryptFieldToString(fieldKey, FIELDS.documentTitle(documentId), sealed.titleEnc),
      tags,
      folder: optional(FIELDS.documentFolder(documentId), sealed.folderEnc),
      note: optional(FIELDS.documentNote(documentId), sealed.noteEnc),
      reminder: optional(FIELDS.documentReminder(documentId), sealed.reminderEnc),
    };
  } finally {
    fieldKey.fill(0);
  }
}

/** Only the title: what people a document is shared with may read of its metadata. */
export function openDocumentTitle(
  documentKey: Uint8Array,
  documentId: string,
  titleEnc: Uint8Array,
): string {
  const fieldKey = deriveFieldKey(documentKey);
  try {
    return decryptFieldToString(fieldKey, FIELDS.documentTitle(documentId), titleEnc);
  } finally {
    fieldKey.fill(0);
  }
}

/** Encrypts a document's OCR text under the same derived field key as its title. */
export function sealDocumentText(
  documentKey: Uint8Array,
  documentId: string,
  text: string,
): Buffer<ArrayBuffer> {
  const fieldKey = deriveFieldKey(documentKey);
  try {
    return encryptField(fieldKey, FIELDS.documentText(documentId), text);
  } finally {
    fieldKey.fill(0);
  }
}

export function openDocumentText(
  documentKey: Uint8Array,
  documentId: string,
  textEnc: Uint8Array,
): string {
  const fieldKey = deriveFieldKey(documentKey);
  try {
    return decryptFieldToString(fieldKey, FIELDS.documentText(documentId), textEnc);
  } finally {
    fieldKey.fill(0);
  }
}

/**
 * Encrypts the edit recipes (JSON text) of a document's pages under the same
 * derived field key as its title, each bound to its page id. One derivation for
 * the whole list.
 */
export function sealPageEdits(
  documentKey: Uint8Array,
  edits: readonly { readonly pageId: string; readonly json: string }[],
): Buffer<ArrayBuffer>[] {
  const fieldKey = deriveFieldKey(documentKey);
  try {
    return edits.map((edit) => encryptField(fieldKey, FIELDS.pageEdit(edit.pageId), edit.json));
  } finally {
    fieldKey.fill(0);
  }
}

/** Decrypts page recipes sealed by [sealPageEdits]; returns the JSON text of each. */
export function openPageEdits(
  documentKey: Uint8Array,
  sealed: readonly { readonly pageId: string; readonly editEnc: Uint8Array }[],
): string[] {
  const fieldKey = deriveFieldKey(documentKey);
  try {
    return sealed.map((entry) =>
      decryptFieldToString(fieldKey, FIELDS.pageEdit(entry.pageId), entry.editEnc),
    );
  } finally {
    fieldKey.fill(0);
  }
}

/**
 * The blind-index tokens of a document: one per distinct word of its title,
 * tags, note and text, keyed with the owner's INDEX key. The person's own words
 * come first, so they are always indexed even when a very long text hits the cap.
 */
export function documentSearchTokens(
  indexKey: Uint8Array,
  content: {
    readonly title: string;
    readonly tags: readonly string[];
    readonly note: string | null;
    readonly text: string | null;
  },
): Buffer<ArrayBuffer>[] {
  const words = tokenizeWords(
    [content.title, ...content.tags, content.note ?? '', content.text ?? ''].join('\n'),
  );
  return words
    .slice(0, MAX_SEARCH_TOKENS_PER_DOCUMENT)
    .map((word) => blindIndexToken(indexKey, word));
}

/** Tokens for the words of a search query. Every one of them must match (§7.3). */
export function querySearchTokens(indexKey: Uint8Array, query: string): Buffer<ArrayBuffer>[] {
  return tokenizeWords(query).map((word) => blindIndexToken(indexKey, word));
}
