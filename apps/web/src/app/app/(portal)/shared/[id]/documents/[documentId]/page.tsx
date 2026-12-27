import { SharedDocumentParamSchema } from '@scanova/contracts/sharing';
import type { Metadata } from 'next';
import Link from 'next/link';
import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { SaveCopyButton } from '@/components/sharing/save-copy-button';
import { VisibleDocumentView } from '@/components/sharing/visible-document';
import { buttonClasses } from '@/components/ui/button';
import { ChevronLeftIcon, DocumentIcon } from '@/components/ui/icons';
import { LocalTime } from '@/components/ui/local-time';
import { documentHref } from '@/lib/library';
import { folderDocumentPath } from '@/lib/sharing';
import { sharedFolderPath } from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { unwrap } from '@/server/guard';
import { requireSession } from '@/server/session/server';

export const metadata: Metadata = { title: 'Shared document' };

/** A document in a shared folder. Whoever it belongs to, here it can only be read. */
export default async function FolderDocumentPage({
  params,
}: {
  params: Promise<{ id: string; documentId: string }>;
}): Promise<ReactNode> {
  const { context } = await requireSession('site');
  const path = SharedDocumentParamSchema.safeParse(await params);
  if (!path.success) {
    notFound();
  }
  const { id, documentId } = path.data;
  const { sharedFolders } = getApi();
  const [folderResult, documentsResult] = await Promise.all([
    sharedFolders.get(context, id),
    sharedFolders.documents(context, id),
  ]);
  const folder = unwrap(folderResult, 'site');
  const document = unwrap(documentsResult, 'site').find((entry) => entry.id === documentId);
  if (document === undefined) {
    notFound();
  }
  const filesUrl = folderDocumentPath(sharedFolderPath(id), documentId);
  return (
    <div className="flex flex-col gap-6">
      <Link
        href={sharedFolderPath(id)}
        className="inline-flex min-h-11 w-fit items-center gap-1 rounded text-sm font-medium text-muted-foreground hover:text-foreground sm:min-h-9"
      >
        <ChevronLeftIcon width={18} height={18} />
        <span dir="auto">{folder.name}</span>
      </Link>
      <VisibleDocumentView
        document={document}
        filesUrl={filesUrl}
        detail={
          <>
            {' '}
            · From {document.isYours ? 'you' : <span dir="auto">{document.sharedBy}</span>} ·
            Scanned <LocalTime iso={document.capturedAt} mode="date" />
          </>
        }
        actions={
          document.isYours ? (
            <Link href={documentHref(documentId)} className={buttonClasses('secondary')}>
              <DocumentIcon width={18} height={18} />
              Open in my documents
            </Link>
          ) : (
            <SaveCopyButton document={document} filesUrl={filesUrl} />
          )
        }
      />
    </div>
  );
}
