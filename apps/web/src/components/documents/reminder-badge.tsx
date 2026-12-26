'use client';

import type { DocumentReminder } from '@scanova/contracts/documents';
import type { ReactNode } from 'react';
import { Badge, type BadgeTone } from '@/components/ui/badge';
import { BellIcon } from '@/components/ui/icons';
import { useIsClient } from '@/components/ui/local-time';
import { localDay } from '@/lib/days';
import {
  describeReminder,
  reminderDistance,
  reminderState,
  type ReminderState,
} from '@/lib/reminders';

const TONES: Readonly<Record<ReminderState, BadgeTone>> = {
  later: 'neutral',
  soon: 'caution',
  today: 'caution',
  past: 'destructive',
};

/** "Due 12 Jan 2027", coloured by how pressing it is. What day it is, only the browser knows. */
export function ReminderBadge({
  reminder,
  distance = false,
}: {
  reminder: DocumentReminder;
  /** Adds "in 17 days". */
  distance?: boolean;
}): ReactNode {
  const client = useIsClient();
  if (!client) {
    return (
      <Badge>
        <BellIcon width={12} height={12} />
        {reminder.date}
      </Badge>
    );
  }
  const today = localDay();
  const away = distance ? reminderDistance(reminder, today) : null;
  return (
    <Badge tone={TONES[reminderState(reminder, today)]}>
      <BellIcon width={12} height={12} />
      <time dateTime={reminder.date}>
        {describeReminder(reminder, today)}
        {away === null ? null : `, ${away}`}
      </time>
    </Badge>
  );
}
