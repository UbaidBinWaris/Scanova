'use server';

import type { BackupCodes, TwoStepSetup } from '@scanova/contracts/two-step';
import type { ActionResult } from '@/lib/action-result';
import { ChangeTwoStepSchema, ConfirmTwoStepSchema, StartTwoStepSchema } from '@/lib/validation';
import type { ApiFailure } from '../api/client';
import { getApi } from '../api/instance';
import { requireSession } from '../session/server';
import { fromApiFailure, invalid, ok } from './support';

/*
 * An administrator's own two-step sign-in. What these answers carry (the key, the backup
 * codes) is shown once and stored nowhere: not in the cookie, not in a log.
 */

/** Makes a key for the authenticator app. Signing in changes only after `confirmTwoStep`. */
export async function startTwoStep(input: unknown): Promise<ActionResult<TwoStepSetup>> {
  const parsed = StartTwoStepSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('admin');
  const result = await getApi().admin.startTwoStep(context, parsed.data.currentPassword);
  return result.ok ? ok(result.data) : refused(result, 'start-two-step');
}

/** Turns it on with a first code; every other browser of this administrator is signed out. */
export async function confirmTwoStep(input: unknown): Promise<ActionResult<BackupCodes>> {
  const parsed = ConfirmTwoStepSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('admin');
  const result = await getApi().admin.confirmTwoStep(context, parsed.data.code);
  return result.ok ? ok(result.data) : refused(result, 'confirm-two-step');
}

export async function replaceBackupCodes(input: unknown): Promise<ActionResult<BackupCodes>> {
  const parsed = ChangeTwoStepSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('admin');
  const result = await getApi().admin.replaceBackupCodes(context, parsed.data);
  return result.ok ? ok(result.data) : refused(result, 'replace-backup-codes');
}

export async function turnOffTwoStep(input: unknown): Promise<ActionResult<null>> {
  const parsed = ChangeTwoStepSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const { context } = await requireSession('admin');
  const result = await getApi().admin.turnOffTwoStep(context, parsed.data);
  return result.ok ? ok(null) : refused(result, 'turn-off-two-step');
}

/** Puts the message at the field that was wrong. */
function refused(failure: ApiFailure, action: string): ActionResult<never> {
  if (failure.code === 'INVALID_CREDENTIALS') {
    const message = 'The password is incorrect.';
    return { ok: false, code: failure.code, message, fieldErrors: { currentPassword: message } };
  }
  if (failure.code === 'TWO_STEP_WRONG') {
    const { code, message } = failure;
    return { ok: false, code, message, fieldErrors: { code: message } };
  }
  return fromApiFailure(failure, 'admin', action);
}
