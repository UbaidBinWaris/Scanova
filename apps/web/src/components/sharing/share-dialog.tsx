'use client';

import type { Document } from '@scanova/contracts/documents';
import { MAX_LINK_DOCUMENTS, ShareLinkListSchema } from '@scanova/contracts/sharing';
import { useQuery } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Alert } from '@/components/ui/feedback';
import { fetchEnvelope } from '@/lib/client-api';
import { cn } from '@/lib/cn';
import { pluralize } from '@/lib/format';
import { FolderChoice } from './folder-choice';
import { LinkForm } from './link-form';
import { LinkRow } from './link-row';

type Way = 'link' | 'folder';

const WAYS: readonly (readonly [Way, string])[] = [
  ['link', 'With a link'],
  ['folder', 'In a shared folder'],
];

/** Shares documents: with anyone through a link, or with other members in a shared folder. */
export function ShareDialog({
  documents,
  onClose,
  onShared,
}: {
  documents: readonly Document[];
  onClose: () => void;
  onShared?: () => void;
}): ReactNode {
  const [way, setWay] = useState<Way>('link');
  const documentIds = documents.map(({ id }) => id);
  const [only] = documents;
  return (
    <Dialog
      open
      onClose={onClose}
      title={
        documents.length === 1
          ? 'Share this document'
          : `Share ${pluralize(documents.length, 'document')}`
      }
      footer={
        <Button variant="ghost" onClick={onClose}>
          Close
        </Button>
      }
    >
      <div
        role="tablist"
        aria-label="How to share"
        className="flex gap-1 rounded-lg bg-surface-low p-1"
      >
        {WAYS.map(([value, label]) => (
          <button
            key={value}
            type="button"
            role="tab"
            id={`share-tab-${value}`}
            aria-selected={way === value}
            aria-controls="share-panel"
            onClick={() => {
              setWay(value);
            }}
            className={cn(
              'min-h-11 flex-1 rounded px-2 text-sm font-medium sm:min-h-9',
              way === value
                ? 'bg-primary-container text-primary-on-container'
                : 'text-muted-foreground hover:text-foreground',
            )}
          >
            {label}
          </button>
        ))}
      </div>
      <div
        role="tabpanel"
        id="share-panel"
        aria-labelledby={`share-tab-${way}`}
        className="flex flex-col gap-4"
      >
        {way === 'folder' ? (
          <FolderChoice
            documentIds={documentIds}
            onAdded={() => {
              onClose();
              onShared?.();
            }}
          />
        ) : documents.length > MAX_LINK_DOCUMENTS ? (
          <Alert tone="info">
            A link holds up to {MAX_LINK_DOCUMENTS} documents. Select fewer, or use a shared folder.
          </Alert>
        ) : (
          <LinkForm documentIds={documentIds}>
            {documents.length === 1 && only !== undefined ? (
              <ExistingLinks documentId={only.id} />
            ) : null}
          </LinkForm>
        )}
      </div>
    </Dialog>
  );
}

/** Links that show this document already, so nobody makes a second one by accident. */
function ExistingLinks({ documentId }: { documentId: string }): ReactNode {
  const query = useQuery({
    queryKey: ['links'],
    queryFn: ({ signal }) => fetchEnvelope('/app/api/links', ShareLinkListSchema, 'site', signal),
  });
  const links = (query.data?.data ?? []).filter((link) =>
    link.documents.some(({ id }) => id === documentId),
  );
  if (links.length === 0) {
    return null;
  }
  return (
    <section aria-labelledby="existing-links" className="border-t border-border pt-4">
      <h3 id="existing-links" className="text-sm font-medium">
        Links to this document
      </h3>
      <ul className="divide-y divide-border">
        {links.map((link) => (
          <LinkRow
            key={link.id}
            link={link}
            title={
              link.documents.length === 1
                ? 'This document'
                : `This document and ${link.documents.length - 1} more`
            }
          />
        ))}
      </ul>
    </section>
  );
}
