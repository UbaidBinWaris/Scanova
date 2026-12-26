'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useRouter } from 'next/navigation';
import { useCallback, useTransition } from 'react';
import { useToast } from '@/components/ui/toast';
import type { ActionResult } from '@/lib/action-result';

/**
 * Runs a server action that changes a document, says how it went, and refreshes
 * whatever shows documents (the lists, and the page of the document itself).
 */
export function useDocumentUpdate(): {
  readonly pending: boolean;
  readonly run: (
    action: () => Promise<ActionResult<unknown>>,
    options: { readonly done: string; readonly onDone?: () => void },
  ) => void;
} {
  const router = useRouter();
  const queryClient = useQueryClient();
  const { notify } = useToast();
  const [pending, startTransition] = useTransition();
  const run = useCallback<ReturnType<typeof useDocumentUpdate>['run']>(
    (action, { done, onDone }) => {
      startTransition(async () => {
        const result = await action();
        // After a failure too: of several documents, some may have changed.
        await queryClient.invalidateQueries({ queryKey: ['documents'] });
        if (!result.ok) {
          notify(result.message);
          return;
        }
        notify(done);
        onDone?.();
        router.refresh();
      });
    },
    [notify, queryClient, router],
  );
  return { pending, run };
}
