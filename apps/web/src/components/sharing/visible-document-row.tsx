import type { VisibleDocument } from '@scanova/contracts/sharing';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { DocumentThumbnail } from '@/components/documents/document-thumbnail';
import { previewUrl } from '@/lib/library';
import { documentFacts } from '@/lib/sharing';

/** A document in a shared folder or behind a link: opens on click. */
export function VisibleDocumentRow({
  document,
  filesUrl,
  href,
  detail,
  actions,
}: {
  document: VisibleDocument & { readonly contentSha256?: string };
  /** Where its files are, as for the viewer. */
  filesUrl: string;
  href: string;
  detail?: ReactNode;
  actions?: ReactNode;
}): ReactNode {
  return (
    <li className="flex flex-wrap items-center gap-x-2 pr-2 transition-colors focus-within:bg-surface-low hover:bg-surface-low">
      <Link href={href} className="flex min-w-0 flex-1 basis-52 items-center gap-4 py-3 pl-4 pr-2">
        <DocumentThumbnail source={previewUrl(filesUrl, document)} />
        <span className="flex min-w-0 flex-1 flex-col gap-1">
          <span className="truncate text-sm font-medium" dir="auto">
            {document.title}
          </span>
          <span className="text-xs text-muted-foreground">
            {documentFacts(document)}
            {detail}
          </span>
        </span>
      </Link>
      {actions}
    </li>
  );
}
