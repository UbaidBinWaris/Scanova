'use client';

import { useEffect, useRef, type ReactNode, type RefObject } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/field';
import { ChevronLeftIcon, ChevronRightIcon, SearchIcon } from '@/components/ui/icons';
import { cn } from '@/lib/cn';
import type { Find, FindState } from './use-find';

/**
 * "Find in this document": Enter goes to the next place, Shift+Enter to the one before,
 * Escape clears. Ctrl+F comes here first, because the browser's own search cannot read a
 * page that is a picture; pressing it again opens the browser's.
 */
export function FindBar({
  find,
  viewerRef,
}: {
  find: Find;
  /** Off screen (another tab is open) means that Ctrl+F is not for us. */
  viewerRef: RefObject<HTMLElement | null>;
}): ReactNode {
  const { state } = find;
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent): void => {
      const input = inputRef.current;
      if (
        (event.ctrlKey || event.metaKey) &&
        !event.altKey &&
        !event.shiftKey &&
        event.key.toLowerCase() === 'f' &&
        input !== null &&
        document.activeElement !== input &&
        viewerRef.current?.offsetParent !== null &&
        document.querySelector('dialog[open]') === null
      ) {
        event.preventDefault();
        input.focus();
        input.select();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [viewerRef]);

  const canStep = state.status === 'done' && state.matches.length > 0;
  return (
    <div
      role="search"
      className={cn(
        'flex flex-wrap items-center gap-2',
        // While searching it stays in reach as the page scrolls to the next match.
        state.status !== 'idle' && 'sticky top-[var(--header)] z-10 -my-2 bg-background py-2',
      )}
    >
      <div className="relative min-w-40 flex-1 sm:max-w-xs">
        <SearchIcon
          className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-muted-foreground"
          width={18}
          height={18}
        />
        <Input
          ref={inputRef}
          type="search"
          value={find.query}
          maxLength={200}
          placeholder="Find in this document"
          aria-label="Find in this document"
          className="pl-10"
          onChange={(event) => {
            find.setQuery(event.target.value);
          }}
          onKeyDown={(event) => {
            if (event.key === 'Enter') {
              event.preventDefault();
              find.step(event.shiftKey ? -1 : 1);
            } else if (event.key === 'Escape' && find.query !== '') {
              event.preventDefault();
              find.setQuery('');
            }
          }}
        />
      </div>
      {canStep ? (
        <div className="flex items-center">
          <Button
            variant="ghost"
            size="icon"
            aria-label="Previous match"
            onClick={() => {
              find.step(-1);
            }}
          >
            <ChevronLeftIcon />
          </Button>
          <Button
            variant="ghost"
            size="icon"
            aria-label="Next match"
            onClick={() => {
              find.step(1);
            }}
          >
            <ChevronRightIcon />
          </Button>
        </div>
      ) : null}
      <p role="status" className="text-sm tabular-nums text-muted-foreground">
        {statusText(state)}
      </p>
    </div>
  );
}

function statusText(state: FindState): string {
  switch (state.status) {
    case 'idle':
      return '';
    case 'searching':
      return 'Searching…';
    case 'failed':
      return 'The text could not be loaded. Press Enter to try again.';
    case 'no-text':
      return 'No text has been recognised in this document yet.';
    case 'done':
      return state.matches.length === 0
        ? 'Not found'
        : `${state.position + 1} of ${state.matches.length}`;
  }
}
