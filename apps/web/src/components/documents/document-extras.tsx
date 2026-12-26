'use client';

import type { Document } from '@scanova/contracts/documents';
import { useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { BellIcon, CheckIcon, NoteIcon, PencilIcon } from '@/components/ui/icons';
import { useIsClient } from '@/components/ui/local-time';
import { localDay } from '@/lib/days';
import { DAYS_BEFORE_CHOICES } from '@/lib/reminders';
import { setDocumentReminder } from '@/server/actions/documents';
import { NoteDialog } from './note-dialog';
import { ReminderBadge } from './reminder-badge';
import { ReminderDialog } from './reminder-dialog';
import { useDocumentUpdate } from './use-document-update';

type Open = 'note' | 'reminder' | null;

/** The person's own words about the document, and the day they want to be reminded of. */
export function DocumentExtras({ document }: { document: Document }): ReactNode {
  const [open, setOpen] = useState<Open>(null);
  const { pending, run } = useDocumentUpdate();
  const close = (): void => {
    setOpen(null);
  };
  const client = useIsClient();
  const { note, reminder } = document;
  const over = client && reminder !== null && reminder.date < localDay();
  const editable = document.trashedAt === null;
  if (!editable && note === '' && reminder === null) {
    return null;
  }
  return (
    <section aria-label="Note and reminder" className="flex flex-col gap-4">
      {reminder !== null ? (
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-lg border border-border bg-card px-4 py-3">
          <div className="flex min-w-0 flex-1 basis-60 flex-wrap items-center gap-x-3 gap-y-1">
            <h2 className="sr-only">Reminder</h2>
            <ReminderBadge reminder={reminder} distance />
            <span className="text-xs text-muted-foreground">
              {over
                ? 'Mark it as done, or choose another day.'
                : `Your phone reminds you ${whenText(reminder.daysBefore)}.`}
            </span>
          </div>
          {editable ? (
            <div className="flex gap-1">
              <Button
                variant="ghost"
                size="sm"
                aria-label="Change reminder"
                onClick={() => {
                  setOpen('reminder');
                }}
              >
                <PencilIcon width={16} height={16} />
                Change
              </Button>
              <Button
                variant="secondary"
                size="sm"
                pending={pending}
                aria-label="Mark reminder as done"
                onClick={() => {
                  run(() => setDocumentReminder({ id: document.id, reminder: null }), {
                    done: 'Reminder done',
                  });
                }}
              >
                <CheckIcon width={16} height={16} />
                Done
              </Button>
            </div>
          ) : null}
        </div>
      ) : null}

      {note !== '' ? (
        <div className="flex flex-col gap-2 rounded-lg border border-border bg-card p-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 text-sm font-medium">
              <NoteIcon width={16} height={16} />
              Note
            </h2>
            {editable ? (
              <Button
                variant="ghost"
                size="sm"
                aria-label="Edit note"
                onClick={() => {
                  setOpen('note');
                }}
              >
                <PencilIcon width={16} height={16} />
                Edit
              </Button>
            ) : null}
          </div>
          <p className="max-w-prose whitespace-pre-line break-words text-sm leading-6" dir="auto">
            {note}
          </p>
        </div>
      ) : null}

      {editable && (note === '' || reminder === null) ? (
        <div className="flex flex-wrap gap-2">
          {reminder === null ? (
            <Button
              variant="secondary"
              size="sm"
              onClick={() => {
                setOpen('reminder');
              }}
            >
              <BellIcon width={16} height={16} />
              Add reminder
            </Button>
          ) : null}
          {note === '' ? (
            <Button
              variant="secondary"
              size="sm"
              onClick={() => {
                setOpen('note');
              }}
            >
              <NoteIcon width={16} height={16} />
              Add note
            </Button>
          ) : null}
        </div>
      ) : null}

      {open === 'note' ? <NoteDialog document={document} onClose={close} /> : null}
      {open === 'reminder' ? <ReminderDialog document={document} onClose={close} /> : null}
    </section>
  );
}

function whenText(daysBefore: number): string {
  if (daysBefore === 0) {
    return 'on the day';
  }
  const known = DAYS_BEFORE_CHOICES.find((choice) => choice.days === daysBefore);
  return `${known?.label ?? `${String(daysBefore)} days before`} and on the day`;
}
