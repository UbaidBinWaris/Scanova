'use client';

import { zodResolver } from '@hookform/resolvers/zod';
import { MAX_SHARED_FOLDER_NAME_LENGTH, type SharedFolder } from '@scanova/contracts/sharing';
import type { ReactNode } from 'react';
import { useForm } from 'react-hook-form';
import type { z } from 'zod';
import { useServerAction } from '@/components/providers/use-server-action';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { FolderNameInputSchema } from '@/lib/validation';
import { createSharedFolder, renameSharedFolder } from '@/server/actions/sharing';

/** Asks for the name of a new shared folder, or a new name for one. */
export function FolderNameDialog({
  folder,
  onClose,
  onSaved,
}: {
  /** Null: a new one. */
  folder: SharedFolder | null;
  onClose: () => void;
  onSaved?: (folder: SharedFolder) => void;
}): ReactNode {
  const { pending, run } = useServerAction('shared-folders');
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm<z.input<typeof FolderNameInputSchema>>({
    resolver: zodResolver(FolderNameInputSchema),
    defaultValues: { name: folder?.name ?? '' },
  });
  const onSubmit = handleSubmit(({ name }) => {
    run(
      () =>
        folder === null
          ? createSharedFolder({ name })
          : renameSharedFolder({ id: folder.id, name }),
      {
        done: folder === null ? `“${name}” is ready` : 'Renamed',
        onDone: (saved) => {
          onClose();
          onSaved?.(saved);
        },
        onFailed: (message) => {
          setError('name', { message });
        },
      },
    );
  });
  return (
    <Dialog
      open
      onClose={onClose}
      title={folder === null ? 'New shared folder' : 'Rename shared folder'}
      {...(folder === null
        ? { description: 'For people with an account on this server. You decide who gets in.' }
        : {})}
    >
      <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
        <Field id="shared-folder-name" label="Name" error={errors.name?.message}>
          <Input
            dir="auto"
            maxLength={MAX_SHARED_FOLDER_NAME_LENGTH}
            placeholder="e.g. Our flat"
            autoComplete="off"
            {...fieldAria('shared-folder-name', errors.name?.message)}
            {...register('name')}
          />
        </Field>
        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" pending={pending}>
            {folder === null ? 'Create folder' : 'Save name'}
          </Button>
        </div>
      </form>
    </Dialog>
  );
}
