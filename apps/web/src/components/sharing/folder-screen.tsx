'use client';

import type { FolderDocument, SharedFolder, SharedFolderPeople } from '@scanova/contracts/sharing';
import { useRouter } from 'next/navigation';
import { useState, type ReactNode } from 'react';
import { UploadList } from '@/components/documents/upload-list';
import { useServerAction } from '@/components/providers/use-server-action';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { EmptyState, PageHeader } from '@/components/ui/feedback';
import {
  DocumentIcon,
  DownloadIcon,
  LogOutIcon,
  PencilIcon,
  PlusIcon,
  RefreshIcon,
  TrashIcon,
  UsersIcon,
  XIcon,
} from '@/components/ui/icons';
import { ACCESS_TEXT, canAdd, folderDocumentPath } from '@/lib/sharing';
import { SHARED_PATH, sharedFolderPath } from '@/lib/surface';
import {
  deleteSharedFolder,
  leaveSharedFolder,
  removeFromSharedFolder,
} from '@/server/actions/sharing';
import { AddDocumentsDialog } from './add-documents-dialog';
import { FolderNameDialog } from './folder-name-dialog';
import { InviteDialog } from './invite-dialog';
import { PeopleSection } from './people-section';
import { useSaveCopy } from './use-save-copy';
import { VisibleDocumentRow } from './visible-document-row';

type Open = 'add' | 'invite' | 'rename' | 'end' | null;

/** A shared folder: its documents, who is in it, and what the member may do here. */
export function FolderScreen({
  folder,
  documents,
  people,
}: {
  folder: SharedFolder;
  documents: readonly FolderDocument[];
  people: SharedFolderPeople;
}): ReactNode {
  const router = useRouter();
  const { pending, run } = useServerAction('shared-folders');
  const { fetching, save } = useSaveCopy();
  const [open, setOpen] = useState<Open>(null);
  const isOwner = folder.access === 'OWNER';
  const path = sharedFolderPath(folder.id);
  const close = (): void => {
    setOpen(null);
  };
  const show = (dialog: Open) => (): void => {
    setOpen(dialog);
  };
  const add = (
    <Button onClick={show('add')}>
      <PlusIcon width={18} height={18} />
      Add documents
    </Button>
  );

  return (
    <div className="flex flex-col gap-8">
      <PageHeader
        title={folder.name}
        description={
          isOwner ? (
            ACCESS_TEXT.OWNER
          ) : (
            <>
              From <span dir="auto">{folder.ownerName}</span> · {ACCESS_TEXT[folder.access]}
            </>
          )
        }
        actions={
          <>
            {canAdd(folder) && documents.length > 0 ? add : null}
            {isOwner ? (
              <>
                <Button variant="secondary" onClick={show('invite')}>
                  <UsersIcon width={18} height={18} />
                  Invite
                </Button>
                <Button variant="secondary" onClick={show('rename')}>
                  <PencilIcon width={18} height={18} />
                  Rename
                </Button>
                <Button variant="danger" onClick={show('end')}>
                  <TrashIcon width={18} height={18} />
                  Delete folder
                </Button>
              </>
            ) : (
              <Button variant="danger" onClick={show('end')}>
                <LogOutIcon width={18} height={18} />
                Leave folder
              </Button>
            )}
          </>
        }
      />
      <UploadList />
      {documents.length === 0 ? (
        <EmptyState
          icon={<DocumentIcon />}
          title="Nothing in this folder yet"
          description={
            canAdd(folder)
              ? 'Put your own documents here for everyone in the folder. They stay in your documents too.'
              : 'When someone puts a document here, you find it on this page.'
          }
          action={
            canAdd(folder) ? (
              add
            ) : (
              <Button
                variant="secondary"
                onClick={() => {
                  router.refresh();
                }}
              >
                <RefreshIcon width={18} height={18} />
                Look again
              </Button>
            )
          }
        />
      ) : (
        <section aria-label="Documents">
          <ul className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-card">
            {documents.map((document) => {
              const filesUrl = folderDocumentPath(path, document.id);
              return (
                <VisibleDocumentRow
                  key={document.id}
                  document={document}
                  filesUrl={filesUrl}
                  href={filesUrl}
                  detail={
                    <>
                      {' '}
                      · From{' '}
                      {document.isYours ? 'you' : <span dir="auto">{document.sharedBy}</span>}
                    </>
                  }
                  actions={
                    <span className="flex flex-wrap gap-1 pb-2 pl-4 sm:pb-0 sm:pl-0">
                      {document.isYours ? null : (
                        <Button
                          variant="ghost"
                          size="sm"
                          pending={fetching === document.id}
                          disabled={fetching !== null}
                          aria-label={`Save a copy of ${document.title}`}
                          title="Save a copy in your own documents"
                          onClick={() => void save(document, filesUrl)}
                        >
                          <DownloadIcon width={16} height={16} />
                          Save a copy
                        </Button>
                      )}
                      {isOwner || document.isYours ? (
                        <Button
                          variant="danger"
                          size="sm"
                          pending={pending}
                          aria-label={`Take ${document.title} out of the folder`}
                          title="Its owner keeps it"
                          onClick={() => {
                            run(
                              () =>
                                removeFromSharedFolder({ id: folder.id, documentId: document.id }),
                              { done: 'Taken out of the folder' },
                            );
                          }}
                        >
                          <XIcon width={16} height={16} />
                          Take out
                        </Button>
                      ) : null}
                    </span>
                  }
                />
              );
            })}
          </ul>
        </section>
      )}

      <PeopleSection folder={folder} people={people} />

      {open === 'add' ? (
        <AddDocumentsDialog
          folder={folder}
          inFolder={new Set(documents.map(({ id }) => id))}
          onClose={close}
        />
      ) : null}
      {open === 'invite' ? <InviteDialog folder={folder} onClose={close} /> : null}
      {open === 'rename' ? <FolderNameDialog folder={folder} onClose={close} /> : null}
      {open === 'end' ? (
        <Dialog
          open
          onClose={close}
          title={isOwner ? `Delete “${folder.name}”?` : `Leave “${folder.name}”?`}
          description={
            isOwner
              ? 'The folder is gone for everyone in it. No document is deleted: each one stays with the person who added it.'
              : 'You no longer see it, and the documents you put in it leave with you. You need a new invitation to come back.'
          }
          footer={
            <>
              <Button variant="ghost" onClick={close}>
                Cancel
              </Button>
              <Button
                variant="destructive"
                pending={pending}
                onClick={() => {
                  run(
                    () =>
                      isOwner
                        ? deleteSharedFolder({ id: folder.id })
                        : leaveSharedFolder({ id: folder.id }),
                    {
                      done: isOwner ? 'Folder deleted' : 'You have left the folder',
                      onDone: () => {
                        router.replace(SHARED_PATH);
                      },
                    },
                  );
                }}
              >
                {isOwner ? 'Delete folder' : 'Leave folder'}
              </Button>
            </>
          }
        />
      ) : null}
    </div>
  );
}
