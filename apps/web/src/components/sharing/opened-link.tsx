'use client';

import type { OpenedLink } from '@scanova/contracts/sharing';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { AppProviders } from '@/components/providers/query-provider';
import { buttonClasses } from '@/components/ui/button';
import { EmptyState, PageHeader } from '@/components/ui/feedback';
import { BrandMark, ChevronLeftIcon, DocumentIcon } from '@/components/ui/icons';
import { LocalTime } from '@/components/ui/local-time';
import { pluralize } from '@/lib/format';
import { folderDocumentPath } from '@/lib/sharing';
import { linkPath } from '@/lib/surface';
import { useAddressHash } from './use-address-secret';
import { VisibleDocumentRow } from './visible-document-row';
import { VisibleDocumentView } from './visible-document';

/** What the visitor of a link sees: the document, or the list when there are several. */
export function OpenedLinkScreen({
  linkId,
  link,
  documentId,
}: {
  linkId: string;
  link: OpenedLink;
  /** The one that was chosen from the list. */
  documentId: string | null;
}): ReactNode {
  const path = linkPath(linkId);
  // The secret goes along, so that every address in the browser works again later.
  const hash = useAddressHash();
  const [first, ...others] = link.documents;
  const only = others.length === 0 ? first : undefined;
  const chosen = only ?? link.documents.find(({ id }) => id === documentId);
  return (
    <AppProviders>
      <div className="flex min-h-dvh flex-col">
        <header className="border-b border-border">
          <div className="mx-auto flex min-h-14 max-w-6xl flex-wrap items-center justify-between gap-x-4 gap-y-1 px-4 py-2">
            <span className="flex items-center gap-2 font-semibold">
              <BrandMark />
              Scanova
            </span>
            <span className="text-xs text-muted-foreground">
              From <span dir="auto">{link.sharedBy}</span> · until{' '}
              <LocalTime iso={link.expiresAt} mode="date" />
            </span>
          </div>
        </header>
        <main className="mx-auto flex w-full max-w-6xl flex-1 flex-col gap-6 px-4 py-8">
          {chosen !== undefined ? (
            <>
              {only === undefined ? (
                <Link
                  href={`${path}${hash}`}
                  className="inline-flex min-h-11 w-fit items-center gap-1 rounded text-sm font-medium text-muted-foreground hover:text-foreground sm:min-h-9"
                >
                  <ChevronLeftIcon width={18} height={18} />
                  All {pluralize(link.documents.length, 'document')}
                </Link>
              ) : null}
              <VisibleDocumentView
                document={chosen}
                filesUrl={folderDocumentPath(path, chosen.id)}
              />
            </>
          ) : link.documents.length === 0 ? (
            <>
              <h1 className="sr-only">Shared documents</h1>
              <EmptyState
                icon={<DocumentIcon />}
                title="Nothing here any more"
                description="The documents behind this link have been taken back."
                action={
                  <a href="/" className={buttonClasses('secondary')}>
                    What is Scanova?
                  </a>
                }
              />
            </>
          ) : (
            <>
              <PageHeader
                title="Shared documents"
                description={pluralize(link.documents.length, 'document')}
              />
              <ul className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-card">
                {link.documents.map((document) => (
                  <VisibleDocumentRow
                    key={document.id}
                    document={document}
                    filesUrl={folderDocumentPath(path, document.id)}
                    href={`${path}?document=${document.id}${hash}`}
                  />
                ))}
              </ul>
            </>
          )}
        </main>
        <footer className="border-t border-border">
          <p className="mx-auto max-w-6xl px-4 py-4 text-xs text-muted-foreground">
            Sent with Scanova, a document scanner that keeps papers encrypted on its own server.{' '}
            <a href="/" className="font-medium text-primary underline-offset-4 hover:underline">
              About the app
            </a>
          </p>
        </footer>
      </div>
    </AppProviders>
  );
}
