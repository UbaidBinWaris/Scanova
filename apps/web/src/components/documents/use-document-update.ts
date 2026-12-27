'use client';

import { useServerAction, type ServerActionRunner } from '@/components/providers/use-server-action';

/** For server actions that change documents: the lists, and the page of the document itself, follow. */
export function useDocumentUpdate(): ServerActionRunner {
  return useServerAction('documents');
}
