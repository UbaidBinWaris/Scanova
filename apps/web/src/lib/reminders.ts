import type { Document, DocumentReminder } from '@scanova/contracts/documents';
import { ReminderKindSchema, type ReminderKind } from '@scanova/contracts/enums';
import { addDays, daysBetween, formatDay } from './days';

/** What a reminder can be for, as the form asks it. */
export const REMINDER_KINDS: Readonly<Record<ReminderKind, string>> = {
  DUE: 'Something is due',
  EXPIRY: 'Something runs out',
  OTHER: 'Something else',
};

export function isReminderKind(value: unknown): value is ReminderKind {
  return ReminderKindSchema.safeParse(value).success;
}

/** When the phone tells the person for the first time; it always does so on the day itself too. */
export const DAYS_BEFORE_CHOICES: readonly { readonly days: number; readonly label: string }[] = [
  { days: 0, label: 'On the day' },
  { days: 1, label: '1 day before' },
  { days: 3, label: '3 days before' },
  { days: 7, label: '1 week before' },
  { days: 30, label: '1 month before' },
];

/** A bill needs a few days to be paid; a passport weeks to be renewed. */
export const USUAL_DAYS_BEFORE: Readonly<Record<ReminderKind, number>> = {
  DUE: 3,
  EXPIRY: 30,
  OTHER: 0,
};

export type ReminderState = 'later' | 'soon' | 'today' | 'past';

export function reminderState(reminder: DocumentReminder, today: string): ReminderState {
  if (reminder.date === today) {
    return 'today';
  }
  if (reminder.date < today) {
    return 'past';
  }
  return addDays(reminder.date, -reminder.daysBefore) <= today ? 'soon' : 'later';
}

const WORDS: Readonly<Record<ReminderKind, { ahead: string; past: string }>> = {
  DUE: { ahead: 'Due', past: 'Was due' },
  EXPIRY: { ahead: 'Expires', past: 'Expired' },
  OTHER: { ahead: 'Reminder', past: 'Reminder' },
};

/** "Due 12 Jan 2027", "Expires tomorrow", "Was due 3 Dec 2026". */
export function describeReminder(
  reminder: DocumentReminder,
  today: string,
  locale?: string,
): string {
  const words = WORDS[reminder.kind];
  switch (daysBetween(today, reminder.date)) {
    case 0:
      return `${words.ahead} today`;
    case 1:
      return `${words.ahead} tomorrow`;
    default:
      return `${reminder.date < today ? words.past : words.ahead} ${formatDay(reminder.date, locale)}`;
  }
}

/** "in 17 days" or "5 days ago"; nothing for the days that already say it. */
export function reminderDistance(reminder: DocumentReminder, today: string): string | null {
  const days = daysBetween(today, reminder.date);
  if (days === 0 || days === 1) {
    return null;
  }
  const count = Math.abs(days).toLocaleString('en-US');
  if (days > 0) {
    return `in ${count} days`;
  }
  return days === -1 ? 'yesterday' : `${count} days ago`;
}

/** The documents that have a reminder: what is overdue first, then what comes next. */
export function sortByReminder(documents: readonly Document[]): Document[] {
  return documents
    .filter((document) => document.reminder !== null)
    .sort(
      (a, b) =>
        (a.reminder?.date ?? '').localeCompare(b.reminder?.date ?? '') ||
        a.title.localeCompare(b.title),
    );
}
