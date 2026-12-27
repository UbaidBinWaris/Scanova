'use client';

import type { ShareLink } from '@scanova/contracts/sharing';
import { useState, type ReactNode } from 'react';
import { useServerAction } from '@/components/providers/use-server-action';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { CopyButton } from '@/components/ui/copy-button';
import { LocalTime } from '@/components/ui/local-time';
import { linkTitle, openedText } from '@/lib/sharing';
import { endLink } from '@/server/actions/sharing';

/** A link its owner made: what it shows, until when, whether it was used; to copy again or to end. */
export function LinkRow({
  link,
  title = linkTitle(link),
}: {
  link: ShareLink;
  title?: string;
}): ReactNode {
  const { pending, run } = useServerAction('links');
  const [asking, setAsking] = useState(false);
  return (
    <li className="flex flex-col gap-2 py-4 sm:flex-row sm:items-center sm:justify-between">
      <div className="flex min-w-0 flex-col gap-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="min-w-0 truncate text-sm font-medium" dir="auto">
            {title}
          </span>
          {link.hasPassword ? <Badge>Password</Badge> : null}
          {link.stopped ? <Badge tone="destructive">Stopped</Badge> : null}
        </div>
        <span className="text-xs text-muted-foreground">
          {link.stopped ? (
            'Too many wrong passwords. Nobody can open it any more: end it and make a new one.'
          ) : (
            <>
              Works until <LocalTime iso={link.expiresAt} /> · {openedText(link.openCount)}
              {link.lastOpenedAt === null ? null : (
                <>
                  , last <LocalTime iso={link.lastOpenedAt} />
                </>
              )}
            </>
          )}
        </span>
      </div>
      <div className="flex shrink-0 flex-wrap gap-2">
        {asking ? (
          <>
            <Button
              variant="ghost"
              size="sm"
              onClick={() => {
                setAsking(false);
              }}
            >
              Keep it
            </Button>
            <Button
              variant="destructive"
              size="sm"
              pending={pending}
              aria-label={`End the link to ${title} for good`}
              onClick={() => {
                run(() => endLink({ id: link.id }), { done: 'The link has ended' });
              }}
            >
              End for good
            </Button>
          </>
        ) : (
          <>
            {link.stopped ? null : <CopyButton value={link.url} label="Copy link" />}
            <Button
              variant="danger"
              size="sm"
              aria-label={`End the link to ${title}`}
              onClick={() => {
                setAsking(true);
              }}
            >
              End link
            </Button>
          </>
        )}
      </div>
    </li>
  );
}
