import type { Document } from '@scanova/contracts/documents';

/** A complete document for unit tests; name only what the test is about. */
export function testDocument(overrides: Partial<Document> = {}): Document {
  const at = '2026-12-25T00:00:00.000Z';
  return {
    id: '6f1d7c1e-2f3a-4b5c-8d9e-0a1b2c3d4e00',
    title: 'Document',
    tags: [],
    folder: null,
    favorite: false,
    private: false,
    note: '',
    reminder: null,
    pageCount: 1,
    sizeBytes: 1,
    contentSha256: null,
    status: 'READY',
    ocrStatus: 'DONE',
    hasSearchablePdf: false,
    hasPreview: false,
    capturedAt: at,
    createdAt: at,
    updatedAt: at,
    trashedAt: null,
    deletedAt: null,
    pagesUpdatedAt: null,
    ...overrides,
  };
}
