'use client';

import type { Document } from '@scanova/contracts/documents';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { Badge } from '@/components/ui/badge';
import { FolderIcon } from '@/components/ui/icons';
import { LocalTime } from '@/components/ui/local-time';
import { formatBytes, pluralize } from '@/lib/format';
import { documentHref } from '@/lib/library';
import { DocumentThumbnail } from './document-thumbnail';
import { FavoriteButton } from './favorite-button';
import { OcrBadge } from './ocr-badge';
import { DeleteForeverButton, RestoreButton } from './trash-actions';

/** One document in the list: opens on click, with its star (or, in the trash, what can be done there). */
export function DocumentRow({
  document,
  showFolder,
  search,
}: {
  document: Document;
  /** Off inside a folder, where every row would repeat its name. */
  showFolder: boolean;
  /** The words that were searched for: the document opens at the first of them. */
  search: string;
}): ReactNode {
  const extraTags = document.tags.length - 3;
  const trashed = document.trashedAt !== null;
  return (
    <li className="flex flex-wrap items-center gap-x-2 pr-2 transition-colors focus-within:bg-surface-low hover:bg-surface-low">
      <Link
        href={documentHref(document.id, search)}
        className="flex min-w-0 flex-1 basis-60 items-center gap-4 px-4 py-3"
      >
        <DocumentThumbnail document={document} />
        <span className="flex min-w-0 flex-1 flex-col gap-1">
          <span className="truncate text-sm font-medium" dir="auto">
            {document.title}
          </span>
          <span className="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-muted-foreground">
            <span>{pluralize(document.pageCount, 'page')}</span>
            <span aria-hidden="true">·</span>
            <span>{formatBytes(document.sizeBytes)}</span>
            <span aria-hidden="true">·</span>
            <span>
              {trashed ? 'In the trash since' : 'Changed'}{' '}
              <LocalTime iso={document.trashedAt ?? document.updatedAt} mode="date" />
            </span>
          </span>
          {document.tags.length > 0 || (showFolder && document.folder !== null) ? (
            <span className="flex flex-wrap gap-1">
              {showFolder && document.folder !== null ? (
                <Badge tone="primary">
                  <FolderIcon width={12} height={12} />
                  <span className="sr-only">Folder</span>
                  <span dir="auto">{document.folder}</span>
                </Badge>
              ) : null}
              {document.tags.slice(0, 3).map((tag) => (
                <Badge key={tag}>
                  <span dir="auto">{tag}</span>
                </Badge>
              ))}
              {extraTags > 0 ? <Badge>+{extraTags}</Badge> : null}
            </span>
          ) : null}
        </span>
        <span className="hidden shrink-0 md:block">
          <OcrBadge status={document.ocrStatus} />
        </span>
      </Link>
      {trashed ? (
        <span className="flex gap-1 pb-2 pl-4 sm:pb-0 sm:pl-0">
          <RestoreButton document={document} />
          <DeleteForeverButton document={document} />
        </span>
      ) : (
        <FavoriteButton document={document} />
      )}
    </li>
  );
}
