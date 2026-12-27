'use client';

import type { SharedFolder, ShareLink } from '@scanova/contracts/sharing';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState, type ReactNode } from 'react';
import { Button, buttonClasses } from '@/components/ui/button';
import { Section } from '@/components/ui/card';
import { EmptyState, PageHeader } from '@/components/ui/feedback';
import { ChevronRightIcon, PlusIcon, UsersIcon } from '@/components/ui/icons';
import { pluralize } from '@/lib/format';
import { ACCESS_TEXT } from '@/lib/sharing';
import { PATHS, sharedFolderPath } from '@/lib/surface';
import { FolderNameDialog } from './folder-name-dialog';
import { LinkRow } from './link-row';

/** Everything the member shares, and what others share with them. */
export function SharedOverview({
  folders,
  links,
}: {
  folders: readonly SharedFolder[];
  links: readonly ShareLink[];
}): ReactNode {
  const router = useRouter();
  const [creating, setCreating] = useState(false);
  const create = (
    <Button
      onClick={() => {
        setCreating(true);
      }}
    >
      <PlusIcon width={18} height={18} />
      New shared folder
    </Button>
  );
  return (
    <div className="flex flex-col gap-8">
      <PageHeader
        title="Shared"
        description="Folders you have together with other people, and links you have sent."
        {...(folders.length === 0 ? {} : { actions: create })}
      />
      {folders.length === 0 ? (
        <EmptyState
          icon={<UsersIcon />}
          title="No shared folders yet"
          description="Put documents where your family or flatmates find them too. Everyone keeps their own, and you decide who gets in."
          action={create}
        />
      ) : (
        <section aria-label="Shared folders">
          <ul className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-card">
            {folders.map((folder) => (
              <li key={folder.id}>
                <Link
                  href={sharedFolderPath(folder.id)}
                  className="flex min-h-16 items-center gap-4 px-4 py-2 transition-colors hover:bg-surface-low"
                >
                  <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-primary-container text-primary-on-container">
                    <UsersIcon />
                  </span>
                  <span className="flex min-w-0 flex-1 flex-col gap-1">
                    <span className="truncate text-sm font-medium" dir="auto">
                      {folder.name}
                    </span>
                    <span className="truncate text-xs text-muted-foreground">
                      {folder.access === 'OWNER' ? (
                        ACCESS_TEXT.OWNER
                      ) : (
                        <>
                          From <span dir="auto">{folder.ownerName}</span>
                        </>
                      )}{' '}
                      · {pluralize(folder.peopleCount, 'person', 'people')} ·{' '}
                      {pluralize(folder.documentCount, 'document')}
                    </span>
                  </span>
                  <ChevronRightIcon className="shrink-0 text-muted-foreground" />
                </Link>
              </li>
            ))}
          </ul>
        </section>
      )}

      <Section
        title="Links"
        description="For people without an account. A link stops by itself, or as soon as you end it."
      >
        {links.length === 0 ? (
          <div className="flex flex-col items-start gap-4">
            <p className="text-sm text-muted-foreground">
              There are no links right now. Open a document and choose Share to make one.
            </p>
            <Link href={PATHS.site.home} className={buttonClasses('secondary')}>
              Choose a document
            </Link>
          </div>
        ) : (
          <ul className="-my-4 divide-y divide-border">
            {links.map((link) => (
              <LinkRow key={link.id} link={link} />
            ))}
          </ul>
        )}
      </Section>
      {creating ? (
        <FolderNameDialog
          folder={null}
          onClose={() => {
            setCreating(false);
          }}
          onSaved={(folder) => {
            router.push(sharedFolderPath(folder.id));
          }}
        />
      ) : null}
    </div>
  );
}
