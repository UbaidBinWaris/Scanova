'use client';

import { zodResolver } from '@hookform/resolvers/zod';
import { useRouter } from 'next/navigation';
import { useState, type ReactNode } from 'react';
import { useForm } from 'react-hook-form';
import { Button } from '@/components/ui/button';
import { Alert } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { LocalTime } from '@/components/ui/local-time';
import { CreateRecoveryCodeSchema, type CreateRecoveryCodeValues } from '@/lib/validation';
import { createRecoveryCode } from '@/server/actions/account';
import { RecoveryCode } from './recovery-code';

/** Account settings: whether there is a recovery code, and making one. */
export function RecoveryCodeForm({ createdAt }: { createdAt: string | null }): ReactNode {
  const router = useRouter();
  const [code, setCode] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    setError,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<CreateRecoveryCodeValues>({
    resolver: zodResolver(CreateRecoveryCodeSchema),
    defaultValues: { currentPassword: '' },
  });

  const onSubmit = handleSubmit(async (values) => {
    const result = await createRecoveryCode(values);
    if (result.ok) {
      reset();
      setCode(result.data.code);
      return;
    }
    const field = result.fieldErrors?.currentPassword;
    if (field === undefined) {
      setError('root', { message: result.message });
    } else {
      setError('currentPassword', { message: field });
    }
  });

  if (code !== null) {
    return (
      <div className="flex flex-col gap-4">
        <RecoveryCode code={code} />
        <div>
          <Button
            onClick={() => {
              setCode(null);
              router.refresh();
            }}
          >
            I have saved it
          </Button>
        </div>
      </div>
    );
  }
  return (
    <form
      onSubmit={(event) => void onSubmit(event)}
      noValidate
      className="flex max-w-md flex-col gap-4"
    >
      {errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null}
      <p className="text-sm">
        {createdAt === null ? (
          'You have no recovery code yet.'
        ) : (
          <>
            Made on <LocalTime iso={createdAt} mode="date" />. A new code replaces it, and the old
            one stops working.
          </>
        )}
      </p>
      <Field id="recoveryPassword" label="Your password" error={errors.currentPassword?.message}>
        <Input
          type="password"
          autoComplete="current-password"
          {...fieldAria('recoveryPassword', errors.currentPassword?.message)}
          {...register('currentPassword')}
        />
      </Field>
      <div>
        <Button type="submit" variant="secondary" pending={isSubmitting}>
          {createdAt === null ? 'Create recovery code' : 'Create new code'}
        </Button>
      </div>
    </form>
  );
}
