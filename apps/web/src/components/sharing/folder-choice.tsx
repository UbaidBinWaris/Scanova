'use client';

import {
  MAX_DOCUMENTS_PER_ADDITION,
  SharedFolderListSchema,
  type SharedFolder,
} from '@scanova/contracts/sharing';
import { useQuery } from '@tanstack/react-query';
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { useServerAction } from '@/components/providers/use-server-action';
import { Button, buttonClasses } from '@/components/ui/button';
import { Alert, Skeleton } from '@/components/ui/feedback';
import { UsersIcon } from '@/components/ui/icons';
import { fetchEnvelope } from '@/lib/client-api';
import { pluralize } from '@/lib/format';
import { canAdd } from '@/lib/sharing';
import { SHARED_PATH } from '@/lib/surface';
import { addToSharedFolder } from '@/server/actions/sharing';

/** Puts documents in one of the shared folders the member may add to. */
export function FolderChoice({
  documentIds,
  onAdded,
}: {
  documentIds: readonly string[];
  onAdded: () => void;
}): ReactNode {
  const { pending, run } = useServerAction('shared-folders');
  const [failed, setFailed] = useState<string | null>(null);
  const query = useQuery({
    queryKey: ['shared-folders'],
    queryFn: ({ signal }) =>
      fetchEnvelope('/app/api/shared-folders', SharedFolderListSchema, 'site', signal),
  });

  if (query.isPending) {
    return (
      <div className="flex flex-col gap-2" aria-busy="true" aria-label="Loading shared folders">
        <Skeleton className="h-11 w-full" />
        <Skeleton className="h-11 w-full" />
      </div>
    );
  }
  if (query.isError) {
    return (
      <div className="flex flex-col items-start gap-4">
        <Alert title="The shared folders could not be loaded">{query.error.message}</Alert>
        <Button variant="secondary" onClick={() => void query.refetch()}>
          Try again
        </Button>
      </div>
    );
  }
  const folders = query.data.data.filter(canAdd);
  if (folders.length === 0) {
    return (
      <div className="flex flex-col items-start gap-4">
        <p className="text-sm text-muted-foreground">
          A shared folder is for people with an account on this server: everyone in it sees the
          documents you put there. You have none yet.
        </p>
        <Link href={SHARED_PATH} className={buttonClasses('primary')}>
          Create a shared folder
        </Link>
      </div>
    );
  }
  const add = (folder: SharedFolder): void => {
    setFailed(null);
    run(() => addToSharedFolder({ id: folder.id, documentIds }), {
      done: `Added to “${folder.name}”`,
      onDone: onAdded,
      onFailed: setFailed,
    });
  };
  const tooMany = documentIds.length > MAX_DOCUMENTS_PER_ADDITION;
  return (
    <div className="flex flex-col gap-4">
      {failed === null ? null : <Alert>{failed}</Alert>}
      <p className="text-sm text-muted-foreground">
        {tooMany
          ? `Up to ${MAX_DOCUMENTS_PER_ADDITION} documents can be added at once. Select fewer.`
          : 'Everyone in the folder sees what you put there. It stays in your documents too.'}
      </p>
      <ul className="-mx-2 flex max-h-64 flex-col overflow-y-auto" aria-label="Shared folders">
        {folders.map((folder) => (
          <li key={folder.id}>
            <button
              type="button"
              disabled={pending || tooMany}
              onClick={() => {
                add(folder);
              }}
              className="flex min-h-11 w-full items-center gap-2 rounded px-2 text-left text-sm hover:bg-surface-high disabled:opacity-50"
            >
              <UsersIcon width={18} height={18} className="shrink-0 text-muted-foreground" />
              <span className="min-w-0 flex-1 truncate" dir="auto">
                {folder.name}
              </span>
              <span className="shrink-0 text-xs text-muted-foreground">
                {pluralize(folder.peopleCount, 'person', 'people')}
              </span>
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}
