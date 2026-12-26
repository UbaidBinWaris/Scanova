'use client';

import { MAX_NOTE_LENGTH, type Document } from '@scanova/contracts/documents';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, fieldAria, Textarea } from '@/components/ui/field';
import { setDocumentNote } from '@/server/actions/documents';
import { useDocumentUpdate } from './use-document-update';

export function NoteDialog({
  document,
  onClose,
}: {
  document: Document;
  onClose: () => void;
}): ReactNode {
  const { pending, run } = useDocumentUpdate();
  const [text, setText] = useState(document.note);
  const removes = text.trim() === '' && document.note !== '';
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    run(() => setDocumentNote({ id: document.id, note: text }), {
      done: removes ? 'Note removed' : 'Note saved',
      onDone: onClose,
    });
  };
  const hint = `Search finds these words too. ${text.length.toLocaleString('en-US')} of ${MAX_NOTE_LENGTH.toLocaleString('en-US')} characters.`;
  return (
    <Dialog open onClose={onClose} title={document.note === '' ? 'Add a note' : 'Edit note'}>
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field id="note" label="Note" hint={hint}>
          <Textarea
            dir="auto"
            rows={6}
            value={text}
            maxLength={MAX_NOTE_LENGTH}
            placeholder="e.g. Paid by card on Monday, ask for the original"
            {...fieldAria('note', undefined, hint)}
            onChange={(event) => {
              setText(event.target.value);
            }}
          />
        </Field>
        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button
            type="submit"
            pending={pending}
            disabled={text.trim() === document.note && !removes}
          >
            {removes ? 'Remove note' : 'Save note'}
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
