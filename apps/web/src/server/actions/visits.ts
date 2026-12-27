'use server';

import type { ActionResult } from '@/lib/action-result';
import { OpenLinkInputSchema } from '@/lib/validation';
import { getApi } from '../api/instance';
import { requestInfo } from '../request';
import { writeVisit } from '../session/visit';
import { describeFailure, invalid, ok } from './support';

/**
 * Opens a link for someone who needs no account: exchanges the secret from the address,
 * and the password if there is one, for a visit that is kept in a cookie of this browser.
 */
export async function openLink(input: unknown): Promise<ActionResult<null>> {
  const parsed = OpenLinkInputSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const info = await requestInfo();
  if (info.surface !== 'site') {
    return { ok: false, code: 'NOT_FOUND', message: 'Not found.' };
  }
  const { id, ...request } = parsed.data;
  const result = await getApi().visits.open({ clientIp: info.clientIp }, id, request);
  if (!result.ok) {
    return describeFailure(result, 'open-link');
  }
  await writeVisit(id, result.data, info);
  return ok(null);
}
