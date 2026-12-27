'use client';

import type { Document } from '@scanova/contracts/documents';
import { useState, type ComponentProps, type ReactNode } from 'react';
import { ShareDialog } from '@/components/sharing/share-dialog';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import {
  FolderIcon,
  PencilIcon,
  RefreshIcon,
  ShareIcon,
  StarIcon,
  TagIcon,
  TrashIcon,
  XIcon,
} from '@/components/ui/icons';
import { pluralize } from '@/lib/format';
import { MoveDialog } from './move-dialog';
import { RenameSeveralDialog } from './rename-several-dialog';
import { changeDocuments, deleteDocumentsForGood } from './several';
import { TagSeveralDialog } from './tag-several-dialog';
import { useDocumentUpdate } from './use-document-update';

type Open = 'share' | 'move' | 'tags' | 'rename' | 'delete' | null;

/** What can be done with the documents that are ticked. Stays in reach at the bottom of the window. */
export function SelectionBar({
  documents,
  inTrash,
  onClear,
}: {
  documents: readonly Document[];
  inTrash: boolean;
  onClear: () => void;
}): ReactNode {
  const [open, setOpen] = useState<Open>(null);
  const { pending, run } = useDocumentUpdate();
  const close = (): void => {
    setOpen(null);
  };
  const count = pluralize(documents.length, 'document');
  const allFavorites = documents.every((document) => document.favorite);

  return (
    <div
      role="region"
      aria-label="Selected documents"
      className="sticky bottom-4 z-30 flex flex-col gap-2 rounded-lg border border-outline bg-surface-high p-2 shadow-lg md:flex-row md:items-center md:justify-between"
    >
      <div className="flex items-center justify-between gap-2 pl-2 md:justify-start">
        <p className="text-sm font-medium" aria-live="polite">
          {documents.length.toLocaleString('en-US')} selected
        </p>
        <Button variant="ghost" size="sm" onClick={onClear}>
          <XIcon width={16} height={16} />
          Clear selection
        </Button>
      </div>
      <div className="flex gap-1">
        {inTrash ? (
          <>
            <BarButton
              icon={<RefreshIcon width={18} height={18} />}
              label="Restore"
              pending={pending}
              onClick={() => {
                run(() => changeDocuments(documents.map(({ id }) => ({ id, trashed: false }))), {
                  done: `Restored ${count}`,
                  onDone: onClear,
                });
              }}
            />
            <BarButton
              icon={<TrashIcon width={18} height={18} />}
              label="Delete forever"
              variant="danger"
              onClick={() => {
                setOpen('delete');
              }}
            />
          </>
        ) : (
          <>
            <BarButton
              icon={<ShareIcon width={18} height={18} />}
              label="Share"
              onClick={() => {
                setOpen('share');
              }}
            />
            <BarButton
              icon={<FolderIcon width={18} height={18} />}
              label="Move"
              onClick={() => {
                setOpen('move');
              }}
            />
            <BarButton
              icon={<TagIcon width={18} height={18} />}
              label="Tags"
              onClick={() => {
                setOpen('tags');
              }}
            />
            <BarButton
              icon={<PencilIcon width={18} height={18} />}
              label="Rename"
              onClick={() => {
                setOpen('rename');
              }}
            />
            <BarButton
              icon={
                <StarIcon width={18} height={18} fill={allFavorites ? 'currentColor' : 'none'} />
              }
              label={allFavorites ? 'Unstar' : 'Star'}
              pending={pending}
              onClick={() => {
                run(
                  () =>
                    changeDocuments(
                      documents
                        .filter((document) => document.favorite === allFavorites)
                        .map(({ id }) => ({ id, favorite: !allFavorites })),
                    ),
                  {
                    done: allFavorites ? 'Removed from favourites' : 'Added to favourites',
                    onDone: onClear,
                  },
                );
              }}
            />
            <BarButton
              icon={<TrashIcon width={18} height={18} />}
              label="Trash"
              variant="danger"
              pending={pending}
              title="Move to the trash"
              onClick={() => {
                // No question asked: the trash is the way back.
                run(() => changeDocuments(documents.map(({ id }) => ({ id, trashed: true }))), {
                  done: `Moved ${count} to the trash`,
                  onDone: onClear,
                });
              }}
            />
          </>
        )}
      </div>

      {open === 'share' ? (
        <ShareDialog documents={documents} onClose={close} onShared={onClear} />
      ) : null}
      {open === 'move' ? (
        <MoveDialog documents={documents} onClose={close} onMoved={onClear} />
      ) : null}
      {open === 'tags' ? (
        <TagSeveralDialog documents={documents} onClose={close} onSaved={onClear} />
      ) : null}
      {open === 'rename' ? (
        <RenameSeveralDialog documents={documents} onClose={close} onSaved={onClear} />
      ) : null}
      {open === 'delete' ? (
        <Dialog
          open
          onClose={close}
          title={`Delete ${count} forever?`}
          description="They are removed from your account and from every phone that syncs with it. This cannot be undone."
          footer={
            <>
              <Button variant="ghost" onClick={close}>
                Keep them
              </Button>
              <Button
                variant="destructive"
                pending={pending}
                onClick={() => {
                  run(() => deleteDocumentsForGood(documents.map(({ id }) => id)), {
                    done: `Deleted ${count}`,
                    onDone: () => {
                      close();
                      onClear();
                    },
                  });
                }}
              >
                Delete forever
              </Button>
            </>
          }
        />
      ) : null}
    </div>
  );
}

/** An icon over its name on phones, next to it where there is room. */
function BarButton({
  icon,
  label,
  variant = 'ghost',
  ...props
}: Omit<ComponentProps<typeof Button>, 'children' | 'size' | 'className'> & {
  icon: ReactNode;
  label: string;
}): ReactNode {
  return (
    <Button
      variant={variant}
      size="sm"
      className="min-w-0 flex-1 shrink flex-col gap-1 px-1 py-1 text-xs md:flex-none md:flex-row md:gap-2 md:px-3 md:text-sm"
      {...props}
    >
      {icon}
      {label}
    </Button>
  );
}
