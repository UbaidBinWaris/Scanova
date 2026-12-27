'use server';

import { IdParamSchema, type Success } from '@scanova/contracts/common';
import type {
  CreatedInvitation,
  InvitationPreview,
  SharedFolder,
  ShareLink,
} from '@scanova/contracts/sharing';
import type { z } from 'zod';
import type { ActionResult } from '@/lib/action-result';
import {
  CreateLinkInputSchema,
  FolderDocumentInputSchema,
  FolderDocumentsInputSchema,
  FolderInvitationInputSchema,
  FolderMemberInputSchema,
  FolderNameInputSchema,
  InvitationInputSchema,
  InviteInputSchema,
  RenameFolderInputSchema,
} from '@/lib/validation';
import type { ApiResult, CallContext } from '../api/client';
import { getApi } from '../api/instance';
import { requireSession } from '../session/server';
import { fromApiFailure, invalid, ok } from './support';

/** Checks the input and the session, then makes one call for the member. */
async function call<Input, Output>(
  schema: z.ZodType<Input>,
  input: unknown,
  name: string,
  send: (context: CallContext, input: Input) => Promise<ApiResult<Output>>,
): Promise<ActionResult<Output>> {
  const parsed = schema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('site');
  const result = await send(context, parsed.data);
  return result.ok ? ok(result.data) : fromApiFailure(result, 'site', name);
}

export async function createLink(input: unknown): Promise<ActionResult<ShareLink>> {
  return call(CreateLinkInputSchema, input, 'create-link', (context, request) =>
    getApi().links.create(context, request),
  );
}

/** The link stops working at once, for people who have it open as well. */
export async function endLink(input: unknown): Promise<ActionResult<Success>> {
  return call(IdParamSchema, input, 'end-link', (context, { id }) =>
    getApi().links.end(context, id),
  );
}

export async function createSharedFolder(input: unknown): Promise<ActionResult<SharedFolder>> {
  return call(FolderNameInputSchema, input, 'create-shared-folder', (context, { name }) =>
    getApi().sharedFolders.create(context, name),
  );
}

export async function renameSharedFolder(input: unknown): Promise<ActionResult<SharedFolder>> {
  return call(RenameFolderInputSchema, input, 'rename-shared-folder', (context, { id, name }) =>
    getApi().sharedFolders.rename(context, id, name),
  );
}

/** Nobody loses a document: each one stays in its owner's library. */
export async function deleteSharedFolder(input: unknown): Promise<ActionResult<Success>> {
  return call(IdParamSchema, input, 'delete-shared-folder', (context, { id }) =>
    getApi().sharedFolders.remove(context, id),
  );
}

export async function leaveSharedFolder(input: unknown): Promise<ActionResult<Success>> {
  return call(IdParamSchema, input, 'leave-shared-folder', (context, { id }) =>
    getApi().sharedFolders.leave(context, id),
  );
}

export async function removeFolderMember(input: unknown): Promise<ActionResult<Success>> {
  return call(FolderMemberInputSchema, input, 'remove-member', (context, { id, memberId }) =>
    getApi().sharedFolders.removeMember(context, id, memberId),
  );
}

/** The answer holds the invitation's address. It is shown once: the server keeps only a hash. */
export async function inviteToFolder(input: unknown): Promise<ActionResult<CreatedInvitation>> {
  return call(InviteInputSchema, input, 'invite', (context, { id, role }) =>
    getApi().sharedFolders.invite(context, id, { role }),
  );
}

export async function withdrawInvitation(input: unknown): Promise<ActionResult<Success>> {
  return call(
    FolderInvitationInputSchema,
    input,
    'withdraw-invitation',
    (context, { id, invitationId }) =>
      getApi().sharedFolders.withdrawInvitation(context, id, invitationId),
  );
}

export async function addToSharedFolder(input: unknown): Promise<ActionResult<Success>> {
  return call(FolderDocumentsInputSchema, input, 'add-to-folder', (context, { id, documentIds }) =>
    getApi().sharedFolders.addDocuments(context, id, documentIds),
  );
}

export async function removeFromSharedFolder(input: unknown): Promise<ActionResult<Success>> {
  return call(
    FolderDocumentInputSchema,
    input,
    'remove-from-folder',
    (context, { id, documentId }) => getApi().sharedFolders.removeDocument(context, id, documentId),
  );
}

export async function lookAtInvitation(input: unknown): Promise<ActionResult<InvitationPreview>> {
  return call(InvitationInputSchema, input, 'look-at-invitation', (context, { id, secret }) =>
    getApi().invitations.look(context, id, secret),
  );
}

export async function acceptInvitation(input: unknown): Promise<ActionResult<SharedFolder>> {
  return call(InvitationInputSchema, input, 'accept-invitation', (context, { id, secret }) =>
    getApi().invitations.accept(context, id, secret),
  );
}
