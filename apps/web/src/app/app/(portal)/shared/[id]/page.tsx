import { UuidSchema } from '@scanova/contracts/common';
import type { Metadata } from 'next';
import Link from 'next/link';
import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { FolderScreen } from '@/components/sharing/folder-screen';
import { ChevronLeftIcon } from '@/components/ui/icons';
import { SHARED_PATH } from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { unwrap } from '@/server/guard';
import { requireSession } from '@/server/session/server';

// Generic on purpose, like a document's: names in tabs end up in the browser's history.
export const metadata: Metadata = { title: 'Shared folder' };

export default async function SharedFolderPage({
  params,
}: {
  params: Promise<{ id: string }>;
}): Promise<ReactNode> {
  const { context } = await requireSession('site');
  const id = UuidSchema.safeParse((await params).id);
  if (!id.success) {
    notFound();
  }
  const { sharedFolders } = getApi();
  const [folder, documents, people] = await Promise.all([
    sharedFolders.get(context, id.data),
    sharedFolders.documents(context, id.data),
    sharedFolders.people(context, id.data),
  ]);
  return (
    <div className="flex flex-col gap-6">
      <Link
        href={SHARED_PATH}
        className="inline-flex min-h-11 w-fit items-center gap-1 rounded text-sm font-medium text-muted-foreground hover:text-foreground sm:min-h-9"
      >
        <ChevronLeftIcon width={18} height={18} />
        All shared
      </Link>
      <FolderScreen
        folder={unwrap(folder, 'site')}
        documents={unwrap(documents, 'site')}
        people={unwrap(people, 'site')}
      />
    </div>
  );
}
