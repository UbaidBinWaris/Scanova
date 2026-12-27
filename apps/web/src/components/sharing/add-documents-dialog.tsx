'use client';

import { DocumentListSchema } from '@scanova/contracts/documents';
import { MAX_DOCUMENTS_PER_ADDITION, type SharedFolder } from '@scanova/contracts/sharing';
import { useQuery } from '@tanstack/react-query';
import { useEffect, useState, type ReactNode } from 'react';
import { DocumentThumbnail } from '@/components/documents/document-thumbnail';
import { useServerAction } from '@/components/providers/use-server-action';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Alert, Skeleton } from '@/components/ui/feedback';
import { Input } from '@/components/ui/field';
import { fetchEnvelope } from '@/lib/client-api';
import { pluralize } from '@/lib/format';
import { documentHref, previewUrl } from '@/lib/library';
import { documentFacts } from '@/lib/sharing';
import { addToSharedFolder } from '@/server/actions/sharing';

/** The most the API gives at once; older documents are found with the search. */
const SHOWN = 200;

/** Lets the member choose from their own documents what to put in a shared folder. */
export function AddDocumentsDialog({
  folder,
  inFolder,
  onClose,
}: {
  folder: SharedFolder;
  /** Documents that are in it already: not offered again. */
  inFolder: ReadonlySet<string>;
  onClose: () => void;
}): ReactNode {
  const { pending, run } = useServerAction('shared-folders');
  const [text, setText] = useState('');
  const [words, setWords] = useState('');
  const [ticked, setTicked] = useState<ReadonlySet<string>>(new Set());
  const [failed, setFailed] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setWords(text.trim());
    }, 300);
    return () => {
      window.clearTimeout(timer);
    };
  }, [text]);

  const query = useQuery({
    queryKey: ['documents', 'to-share', words],
    queryFn: ({ signal }) =>
      fetchEnvelope(
        `/app/api/documents?${new URLSearchParams({
          limit: String(SHOWN),
          ...(words === '' ? {} : { q: words }),
        }).toString()}`,
        DocumentListSchema,
        'site',
        signal,
      ),
  });
  const documents = (query.data?.data ?? []).filter(
    ({ id, status, trashedAt }) => status === 'READY' && trashedAt === null && !inFolder.has(id),
  );
  const tooMany = ticked.size > MAX_DOCUMENTS_PER_ADDITION;

  return (
    <Dialog
      open
      onClose={onClose}
      title="Add documents"
      description={
        <>
          Everyone in <span dir="auto">“{folder.name}”</span> will see them. They stay in your
          documents too.
        </>
      }
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button
            pending={pending}
            disabled={ticked.size === 0 || tooMany}
            onClick={() => {
              setFailed(null);
              run(() => addToSharedFolder({ id: folder.id, documentIds: [...ticked] }), {
                done: `Added ${pluralize(ticked.size, 'document')}`,
                onDone: onClose,
                onFailed: setFailed,
              });
            }}
          >
            {ticked.size === 0 ? 'Add documents' : `Add ${pluralize(ticked.size, 'document')}`}
          </Button>
        </>
      }
    >
      {failed === null ? null : <Alert>{failed}</Alert>}
      {tooMany ? (
        <Alert tone="info">Up to {MAX_DOCUMENTS_PER_ADDITION} can be added at once.</Alert>
      ) : null}
      <Input
        type="search"
        value={text}
        maxLength={200}
        placeholder="Search your documents"
        aria-label="Search your documents"
        onChange={(event) => {
          setText(event.target.value);
        }}
      />
      {query.isPending ? (
        <div className="flex flex-col gap-2" aria-busy="true" aria-label="Loading your documents">
          <Skeleton className="h-16 w-full" />
          <Skeleton className="h-16 w-full" />
          <Skeleton className="h-16 w-full" />
        </div>
      ) : query.isError ? (
        <div className="flex flex-col items-start gap-4">
          <Alert title="Your documents could not be loaded">{query.error.message}</Alert>
          <Button variant="secondary" onClick={() => void query.refetch()}>
            Try again
          </Button>
        </div>
      ) : documents.length === 0 ? (
        <p className="py-4 text-sm text-muted-foreground">
          {words === ''
            ? 'There is nothing to add: all your documents are in this folder, or you have none yet.'
            : `Nothing contains every word of “${words}”.`}
        </p>
      ) : (
        <ul
          aria-label="Your documents"
          className="max-h-80 min-h-32 divide-y divide-border overflow-y-auto rounded border border-border"
        >
          {documents.map((document) => (
            <li key={document.id}>
              <label className="flex min-h-14 cursor-pointer items-center gap-4 px-4 py-2 hover:bg-surface-low">
                <input
                  type="checkbox"
                  className="h-4 w-4 shrink-0 accent-primary"
                  checked={ticked.has(document.id)}
                  onChange={(event) => {
                    const next = new Set(ticked);
                    if (event.target.checked) {
                      next.add(document.id);
                    } else {
                      next.delete(document.id);
                    }
                    setTicked(next);
                  }}
                />
                <DocumentThumbnail source={previewUrl(documentHref(document.id), document)} />
                <span className="flex min-w-0 flex-1 flex-col gap-1">
                  <span className="truncate text-sm font-medium" dir="auto">
                    {document.title}
                  </span>
                  <span className="text-xs text-muted-foreground">{documentFacts(document)}</span>
                </span>
              </label>
            </li>
          ))}
        </ul>
      )}
      {query.data !== undefined && query.data.nextCursor !== null ? (
        <p className="text-xs text-muted-foreground">
          These are the ones that changed last. Search to find an older one.
        </p>
      ) : null}
    </Dialog>
  );
}
