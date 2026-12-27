'use client';

import { useQueryClient, type QueryClient } from '@tanstack/react-query';
import {
  createContext,
  useContext,
  useEffect,
  useMemo,
  useState,
  useSyncExternalStore,
  type ReactNode,
} from 'react';
import { prepareUpload } from '@/lib/prepare-upload';
import { sendUpload } from '@/lib/send-upload';
import { PATHS } from '@/lib/surface';
import { UploadError } from '@/lib/upload';
import { UploadQueue, type UploadItem } from '@/lib/upload-queue';
import { createDocument, deleteDocument } from '@/server/actions/documents';

/** While many files are uploaded, the lists are refreshed at most this often. */
const REFRESH_EVERY_MS = 5000;

const NOTHING: readonly UploadItem[] = [];

interface Uploads {
  readonly queue: UploadQueue;
  readonly maxBytes: number;
}

const UploadsContext = createContext<Uploads | null>(null);

export function useUploads(): Uploads & { readonly items: readonly UploadItem[] } {
  const uploads = useContext(UploadsContext);
  if (uploads === null) {
    throw new Error('useUploads needs an UploadsProvider.');
  }
  const { queue } = uploads;
  const items = useSyncExternalStore(queue.subscribe, queue.getItems, () => NOTHING);
  return { ...uploads, items };
}

function browserQueue(queryClient: QueryClient, maxBytes: number): UploadQueue {
  let refreshedAt = 0;
  return new UploadQueue({
    prepare: (file, password) => prepareUpload(file, maxBytes, password),
    create: async (upload, folder) => {
      const result = await createDocument({
        id: crypto.randomUUID(),
        title: upload.title,
        pageCount: upload.pageCount,
        capturedAt: upload.capturedAt,
        folder,
      });
      if (!result.ok) {
        throw new UploadError(result.message);
      }
      return result.data.id;
    },
    send: sendUpload,
    discard: async (documentId) => {
      await deleteDocument(documentId);
    },
    stored: (remaining) => {
      const now = Date.now();
      if (remaining === 0 || now - refreshedAt >= REFRESH_EVERY_MS) {
        refreshedAt = now;
        void queryClient.invalidateQueries({ queryKey: ['documents'] });
      }
    },
    sessionEnded: () => {
      window.location.assign(PATHS.site.expired);
    },
    wait: (seconds) =>
      new Promise((resolve) => {
        window.setTimeout(resolve, seconds * 1000);
      }),
  });
}

/** Keeps uploads going while the person moves around in the portal, and warns before they are lost. */
export function UploadsProvider({
  maxBytes,
  children,
}: {
  /** The server's limit for one file. */
  maxBytes: number;
  children: ReactNode;
}): ReactNode {
  const queryClient = useQueryClient();
  const [queue] = useState(() => browserQueue(queryClient, maxBytes));
  const value = useMemo(() => ({ queue, maxBytes }), [queue, maxBytes]);

  useEffect(() => {
    const warn = (event: BeforeUnloadEvent): void => {
      if (queue.busy) {
        event.preventDefault();
      }
    };
    window.addEventListener('beforeunload', warn);
    return () => {
      window.removeEventListener('beforeunload', warn);
    };
  }, [queue]);

  return <UploadsContext.Provider value={value}>{children}</UploadsContext.Provider>;
}
