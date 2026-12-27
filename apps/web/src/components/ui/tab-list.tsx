'use client';

import { useRef, type KeyboardEvent, type ReactNode } from 'react';
import { cn } from '@/lib/cn';

export interface TabItem<Value extends string> {
  readonly value: Value;
  readonly label: string;
  /** The id of the `role="tabpanel"` element it shows. */
  readonly panelId: string;
}

/** The place in the list a key leads to, or null for a key that is not for tabs. */
export function tabAfterKey(key: string, index: number, count: number): number | null {
  switch (key) {
    case 'ArrowRight':
      return (index + 1) % count;
    case 'ArrowLeft':
      return (index + count - 1) % count;
    case 'Home':
      return 0;
    case 'End':
      return count - 1;
    default:
      return null;
  }
}

/**
 * Tabs as the keyboard expects them (WAI-ARIA tabs pattern): the list is one stop for the
 * Tab key, and the arrow keys, Home and End choose. Each tab has the id `${id}-${value}`.
 */
export function TabList<Value extends string>({
  id,
  label,
  items,
  selected,
  onSelect,
  look = 'line',
}: {
  id: string;
  label: string;
  items: readonly TabItem<Value>[];
  selected: Value;
  onSelect: (value: Value) => void;
  look?: 'line' | 'pill';
}): ReactNode {
  const list = useRef<HTMLDivElement>(null);
  const onKeyDown = (event: KeyboardEvent): void => {
    const index = items.findIndex(({ value }) => value === selected);
    const place = tabAfterKey(event.key, index, items.length);
    const next = place === null ? undefined : items[place];
    if (next === undefined || event.altKey || event.ctrlKey || event.metaKey) {
      return;
    }
    event.preventDefault();
    onSelect(next.value);
    list.current?.querySelector<HTMLElement>(`#${id}-${next.value}`)?.focus();
  };
  return (
    <div
      ref={list}
      role="tablist"
      aria-label={label}
      onKeyDown={onKeyDown}
      className={cn(
        'flex gap-1',
        look === 'line' ? 'border-b border-border' : 'rounded-lg bg-surface-low p-1',
      )}
    >
      {items.map((item) => {
        const active = item.value === selected;
        return (
          <button
            key={item.value}
            type="button"
            role="tab"
            id={`${id}-${item.value}`}
            aria-selected={active}
            aria-controls={item.panelId}
            tabIndex={active ? 0 : -1}
            onClick={() => {
              onSelect(item.value);
            }}
            className={cn(
              'min-h-11 text-sm font-medium sm:min-h-9',
              look === 'line' ? '-mb-px border-b-2 px-4' : 'flex-1 rounded px-2',
              look === 'line' && (active ? 'border-primary' : 'border-transparent'),
              look === 'pill' && active && 'bg-primary-container text-primary-on-container',
              look === 'line' && active && 'text-foreground',
              !active && 'text-muted-foreground hover:text-foreground',
            )}
          >
            {item.label}
          </button>
        );
      })}
    </div>
  );
}
