'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useRouter } from 'next/navigation';
import { useCallback, useTransition } from 'react';
import { useToast } from '@/components/ui/toast';
import type { ActionResult } from '@/lib/action-result';

export interface ServerActionOptions<T> {
  /** Said when it worked. */
  readonly done?: string;
  readonly onDone?: (data: T) => void;
  /** Shows the reason itself, e.g. inside a dialog. Otherwise it is a short message on the page. */
  readonly onFailed?: (message: string) => void;
}

export interface ServerActionRunner {
  readonly pending: boolean;
  readonly run: <T>(
    action: () => Promise<ActionResult<T>>,
    options: ServerActionOptions<T>,
  ) => void;
}

/**
 * Runs a server action, says how it went, and refreshes whatever shows the data: the
 * queries under `queryKey` (a constant, as it is a dependency) and the page itself.
 */
export function useServerAction(queryKey: string): ServerActionRunner {
  const router = useRouter();
  const queryClient = useQueryClient();
  const { notify } = useToast();
  const [pending, startTransition] = useTransition();
  const run = useCallback<ServerActionRunner['run']>(
    (action, { done, onDone, onFailed }) => {
      startTransition(async () => {
        const result = await action();
        // After a failure too: of several changes, some may have been made.
        await queryClient.invalidateQueries({ queryKey: [queryKey] });
        if (!result.ok) {
          (onFailed ?? notify)(result.message);
          return;
        }
        if (done !== undefined) {
          notify(done);
        }
        onDone?.(result.data);
        router.refresh();
      });
    },
    [notify, queryClient, queryKey, router],
  );
  return { pending, run };
}
