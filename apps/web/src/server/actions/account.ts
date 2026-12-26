'use server';

import { UuidSchema } from '@scanova/contracts/common';
import type { User } from '@scanova/contracts/auth';
import type { RecoveryCode } from '@scanova/contracts/me';
import { redirect } from 'next/navigation';
import type { ActionResult } from '@/lib/action-result';
import { PATHS } from '@/lib/surface';
import { CreateRecoveryCodeSchema, DeleteAccountSchema, UpdateNameSchema } from '@/lib/validation';
import { getApi } from '../api/instance';
import { requestInfo } from '../request';
import { clearSession, requireSession } from '../session/server';
import { fromApiFailure, invalid, ok } from './support';
import { signOut } from './auth';

export async function updateName(input: unknown): Promise<ActionResult<User>> {
  const parsed = UpdateNameSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const surface = (await requestInfo()).surface;
  const { context } = await requireSession(surface);
  const result = await getApi().me.updateName(context, parsed.data.name);
  return result.ok ? ok(result.data) : fromApiFailure(result, surface, 'update-name');
}

/** Makes a recovery code (members). It is shown once; the one before stops working. */
export async function createRecoveryCode(input: unknown): Promise<ActionResult<RecoveryCode>> {
  const parsed = CreateRecoveryCodeSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('site');
  const result = await getApi().me.createRecoveryCode(context, parsed.data.currentPassword);
  if (result.ok) {
    return ok(result.data);
  }
  return result.code === 'INVALID_CREDENTIALS'
    ? wrongPassword()
    : fromApiFailure(result, 'site', 'create-recovery-code');
}

/**
 * Deletes the member's own account: the API destroys the keys, so nothing in it can be read
 * again, and signs out every device. This browser is sent to the sign-in page.
 */
export async function deleteAccount(input: unknown): Promise<ActionResult<never>> {
  const parsed = DeleteAccountSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { info, context } = await requireSession('site');
  const result = await getApi().me.deleteAccount(context, parsed.data.currentPassword);
  if (!result.ok) {
    return result.code === 'INVALID_CREDENTIALS'
      ? wrongPassword()
      : fromApiFailure(result, 'site', 'delete-account');
  }
  await clearSession(info);
  redirect(`${PATHS.site.signIn}?deleted=1`);
}

function wrongPassword(): ActionResult<never> {
  return {
    ok: false,
    code: 'INVALID_CREDENTIALS',
    message: 'The password is incorrect.',
    fieldErrors: { currentPassword: 'The password is incorrect.' },
  };
}

/** Signs out one of this account's sessions; the current one means signing out here. */
export async function revokeSession(
  sessionId: unknown,
  current: boolean,
): Promise<ActionResult<null>> {
  const parsed = UuidSchema.safeParse(sessionId);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  if (current) {
    await signOut();
  }
  const surface = (await requestInfo()).surface;
  const { context } = await requireSession(surface);
  const result = await getApi().me.revokeSession(context, parsed.data);
  return result.ok ? ok(null) : fromApiFailure(result, surface, 'revoke-session');
}
