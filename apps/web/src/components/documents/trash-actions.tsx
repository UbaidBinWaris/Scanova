'use client';

import type { Document } from '@scanova/contracts/documents';
import { useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { RefreshIcon, TrashIcon } from '@/components/ui/icons';
import { deleteDocument, setDocumentTrashed } from '@/server/actions/documents';
import { useDocumentUpdate } from './use-document-update';

/** Takes a document out of the trash, with everything it had. */
export function RestoreButton({ document }: { document: Document }): ReactNode {
  const { pending, run } = useDocumentUpdate();
  return (
    <Button
      variant="secondary"
      size="sm"
      pending={pending}
      aria-label={`Restore ${document.title}`}
      onClick={() => {
        run(() => setDocumentTrashed({ id: document.id, trashed: false }), {
          done: 'Document restored',
        });
      }}
    >
      <RefreshIcon width={16} height={16} />
      Restore
    </Button>
  );
}

/** Deletes a document that is in the trash. This one cannot be undone, so it asks first. */
export function DeleteForeverButton({
  document,
  onDeleted,
}: {
  document: Document;
  onDeleted?: () => void;
}): ReactNode {
  const [open, setOpen] = useState(false);
  const { pending, run } = useDocumentUpdate();
  const close = (): void => {
    setOpen(false);
  };
  return (
    <>
      <Button
        variant="danger"
        size="sm"
        aria-label={`Delete forever: ${document.title}`}
        onClick={() => {
          setOpen(true);
        }}
      >
        <TrashIcon width={16} height={16} />
        Delete forever
      </Button>
      {open ? (
        <Dialog
          open
          onClose={close}
          title="Delete forever?"
          description={
            <>
              <span dir="auto" className="font-medium text-foreground">
                “{document.title}”
              </span>{' '}
              is removed from your account and from every phone that syncs with it. This cannot be
              undone.
            </>
          }
          footer={
            <>
              <Button variant="ghost" onClick={close}>
                Keep it
              </Button>
              <Button
                variant="destructive"
                pending={pending}
                onClick={() => {
                  run(() => deleteDocument(document.id), {
                    done: 'Document deleted',
                    onDone: () => {
                      close();
                      onDeleted?.();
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
    </>
  );
}
