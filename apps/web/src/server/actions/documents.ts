'use server';

import { UuidSchema } from '@scanova/contracts/common';
import type { Document, UpdateDocumentRequest } from '@scanova/contracts/documents';
import type { ActionResult } from '@/lib/action-result';
import {
  CreateDocumentInputSchema,
  DocumentFavoriteInputSchema,
  DocumentChangesSchema,
  DocumentIdsSchema,
  DocumentNoteInputSchema,
  DocumentReminderInputSchema,
  DocumentTagsInputSchema,
  DocumentTrashedInputSchema,
  RenameDocumentSchema,
  normaliseTags,
} from '@/lib/validation';
import type { z } from 'zod';
import type { ApiFailure, ApiResult, CallContext } from '../api/client';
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

/** The document as the server has it now, before a change that was made from its file is sent. */
export async function currentDocument(id: unknown): Promise<ActionResult<Document>> {
  const parsed = UuidSchema.safeParse(id);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('site');
  const result = await getApi().documents.get(context, parsed.data);
  return result.ok ? ok(result.data) : fromApiFailure(result, 'site', 'current-document');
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

/** Saves the note; an empty one takes it away. */
export async function setDocumentNote(input: unknown): Promise<ActionResult<Document>> {
  return update(DocumentNoteInputSchema, input, 'set-document-note');
}

/** Sets the reminder, or takes it away (`null`): that is also how one is marked as done. */
export async function setDocumentReminder(input: unknown): Promise<ActionResult<Document>> {
  return update(DocumentReminderInputSchema, input, 'set-document-reminder');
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

/** Which documents of a selection could not be changed. */
export interface SeveralResult {
  readonly failed: readonly string[];
}

/** Changes several documents, each in its own way (title, tags, folder, star, trash). */
export async function updateDocuments(input: unknown): Promise<ActionResult<SeveralResult>> {
  const parsed = DocumentChangesSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  return forEachDocument(parsed.data, 'update-documents', (context, { id, ...change }) =>
    getApi().documents.update(context, id, change),
  );
}

/** Deletes several documents for good, on every device. */
export async function deleteDocuments(ids: unknown): Promise<ActionResult<SeveralResult>> {
  const parsed = DocumentIdsSchema.safeParse(ids);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  return forEachDocument(
    parsed.data.map((id) => ({ id })),
    'delete-documents',
    (context, { id }) => getApi().documents.remove(context, id),
  );
}

/** How many of a selection the API works on at the same time. */
const AT_ONCE = 4;

/** One that fails does not stop the others. Only when nothing worked is the whole a failure. */
async function forEachDocument<Item extends { readonly id: string }>(
  items: readonly Item[],
  name: string,
  change: (context: CallContext, item: Item) => Promise<ApiResult<unknown>>,
): Promise<ActionResult<SeveralResult>> {
  const { context } = await requireSession('site');
  const waiting = [...items];
  const failures: { id: string; failure: ApiFailure }[] = [];
  const work = async (): Promise<void> => {
    for (let item = waiting.shift(); item !== undefined; item = waiting.shift()) {
      const result = await change(context, item);
      if (!result.ok) {
        failures.push({ id: item.id, failure: result });
      }
    }
  };
  await Promise.all(Array.from({ length: AT_ONCE }, work));
  const [first] = failures;
  return first !== undefined && failures.length === items.length
    ? fromApiFailure(first.failure, 'site', name)
    : ok({ failed: failures.map(({ id }) => id) });
}
