import type { ActionResult } from '@/lib/action-result';
import { pluralize } from '@/lib/format';
import { DOCUMENTS_PER_CHANGE, type DocumentChange } from '@/lib/validation';
import { deleteDocuments, updateDocuments, type SeveralResult } from '@/server/actions/documents';

/** Changes each document as asked, in requests of a bounded size, one after the other. */
export async function changeDocuments(
  changes: readonly DocumentChange[],
): Promise<ActionResult<null>> {
  return inBatches(changes, updateDocuments);
}

export async function deleteDocumentsForGood(ids: readonly string[]): Promise<ActionResult<null>> {
  return inBatches(ids, deleteDocuments);
}

async function inBatches<Item>(
  items: readonly Item[],
  send: (batch: Item[]) => Promise<ActionResult<SeveralResult>>,
): Promise<ActionResult<null>> {
  let failed = 0;
  for (let start = 0; start < items.length; start += DOCUMENTS_PER_CHANGE) {
    const batch = items.slice(start, start + DOCUMENTS_PER_CHANGE);
    const result = await send(batch);
    if (!result.ok) {
      // Nothing of this batch worked: the rest would fare no better (offline, signed out).
      return start === 0 ? result : incomplete(items.length - start + failed, items.length);
    }
    failed += result.data.failed.length;
  }
  return failed === 0 ? { ok: true, data: null } : incomplete(failed, items.length);
}

function incomplete(failed: number, total: number): ActionResult<never> {
  return {
    ok: false,
    code: 'INCOMPLETE',
    message: `${failed.toLocaleString('en-US')} of ${pluralize(total, 'document')} could not be changed. Try again.`,
  };
}
