'use client';

import type { Document } from '@scanova/contracts/documents';
import { useState, type ReactNode } from 'react';
import { DocumentIcon } from '@/components/ui/icons';

/** The first page as a small picture, or an icon while there is none. Decorative: the title is next to it. */
export function DocumentThumbnail({ document }: { document: Document }): ReactNode {
  // The address changes with the file, so a replaced file never shows the old picture.
  const source = document.hasPreview
    ? `/app/documents/${document.id}/preview?v=${document.contentSha256?.slice(0, 16) ?? ''}`
    : null;
  const [failed, setFailed] = useState<string | null>(null);
  return (
    <span className="flex h-14 w-11 shrink-0 items-center justify-center overflow-hidden rounded border border-border bg-surface-low text-muted-foreground">
      {source === null || failed === source ? (
        <DocumentIcon />
      ) : (
        // next/image would fetch it without the session cookie and add inline styles the CSP forbids.
        // eslint-disable-next-line @next/next/no-img-element
        <img
          src={source}
          alt=""
          width={44}
          height={56}
          loading="lazy"
          decoding="async"
          className="h-full w-full object-cover object-top"
          onError={() => {
            setFailed(source);
          }}
        />
      )}
    </span>
  );
}
