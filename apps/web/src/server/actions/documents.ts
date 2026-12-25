'use server';

import { UuidSchema } from '@scanova/contracts/common';
import type { Document, UpdateDocumentRequest } from '@scanova/contracts/documents';
import type { ActionResult } from '@/lib/action-result';
import {
  CreateDocumentInputSchema,
  DocumentFavoriteInputSchema,
  DocumentFolderInputSchema,
  DocumentTagsInputSchema,
  DocumentTrashedInputSchema,
  RenameDocumentSchema,
  normaliseTags,
} from '@/lib/validation';
import type { z } from 'zod';
import { getApi } from '../api/instance';
import { requireSession } from '../session/server';
import { fromApiFailure, invalid, ok } from './support';

/** Announces a document whose file the browser uploads next (`PUT /app/api/uploads/:id`). */
export async function createDocument(input: unknown): Promise<ActionResult<Document>> {
  const parsed = CreateDocumentInputSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('site');
  const result = await getApi().documents.create(context, parsed.data);
  return result.ok ? ok(result.data) : fromApiFailure(result, 'site', 'create-document');
}

export async function renameDocument(input: unknown): Promise<ActionResult<Document>> {
  const parsed = RenameDocumentSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('site');
  const result = await getApi().documents.update(context, parsed.data.id, {
    title: parsed.data.title,
  });
  return result.ok ? ok(result.data) : fromApiFailure(result, 'site', 'rename-document');
}

export async function setDocumentTags(input: unknown): Promise<ActionResult<Document>> {
  const candidate =
    typeof input === 'object' && input !== null && Array.isArray((input as { tags?: unknown }).tags)
      ? { ...input, tags: normaliseTags((input as { tags: unknown[] }).tags.map(String)) }
      : input;
  const parsed = DocumentTagsInputSchema.safeParse(candidate);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('site');
  const result = await getApi().documents.update(context, parsed.data.id, {
    tags: parsed.data.tags,
  });
  return result.ok ? ok(result.data) : fromApiFailure(result, 'site', 'set-document-tags');
}

/** Checks `input`, then sends everything in it but the id as a change to that document. */
async function update<Input extends UpdateDocumentRequest & { id: string }>(
  schema: z.ZodType<Input>,
  input: unknown,
  name: string,
): Promise<ActionResult<Document>> {
  const parsed = schema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { id, ...change } = parsed.data;
  const { context } = await requireSession('site');
  const result = await getApi().documents.update(context, id, change);
  return result.ok ? ok(result.data) : fromApiFailure(result, 'site', name);
}

/** Files the document in a folder, or in none (`null`). */
export async function setDocumentFolder(input: unknown): Promise<ActionResult<Document>> {
  return update(DocumentFolderInputSchema, input, 'set-document-folder');
}

export async function setDocumentFavorite(input: unknown): Promise<ActionResult<Document>> {
  return update(DocumentFavoriteInputSchema, input, 'set-document-favorite');
}

/** Puts the document in the trash on every device, or restores it. */
export async function setDocumentTrashed(input: unknown): Promise<ActionResult<Document>> {
  return update(DocumentTrashedInputSchema, input, 'set-document-trashed');
}

/** Deletes the document for good, on every device. */
export async function deleteDocument(id: unknown): Promise<ActionResult<null>> {
  const parsed = UuidSchema.safeParse(id);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('site');
  const result = await getApi().documents.remove(context, parsed.data);
  return result.ok ? ok(null) : fromApiFailure(result, 'site', 'delete-document');
}
