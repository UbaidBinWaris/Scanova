'use client';

import { zodResolver } from '@hookform/resolvers/zod';
import { useState, type ReactNode } from 'react';
import { useForm } from 'react-hook-form';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Alert } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { TrashIcon } from '@/components/ui/icons';
import { DeleteAccountSchema, type DeleteAccountValues } from '@/lib/validation';
import { deleteAccount } from '@/server/actions/account';

/** The quiet button in the account settings; the question itself is asked in a dialog. */
export function DeleteAccount(): ReactNode {
  const [open, setOpen] = useState(false);
  const close = (): void => {
    setOpen(false);
  };
  return (
    <>
      <Button
        variant="danger"
        className="border border-destructive/60"
        onClick={() => {
          setOpen(true);
        }}
      >
        <TrashIcon width={18} height={18} />
        Delete account
      </Button>
      {/* Mounted only while open, so the password never outlives the dialog. */}
      {open ? <DeleteAccountDialog onClose={close} /> : null}
    </>
  );
}

function DeleteAccountDialog({ onClose }: { onClose: () => void }): ReactNode {
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<DeleteAccountValues>({
    resolver: zodResolver(DeleteAccountSchema),
    defaultValues: { currentPassword: '', understood: false },
  });

  const onSubmit = handleSubmit(async (values) => {
    // Success leaves this page: the action signs out and redirects.
    const result = await deleteAccount(values);
    if (result.ok) {
      return;
    }
    const field = result.fieldErrors?.currentPassword;
    if (field === undefined) {
      setError('root', { message: result.message });
    } else {
      setError('currentPassword', { message: field }, { shouldFocus: true });
    }
  });

  return (
    <Dialog
      open
      onClose={onClose}
      title="Delete your account?"
      description="This happens at once and cannot be undone, not even by the person who runs the server."
    >
      <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
        {errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null}
        <ul className="flex list-disc flex-col gap-1 pl-5 text-sm">
          <li>
            Every document on the server is deleted, private ones too, with its photos, notes and
            reminders.
          </li>
          <li>Every phone and browser is signed out.</li>
          <li>Documents that a phone has stored itself stay on that phone.</li>
        </ul>
        <p className="text-sm text-muted-foreground">
          Want to keep a copy? Close this and choose “Download everything” first, and wait until the
          download has finished.
        </p>
        <Field id="deletePassword" label="Your password" error={errors.currentPassword?.message}>
          <Input
            type="password"
            autoComplete="current-password"
            {...fieldAria('deletePassword', errors.currentPassword?.message)}
            {...register('currentPassword')}
          />
        </Field>
        <div className="flex flex-col gap-1.5">
          <label
            htmlFor="deleteUnderstood"
            className="flex min-h-11 items-center gap-2 text-sm sm:min-h-9"
          >
            <input
              type="checkbox"
              className="h-4 w-4 shrink-0 accent-primary"
              {...fieldAria('deleteUnderstood', errors.understood?.message)}
              {...register('understood')}
            />
            I understand that all my documents are deleted and nobody can bring them back
          </label>
          {errors.understood?.message !== undefined ? (
            <p
              id="deleteUnderstood-error"
              className="text-xs font-medium text-destructive"
              role="alert"
            >
              {errors.understood.message}
            </p>
          ) : null}
        </div>
        <div className="flex flex-col-reverse gap-2 pt-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Keep my account
          </Button>
          <Button type="submit" variant="destructive" pending={isSubmitting}>
            Delete account
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
