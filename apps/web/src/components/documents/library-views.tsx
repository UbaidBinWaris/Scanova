'use client';

import type { ReactNode } from 'react';
import { BellIcon, FolderIcon, StarIcon, TrashIcon } from '@/components/ui/icons';
import { cn } from '@/lib/cn';
import { ALL_DOCUMENTS, isSameView, type Folder, type LibraryView } from '@/lib/library';

/** The parts of the library as a row of buttons: everything, favourites, reminders, each folder, the trash. */
export function LibraryViews({
  view,
  folders,
  reminders,
  onChange,
}: {
  view: LibraryView;
  folders: readonly Folder[];
  /** How many documents have a reminder; the button is only there when one does. */
  reminders: number;
  onChange: (view: LibraryView) => void;
}): ReactNode {
  const item = (
    target: LibraryView,
    label: string,
    icon?: ReactNode,
    count?: number,
  ): ReactNode => {
    const active = isSameView(view, target);
    return (
      <li key={`${target.kind}:${target.kind === 'folder' ? target.name : ''}`}>
        <button
          type="button"
          aria-pressed={active}
          onClick={() => {
            onChange(target);
          }}
          className={cn(
            'inline-flex min-h-11 items-center gap-2 whitespace-nowrap rounded-full border px-4 text-sm font-medium transition-colors sm:min-h-9',
            active
              ? 'border-transparent bg-primary-container text-primary-on-container'
              : 'border-border text-muted-foreground hover:bg-surface-high hover:text-foreground',
          )}
        >
          {icon}
          <span className="max-w-48 truncate" dir="auto">
            {label}
          </span>
          {count === undefined ? null : <span className="text-xs opacity-80">{count}</span>}
        </button>
      </li>
    );
  };
  return (
    <nav aria-label="Library" className="-mx-4 overflow-x-auto px-4 py-1 [scrollbar-width:none]">
      <ul className="flex gap-2">
        {item(ALL_DOCUMENTS, 'All documents')}
        {item({ kind: 'favorites' }, 'Favourites', <StarIcon width={16} height={16} />)}
        {reminders > 0 || view.kind === 'reminders'
          ? item({ kind: 'reminders' }, 'Reminders', <BellIcon width={16} height={16} />, reminders)
          : null}
        {folders.map((folder) =>
          item(
            { kind: 'folder', name: folder.name },
            folder.name,
            <FolderIcon width={16} height={16} />,
            folder.count,
          ),
        )}
        {item({ kind: 'trash' }, 'Trash', <TrashIcon width={16} height={16} />)}
      </ul>
    </nav>
  );
}
