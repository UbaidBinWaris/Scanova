'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useSyncExternalStore, type ReactNode } from 'react';
import { Button, buttonClasses } from '@/components/ui/button';
import { AlertIcon } from '@/components/ui/icons';
import { cn } from '@/lib/cn';

/** "Not now" lasts until the tab is closed. */
const PUT_OFF_KEY = 'scanova.two-step-reminder';
const listeners = new Set<() => void>();

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

function putOff(): void {
  window.sessionStorage.setItem(PUT_OFF_KEY, 'off');
  for (const listener of listeners) {
    listener();
  }
}

/** Above every page of the console: what needs the administrator. Not on the page it links to. */
export function ConsoleNotices({
  problems,
  twoStepOff,
}: {
  problems: readonly string[];
  twoStepOff: boolean;
}): ReactNode {
  const pathname = usePathname();
  const isPutOff = useSyncExternalStore(
    subscribe,
    () => window.sessionStorage.getItem(PUT_OFF_KEY) !== null,
    () => true,
  );
  const showProblems = problems.length > 0 && pathname !== '/admin/server';
  const showTwoStep = twoStepOff && !isPutOff && pathname !== '/admin/account';
  if (!showProblems && !showTwoStep) {
    return null;
  }
  return (
    <section aria-label="Needs your attention" className="flex flex-col gap-4">
      {showProblems ? (
        <Notice
          urgent
          title="The server needs you"
          text={problems.join(' ')}
          action={
            <Link href="/admin/server" className={buttonClasses('secondary', 'sm')}>
              Open Server
            </Link>
          }
        />
      ) : null}
      {showTwoStep ? (
        <Notice
          title="Protect the admin console with a second step"
          text="Then a password alone is not enough to sign in here: a code from your phone is needed too."
          action={
            <>
              <Button variant="ghost" size="sm" onClick={putOff}>
                Not now
              </Button>
              <Link href="/admin/account#two-step" className={buttonClasses('secondary', 'sm')}>
                Set up two-step sign-in
              </Link>
            </>
          }
        />
      ) : null}
    </section>
  );
}

function Notice({
  title,
  text,
  action,
  urgent = false,
}: {
  title: string;
  text: string;
  action: ReactNode;
  urgent?: boolean;
}): ReactNode {
  return (
    <div
      className={cn(
        'flex flex-col gap-4 rounded-lg border p-4 sm:flex-row sm:items-center sm:justify-between',
        urgent
          ? 'border-destructive/40 bg-destructive-container text-destructive-on-container'
          : 'border-border bg-surface-low',
      )}
    >
      <div className="flex items-start gap-2 text-sm">
        <AlertIcon className="mt-0.5 shrink-0" width={16} height={16} />
        <div className="flex max-w-prose flex-col gap-1">
          <p className="font-semibold">{title}</p>
          <p>{text}</p>
        </div>
      </div>
      <div className="flex shrink-0 flex-wrap gap-2">{action}</div>
    </div>
  );
}
