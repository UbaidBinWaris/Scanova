'use client';

import { MAX_TAG_LENGTH, type Document } from '@scanova/contracts/documents';
import { useMemo, useState, type FormEvent, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { CheckIcon, PlusIcon } from '@/components/ui/icons';
import { cn } from '@/lib/cn';
import { tagKey } from '@/lib/filters';
import { pluralize } from '@/lib/format';
import { planTags, sharedTags } from '@/lib/several';
import { normaliseTags } from '@/lib/validation';
import { changeDocuments } from './several';
import { useDocumentUpdate } from './use-document-update';

/** Puts tags on several documents, or takes them off. A tag nobody touches stays where it is. */
export function TagSeveralDialog({
  documents,
  onClose,
  onSaved,
}: {
  documents: readonly Document[];
  onClose: () => void;
  onSaved: () => void;
}): ReactNode {
  const { pending, run } = useDocumentUpdate();
  const before = useMemo(() => sharedTags(documents), [documents]);
  const [added, setAdded] = useState<readonly string[]>([]);
  /** What the person decided about tags in use: on all of them, or on none. */
  const [decided, setDecided] = useState<ReadonlyMap<string, boolean>>(new Map());
  const [draft, setDraft] = useState('');
  const [error, setError] = useState<string | undefined>();

  const typed = draft.split(',').filter((tag) => tag.trim() !== '');
  const tooLong = typed.some((tag) => tag.trim().length > MAX_TAG_LENGTH);
  const addTyped = (): boolean => {
    if (tooLong) {
      setError(`A tag can have at most ${MAX_TAG_LENGTH} characters.`);
      return false;
    }
    setAdded(normaliseTags([...added, ...typed]));
    setDraft('');
    return true;
  };

  const save = (): void => {
    if (tooLong) {
      addTyped();
      return;
    }
    const used = before.map(({ tag }) => tag);
    const changes = planTags(documents, {
      add: normaliseTags([...used.filter((tag) => decided.get(tag) === true), ...added, ...typed]),
      remove: used.filter((tag) => decided.get(tag) === false),
    });
    run(() => changeDocuments(changes), {
      done: 'Tags saved',
      onDone: () => {
        onClose();
        onSaved();
      },
    });
  };

  const chip = (tag: string, state: 'all' | 'some' | 'none', onClick: () => void): ReactNode => (
    <li key={tagKey(tag)}>
      <button
        type="button"
        aria-pressed={state === 'some' ? 'mixed' : state === 'all'}
        onClick={onClick}
        className={cn(
          'inline-flex min-h-11 items-center gap-2 rounded-full border px-4 text-sm font-medium transition-colors sm:min-h-9',
          state === 'all'
            ? 'border-transparent bg-primary-container text-primary-on-container'
            : state === 'some'
              ? 'border-dashed border-outline text-foreground hover:bg-surface-high'
              : 'border-border text-muted-foreground line-through hover:bg-surface-high',
        )}
      >
        {state === 'all' ? <CheckIcon width={14} height={14} /> : null}
        <span dir="auto">{tag}</span>
        {state === 'some' ? <span className="text-xs text-muted-foreground">on some</span> : null}
      </button>
    </li>
  );

  return (
    <Dialog
      open
      onClose={onClose}
      title={`Tags of ${pluralize(documents.length, 'document')}`}
      description="Choose a tag to put it on all of them, choose it again to take it off."
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button
            pending={pending}
            disabled={typed.length === 0 && added.length === 0 && decided.size === 0}
            onClick={save}
          >
            Save tags
          </Button>
        </>
      }
    >
      {before.length + added.length > 0 ? (
        <ul className="flex flex-wrap gap-2" aria-label="Tags">
          {before.map(({ tag, onAll }) => {
            const choice = decided.get(tag);
            const state = choice === undefined ? (onAll ? 'all' : 'some') : choice ? 'all' : 'none';
            return chip(tag, state, () => {
              setDecided(new Map(decided).set(tag, state !== 'all'));
            });
          })}
          {added.map((tag) =>
            chip(tag, 'all', () => {
              setAdded(added.filter((candidate) => candidate !== tag));
            }),
          )}
        </ul>
      ) : null}
      <form
        className="flex items-end gap-2"
        onSubmit={(event: FormEvent) => {
          event.preventDefault();
          addTyped();
        }}
      >
        <Field id="several-tag" label="New tag" error={error} className="flex-1">
          <Input
            dir="auto"
            value={draft}
            maxLength={MAX_TAG_LENGTH * 4}
            placeholder="e.g. tax, 2026"
            {...fieldAria('several-tag', error)}
            onChange={(event) => {
              setDraft(event.target.value);
              setError(undefined);
            }}
          />
        </Field>
        <Button type="submit" variant="secondary" disabled={typed.length === 0}>
          <PlusIcon width={18} height={18} />
          Add tag
        </Button>
      </form>
    </Dialog>
  );
}
