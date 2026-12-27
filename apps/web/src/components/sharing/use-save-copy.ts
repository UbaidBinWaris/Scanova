'use client';

import type { FolderDocument } from '@scanova/contracts/sharing';
import { useState } from 'react';
import { useUploads } from '@/components/documents/uploads-provider';
import { useToast } from '@/components/ui/toast';
import { PATHS } from '@/lib/surface';

/**
 * Saves a copy of someone else's document in the member's own library: an ordinary upload
 * of the file, so it counts towards their storage and stays when the folder is gone.
 */
export function useSaveCopy(): {
  /** The document whose file is being fetched right now. */
  readonly fetching: string | null;
  readonly save: (document: FolderDocument, filesUrl: string) => Promise<void>;
} {
  const { queue } = useUploads();
  const { notify } = useToast();
  const [fetching, setFetching] = useState<string | null>(null);
  return {
    fetching,
    save: async (document, filesUrl) => {
      setFetching(document.id);
      try {
        const response = await fetch(`${filesUrl}/file`, {
          credentials: 'same-origin',
          cache: 'no-store',
        });
        if (response.status === 401) {
          window.location.assign(PATHS.site.expired);
          return;
        }
        if (!response.ok) {
          throw new Error(`HTTP ${response.status}`);
        }
        const file = new File([await response.arrayBuffer()], `${document.title}.pdf`, {
          type: 'application/pdf',
          lastModified: Date.parse(document.capturedAt),
        });
        queue.add([file], null);
      } catch {
        notify('The document could not be fetched. Try again.');
      } finally {
        setFetching(null);
      }
    },
  };
}
