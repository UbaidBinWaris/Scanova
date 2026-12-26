'use client';

import { DocumentListSchema, MAX_FOLDER_LENGTH, type Document } from '@scanova/contracts/documents';
import { useQuery } from '@tanstack/react-query';
import { useMemo, useState, type FormEvent, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { CheckIcon, FolderIcon } from '@/components/ui/icons';
import { fetchEnvelope } from '@/lib/client-api';
import { cn } from '@/lib/cn';
import { pluralize } from '@/lib/format';
import { isSameFolder, listFolders } from '@/lib/library';
import { changeDocuments } from './several';
import { useDocumentUpdate } from './use-document-update';

/** Files one or several documents in a folder: one that exists, or a new one named here. */
export function MoveDialog({
  documents,
  onClose,
  onMoved,
}: {
  documents: readonly Document[];
  onClose: () => void;
  onMoved?: () => void;
}): ReactNode {
  const { pending, run } = useDocumentUpdate();
  const [name, setName] = useState('');
  // Names in use, from the most recent documents. Typing the name of any other folder works too.
  const recent = useQuery({
    queryKey: ['documents', 'folder-names'],
    queryFn: ({ signal }) =>
      fetchEnvelope('/app/api/documents?limit=200', DocumentListSchema, 'site', signal),
  });
  const folders = useMemo(() => listFolders(recent.data?.data ?? []), [recent.data]);

  const move = (folder: string | null): void => {
    const changes = documents
      .filter((document) => !isSameFolder(document.folder, folder))
      .map(({ id }) => ({ id, folder }));
    run(() => changeDocuments(changes), {
      done: folder === null ? 'Taken out of the folder' : `Moved to “${folder}”`,
      onDone: () => {
        onClose();
        onMoved?.();
      },
    });
  };
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    const typed = name.trim();
    if (typed !== '') {
      // Reuse the spelling of a folder that exists already.
      move(folders.find((folder) => isSameFolder(folder.name, typed))?.name ?? typed);
    }
  };

  const choice = (label: string, folder: string | null): ReactNode => {
    const current = documents.every((document) => isSameFolder(document.folder, folder));
    return (
      <li key={folder ?? ''}>
        <button
          type="button"
          disabled={pending || current}
          aria-current={current ? 'true' : undefined}
          onClick={() => {
            move(folder);
          }}
          className={cn(
            'flex min-h-11 w-full items-center gap-2 rounded px-2 text-left text-sm',
            current ? 'font-medium' : 'hover:bg-surface-high',
          )}
        >
          <FolderIcon width={18} height={18} className="shrink-0 text-muted-foreground" />
          <span className="min-w-0 flex-1 truncate" dir="auto">
            {label}
          </span>
          {current ? <CheckIcon width={18} height={18} className="text-primary" /> : null}
        </button>
      </li>
    );
  };

  return (
    <Dialog
      open
      onClose={onClose}
      title={
        documents.length === 1
          ? 'Move to a folder'
          : `Move ${pluralize(documents.length, 'document')}`
      }
    >
      <ul className="-mx-2 flex max-h-64 flex-col overflow-y-auto" aria-label="Folders">
        {choice('No folder', null)}
        {folders.map((folder) => choice(folder.name, folder.name))}
      </ul>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field id="new-folder" label="New folder">
          <Input
            dir="auto"
            value={name}
            maxLength={MAX_FOLDER_LENGTH}
            placeholder="e.g. Taxes 2026"
            {...fieldAria('new-folder', undefined)}
            onChange={(event) => {
              setName(event.target.value);
            }}
          />
        </Field>
        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" pending={pending} disabled={name.trim() === ''}>
            Create and move
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
