import { describe, expect, it } from 'vitest';
import {
  CreateLinkRequestSchema,
  FolderDocumentSchema,
  LINK_DAYS_CHOICES,
  MAX_LINK_DAYS,
  MAX_LINK_DOCUMENTS,
  OpenLinkRequestSchema,
  SharedFolderNameRequestSchema,
  VISIT_HEADER,
  VisibleDocumentSchema,
  VisitHeadersSchema,
} from './sharing.js';

const ID = '0f8fad5b-d9cb-469f-a165-70867728950e';

describe('links', () => {
  it('need an end date and at least one document', () => {
    const valid = { documentIds: [ID], days: 7 };
    expect(CreateLinkRequestSchema.safeParse(valid).success).toBe(true);
    for (const days of LINK_DAYS_CHOICES) {
      expect(CreateLinkRequestSchema.safeParse({ ...valid, days }).success).toBe(true);
    }
    for (const wrong of [
      { documentIds: [ID] },
      { ...valid, days: 0 },
      { ...valid, days: MAX_LINK_DAYS + 1 },
      { ...valid, days: 1.5 },
      { ...valid, documentIds: [] },
      { ...valid, documentIds: Array.from({ length: MAX_LINK_DOCUMENTS + 1 }, () => ID) },
      { ...valid, password: 'short' },
    ]) {
      expect(CreateLinkRequestSchema.safeParse(wrong).success).toBe(false);
    }
  });

  it('refuse a secret that was cut off when it was copied', () => {
    const secret = 'A'.repeat(22);
    expect(OpenLinkRequestSchema.safeParse({ secret }).success).toBe(true);
    expect(OpenLinkRequestSchema.safeParse({ secret: secret.slice(1) }).success).toBe(false);
    expect(OpenLinkRequestSchema.safeParse({ secret: `${secret.slice(1)}%` }).success).toBe(false);
  });

  it('take the token of a visit from its header only in the right shape', () => {
    expect(VisitHeadersSchema.safeParse({ [VISIT_HEADER]: 'a'.repeat(43) }).success).toBe(true);
    expect(VisitHeadersSchema.safeParse({ [VISIT_HEADER]: 'a'.repeat(42) }).success).toBe(false);
    expect(VisitHeadersSchema.safeParse({}).success).toBe(false);
  });
});

describe('what others see of a document', () => {
  it('never includes the note, the tags, the reminder or the folder', () => {
    const seen = [
      ...Object.keys(VisibleDocumentSchema.shape),
      ...Object.keys(FolderDocumentSchema.shape),
    ];
    for (const own of ['note', 'tags', 'reminder', 'folder', 'favorite', 'text']) {
      expect(seen).not.toContain(own);
    }
  });
});

describe('shared folders', () => {
  it('have a name that is more than spaces', () => {
    expect(SharedFolderNameRequestSchema.parse({ name: '  Our home ' })).toEqual({
      name: 'Our home',
    });
    expect(SharedFolderNameRequestSchema.safeParse({ name: '   ' }).success).toBe(false);
    expect(SharedFolderNameRequestSchema.safeParse({ name: 'x'.repeat(81) }).success).toBe(false);
  });
});
