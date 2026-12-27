'use client';

import Link from 'next/link';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Button, buttonClasses } from '@/components/ui/button';
import { ProgressBar } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { AlertIcon, CheckIcon, DocumentIcon, KeyIcon, XIcon } from '@/components/ui/icons';
import { pluralize } from '@/lib/format';
import { isFinished, isOnItsWay, type UploadItem } from '@/lib/upload-queue';
import { useUploads } from './uploads-provider';

function summary(items: readonly UploadItem[]): string {
  const open = items.filter(isOnItsWay).length;
  if (open > 0) {
    return items.length === 1
      ? 'Uploading 1 file'
      : `Uploading ${items.length - open + 1} of ${items.length} files`;
  }
  const locked = items.filter((item) => item.status === 'locked').length;
  if (locked > 0) {
    return `${pluralize(locked, 'file')} ${locked === 1 ? 'needs its' : 'need their'} password`;
  }
  const failed = items.filter((item) => item.status === 'failed').length;
  const done = items.length - failed;
  if (failed === 0) {
    return `${pluralize(done, 'file')} uploaded`;
  }
  return done === 0
    ? `${pluralize(failed, 'file')} not uploaded`
    : `${pluralize(done, 'file')} uploaded, ${failed} not uploaded`;
}

function statusText(item: UploadItem): string {
  switch (item.status) {
    case 'waiting':
      return 'Waiting';
    case 'preparing':
      return 'Getting ready…';
    case 'sending':
      // All bytes are out, but the server still checks and encrypts the end of them.
      return item.share >= 1 ? 'Saving…' : `${Math.floor(item.share * 100)}%`;
    case 'locked':
      return 'Locked with a password';
    case 'done':
      return 'Uploaded';
    case 'failed':
      return item.message ?? 'Not uploaded';
  }
}

/** The files being uploaded and what became of them, until the person clears the list. */
export function UploadList(): ReactNode {
  const { queue, items } = useUploads();
  if (items.length === 0) {
    return null;
  }
  return (
    <section
      aria-label="Uploads"
      className="overflow-hidden rounded-lg border border-border bg-card"
    >
      <div className="flex min-h-14 items-center justify-between gap-4 border-b border-border px-4">
        <h2 className="text-base font-medium" aria-live="polite">
          {summary(items)}
        </h2>
        {items.every(isFinished) ? (
          <Button
            variant="ghost"
            size="sm"
            onClick={() => {
              queue.clearFinished();
            }}
          >
            Clear list
          </Button>
        ) : null}
      </div>
      <ul className="max-h-72 divide-y divide-border overflow-y-auto">
        {items.map((item) => (
          <UploadRow key={item.key} item={item} />
        ))}
      </ul>
    </section>
  );
}

function UploadRow({ item }: { item: UploadItem }): ReactNode {
  const { queue } = useUploads();
  const failed = item.status === 'failed';
  return (
    <li className="flex min-h-14 flex-wrap items-center gap-x-4 gap-y-1 px-4 py-2">
      <span
        className={
          failed
            ? 'text-destructive'
            : item.status === 'done'
              ? 'text-primary'
              : 'text-muted-foreground'
        }
      >
        <StatusIcon status={item.status} />
      </span>
      <span className="flex min-w-0 flex-1 basis-40 flex-col gap-1">
        <span className="truncate text-sm font-medium" dir="auto">
          {item.name}
        </span>
        <span className={failed ? 'text-xs text-destructive' : 'text-xs text-muted-foreground'}>
          {statusText(item)}
        </span>
        {item.status === 'sending' ? (
          <ProgressBar value={item.share * 100} label={`Uploading ${item.name}`} />
        ) : null}
      </span>
      <span className="flex items-center gap-1">
        {item.documentId === null ? null : (
          <Link
            href={`/app/documents/${item.documentId}`}
            className={buttonClasses('ghost', 'sm')}
            aria-label={`Open ${item.name}`}
          >
            Open
          </Link>
        )}
        {item.canRetry ? (
          <Button
            variant="ghost"
            size="sm"
            aria-label={`Try again: ${item.name}`}
            onClick={() => {
              queue.retry(item.key);
            }}
          >
            Try again
          </Button>
        ) : null}
        {item.status === 'done' ? null : (
          <Button
            variant="ghost"
            size="icon"
            aria-label={failed ? `Remove ${item.name} from the list` : `Cancel ${item.name}`}
            onClick={() => {
              queue.remove(item.key);
            }}
          >
            <XIcon width={18} height={18} />
          </Button>
        )}
      </span>
      {item.status === 'locked' ? <UnlockForm item={item} /> : null}
    </li>
  );
}

function StatusIcon({ status }: { status: UploadItem['status'] }): ReactNode {
  switch (status) {
    case 'failed':
      return <AlertIcon />;
    case 'done':
      return <CheckIcon />;
    case 'locked':
      return <KeyIcon />;
    case 'waiting':
    case 'preparing':
    case 'sending':
      return <DocumentIcon />;
  }
}

const PASSWORD_HINT = 'Used once, in this browser, to open the PDF. It is not sent or kept.';

/** Shown until the password is right; the person can also take the file out of the list. */
function UnlockForm({ item }: { item: UploadItem }): ReactNode {
  const { queue } = useUploads();
  const [password, setPassword] = useState('');
  const id = `upload-password-${item.key}`;
  const error = item.message ?? undefined;
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    if (password !== '') {
      queue.unlock(item.key, password);
    }
  };
  return (
    <form
      onSubmit={submit}
      aria-label={`Unlock ${item.name}`}
      className="flex basis-full flex-col gap-2 py-2 sm:pl-9"
    >
      <Field id={id} label="Password of this PDF" error={error} hint={PASSWORD_HINT}>
        <div className="flex flex-col gap-2 sm:flex-row">
          <Input
            type="password"
            autoComplete="off"
            // Only after a wrong one: several files may be asking at once.
            autoFocus={error !== undefined}
            value={password}
            maxLength={1024}
            className="sm:max-w-80"
            {...fieldAria(id, error, PASSWORD_HINT)}
            onChange={(event) => {
              setPassword(event.target.value);
            }}
          />
          <Button type="submit" variant="secondary" disabled={password === ''}>
            Unlock PDF
          </Button>
        </div>
      </Field>
    </form>
  );
}
