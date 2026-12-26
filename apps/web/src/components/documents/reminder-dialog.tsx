'use client';

import type { Document } from '@scanova/contracts/documents';
import type { ReminderKind } from '@scanova/contracts/enums';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, fieldAria, Input, Select } from '@/components/ui/field';
import { isDay, localDay } from '@/lib/days';
import {
  DAYS_BEFORE_CHOICES,
  REMINDER_KINDS,
  USUAL_DAYS_BEFORE,
  isReminderKind,
} from '@/lib/reminders';
import { setDocumentReminder } from '@/server/actions/documents';
import { useDocumentUpdate } from './use-document-update';

export function ReminderDialog({
  document,
  onClose,
}: {
  document: Document;
  onClose: () => void;
}): ReactNode {
  const { reminder } = document;
  const { pending, run } = useDocumentUpdate();
  const [kind, setKind] = useState<ReminderKind>(reminder?.kind ?? 'DUE');
  const [date, setDate] = useState(reminder?.date ?? '');
  const [daysBefore, setDaysBefore] = useState(reminder?.daysBefore ?? USUAL_DAYS_BEFORE.DUE);
  const [error, setError] = useState<string | undefined>();
  const today = localDay();
  // A number of days set elsewhere that is not one of the usual ones stays as it is.
  const choices = DAYS_BEFORE_CHOICES.some((choice) => choice.days === daysBefore)
    ? DAYS_BEFORE_CHOICES
    : [...DAYS_BEFORE_CHOICES, { days: daysBefore, label: `${String(daysBefore)} days before` }];

  const submit = (event: FormEvent): void => {
    event.preventDefault();
    if (!isDay(date)) {
      setError('Choose a day.');
      return;
    }
    if (date < today) {
      setError('Choose today or a later day.');
      return;
    }
    run(() => setDocumentReminder({ id: document.id, reminder: { date, kind, daysBefore } }), {
      done: 'Reminder saved',
      onDone: onClose,
    });
  };

  return (
    <Dialog
      open
      onClose={onClose}
      title={reminder === null ? 'Add a reminder' : 'Change reminder'}
      description="The Scanova app on your phone sends you the notification."
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <Field id="reminder-kind" label="What for">
          <Select
            {...fieldAria('reminder-kind', undefined)}
            value={kind}
            onChange={(event) => {
              const next = isReminderKind(event.target.value) ? event.target.value : 'OTHER';
              // Moves along with the kind until the person has chosen a time themselves.
              if (daysBefore === USUAL_DAYS_BEFORE[kind]) {
                setDaysBefore(USUAL_DAYS_BEFORE[next]);
              }
              setKind(next);
            }}
          >
            {Object.entries(REMINDER_KINDS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
        </Field>
        <Field id="reminder-date" label="Day" error={error}>
          <Input
            type="date"
            required
            min={today}
            value={date}
            {...fieldAria('reminder-date', error)}
            onChange={(event) => {
              setDate(event.target.value);
              setError(undefined);
            }}
          />
        </Field>
        <Field
          id="reminder-before"
          label="Remind me"
          {...(daysBefore === 0 ? {} : { hint: 'And once more on the day itself.' })}
        >
          <Select
            {...fieldAria('reminder-before', undefined, daysBefore === 0 ? undefined : 'hint')}
            value={String(daysBefore)}
            onChange={(event) => {
              setDaysBefore(Number(event.target.value));
            }}
          >
            {choices.map(({ days, label }) => (
              <option key={days} value={String(days)}>
                {label}
              </option>
            ))}
          </Select>
        </Field>
        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" pending={pending}>
            Save reminder
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
