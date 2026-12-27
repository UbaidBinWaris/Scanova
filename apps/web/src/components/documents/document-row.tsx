'use client';

import type { Document } from '@scanova/contracts/documents';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { Badge } from '@/components/ui/badge';
import { FolderIcon } from '@/components/ui/icons';
import { LocalTime } from '@/components/ui/local-time';
import { cn } from '@/lib/cn';
import { formatBytes, pluralize } from '@/lib/format';
import { documentHref, previewUrl } from '@/lib/library';
import { DocumentThumbnail } from './document-thumbnail';
import { FavoriteButton } from './favorite-button';
import { OcrBadge } from './ocr-badge';
import { ReminderBadge } from './reminder-badge';
import { DeleteForeverButton, RestoreButton } from './trash-actions';

/** One document in the list: opens on click, can be ticked, with its star (or, in the trash, what can be done there). */
export function DocumentRow({
  document,
  showFolder,
  search,
  selected,
  onSelect,
}: {
  document: Document;
  /** Off inside a folder, where every row would repeat its name. */
  showFolder: boolean;
  /** The words that were searched for: the document opens at the first of them. */
  search: string;
  selected: boolean;
  onSelect: (selected: boolean) => void;
}): ReactNode {
  const extraTags = document.tags.length - 3;
  const trashed = document.trashedAt !== null;
  return (
    <li
      className={cn(
        'flex flex-wrap items-center gap-x-2 pr-2 transition-colors',
        selected ? 'bg-primary-container/30' : 'focus-within:bg-surface-low hover:bg-surface-low',
      )}
    >
      {/* The label makes the whole corner the target, not just the small box. */}
      <label className="flex min-h-11 w-11 shrink-0 cursor-pointer items-center justify-center self-stretch">
        <input
          type="checkbox"
          className="h-4 w-4 accent-primary"
          checked={selected}
          aria-label={`Select ${document.title}`}
          onChange={(event) => {
            onSelect(event.target.checked);
          }}
        />
      </label>
      <Link
        href={documentHref(document.id, search)}
        className="flex min-w-0 flex-1 basis-52 items-center gap-4 py-3 pr-2"
      >
        <DocumentThumbnail source={previewUrl(documentHref(document.id), document)} />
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
          {document.tags.length > 0 ||
          document.reminder !== null ||
          (showFolder && document.folder !== null) ? (
            <span className="flex flex-wrap gap-1">
              {document.reminder !== null ? <ReminderBadge reminder={document.reminder} /> : null}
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
