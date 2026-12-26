'use client';

import { MAX_TITLE_LENGTH, type Document } from '@scanova/contracts/documents';
import { useMemo, useState, type FormEvent, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { pluralize } from '@/lib/format';
import { planTitles, type RenameMode } from '@/lib/several';
import { changeDocuments } from './several';
import { useDocumentUpdate } from './use-document-update';

const MODES: Readonly<Record<RenameMode, { label: string; field: string; example: string }>> = {
  number: { label: 'One name, numbered', field: 'Name', example: 'e.g. Lease' },
  prefix: { label: 'Words in front', field: 'Words in front', example: 'e.g. Taxes 2026' },
};

/** How many of the new titles are shown before they are saved. */
const PREVIEW = 3;

/** Renames several documents together, and shows which one gets which title first. */
export function RenameSeveralDialog({
  documents,
  onClose,
  onSaved,
}: {
  documents: readonly Document[];
  onClose: () => void;
  onSaved: () => void;
}): ReactNode {
  const { pending, run } = useDocumentUpdate();
  const [mode, setMode] = useState<RenameMode>('number');
  const [words, setWords] = useState('');
  const plan = useMemo(() => planTitles(documents, mode, words), [documents, mode, words]);

  const submit = (event: FormEvent): void => {
    event.preventDefault();
    run(() => changeDocuments(plan.map(({ id, title }) => ({ id, title }))), {
      done: `Renamed ${pluralize(plan.length, 'document')}`,
      onDone: () => {
        onClose();
        onSaved();
      },
    });
  };

  return (
    <Dialog open onClose={onClose} title={`Rename ${pluralize(documents.length, 'document')}`}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <fieldset className="flex flex-col gap-1">
          <legend className="sr-only">How to rename</legend>
          {Object.entries(MODES).map(([value, { label }]) => (
            <label key={value} className="flex min-h-11 items-center gap-2 text-sm sm:min-h-9">
              <input
                type="radio"
                name="rename-mode"
                className="h-4 w-4 accent-primary"
                checked={mode === value}
                onChange={() => {
                  setMode(value === 'prefix' ? 'prefix' : 'number');
                }}
              />
              {label}
            </label>
          ))}
        </fieldset>
        <Field id="rename-words" label={MODES[mode].field}>
          <Input
            dir="auto"
            value={words}
            maxLength={MAX_TITLE_LENGTH}
            placeholder={MODES[mode].example}
            {...fieldAria('rename-words', undefined)}
            onChange={(event) => {
              setWords(event.target.value);
            }}
          />
        </Field>
        {plan.length > 0 ? (
          <div className="flex flex-col gap-1 rounded-lg bg-surface p-4" aria-live="polite">
            <p className="text-xs text-muted-foreground">
              {mode === 'number' ? 'New titles, from the oldest scan to the newest' : 'New titles'}
            </p>
            <ul className="flex flex-col gap-2 pt-1 text-sm">
              {plan.slice(0, PREVIEW).map(({ id, title, before }) => (
                <li key={id} className="flex min-w-0 flex-col">
                  <span className="truncate font-medium" dir="auto">
                    {title}
                  </span>
                  <span className="truncate text-xs text-muted-foreground" dir="auto">
                    <span className="sr-only">Was: </span>
                    {before}
                  </span>
                </li>
              ))}
            </ul>
            {plan.length > PREVIEW ? (
              <p className="text-xs text-muted-foreground">
                and {(plan.length - PREVIEW).toLocaleString('en-US')} more
              </p>
            ) : null}
          </div>
        ) : null}
        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" pending={pending} disabled={plan.length === 0}>
            Rename {pluralize(documents.length, 'document')}
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
