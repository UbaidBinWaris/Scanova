'use client';

import { zodResolver } from '@hookform/resolvers/zod';
import { MIN_PASSWORD_LENGTH } from '@scanova/contracts/auth';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState, type ReactNode } from 'react';
import { useForm } from 'react-hook-form';
import type { z } from 'zod';
import { RecoveryCode } from '@/components/account/recovery-code';
import { Button } from '@/components/ui/button';
import { Alert } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { PATHS } from '@/lib/surface';
import { RecoverSchema } from '@/lib/validation';
import { recover } from '@/server/actions/auth';

type FormInput = z.input<typeof RecoverSchema>;
type FormOutput = z.output<typeof RecoverSchema>;

const CODE_HINT = '20 letters and digits. Spaces, dashes and capital letters do not matter.';
const PASSWORD_HINT = `At least ${MIN_PASSWORD_LENGTH} characters. A few unrelated words make a strong one.`;

/** "Forgot your password?": signs in with a recovery code, then shows the next code. */
export function RecoverForm(): ReactNode {
  const router = useRouter();
  const [nextCode, setNextCode] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    setError,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<FormInput, unknown, FormOutput>({
    resolver: zodResolver(RecoverSchema),
    defaultValues: { email: '', recoveryCode: '', newPassword: '', confirmPassword: '' },
  });

  const onSubmit = handleSubmit(async (values) => {
    const result = await recover(values);
    if (result.ok) {
      reset();
      setNextCode(result.data.recoveryCode);
      return;
    }
    for (const [field, message] of Object.entries(result.fieldErrors ?? {})) {
      if (
        field === 'email' ||
        field === 'recoveryCode' ||
        field === 'newPassword' ||
        field === 'confirmPassword'
      ) {
        setError(field, { message });
      }
    }
    if (result.fieldErrors === undefined) {
      setError('root', { message: result.message });
    }
  });

  if (nextCode !== null) {
    return (
      <div className="flex flex-col gap-6">
        <p role="status" className="text-sm">
          Your new password is set and you are signed in. Every other device was signed out. The
          code you used is spent; this is your new one.
        </p>
        <RecoveryCode code={nextCode} />
        <Button
          className="w-full"
          onClick={() => {
            router.replace(PATHS.site.home);
          }}
        >
          I have saved it, open my documents
        </Button>
      </div>
    );
  }
  return (
    <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
      {errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null}
      <Field id="email" label="E-mail" error={errors.email?.message}>
        <Input
          type="email"
          autoComplete="username"
          inputMode="email"
          autoCapitalize="none"
          spellCheck={false}
          {...fieldAria('email', errors.email?.message)}
          {...register('email')}
        />
      </Field>
      <Field
        id="recoveryCode"
        label="Recovery code"
        error={errors.recoveryCode?.message}
        hint={CODE_HINT}
      >
        <Input
          type="text"
          autoComplete="off"
          autoCapitalize="characters"
          spellCheck={false}
          className="font-mono"
          {...fieldAria('recoveryCode', errors.recoveryCode?.message, CODE_HINT)}
          {...register('recoveryCode')}
        />
      </Field>
      <Field
        id="newPassword"
        label="New password"
        error={errors.newPassword?.message}
        hint={PASSWORD_HINT}
      >
        <Input
          type="password"
          autoComplete="new-password"
          {...fieldAria('newPassword', errors.newPassword?.message, PASSWORD_HINT)}
          {...register('newPassword')}
        />
      </Field>
      <Field
        id="confirmPassword"
        label="Repeat the new password"
        error={errors.confirmPassword?.message}
      >
        <Input
          type="password"
          autoComplete="new-password"
          {...fieldAria('confirmPassword', errors.confirmPassword?.message)}
          {...register('confirmPassword')}
        />
      </Field>
      <Button type="submit" pending={isSubmitting} className="mt-2 w-full">
        Set new password
      </Button>
      <div className="mt-4 flex flex-col gap-2 text-xs text-muted-foreground">
        <p>
          No recovery code? The person who runs this Scanova server can give you a temporary
          password. Your documents stay as they are.
        </p>
        <Link
          className="inline-flex min-h-11 w-fit items-center font-medium text-primary underline-offset-4 hover:underline sm:min-h-0"
          href={PATHS.site.signIn}
        >
          Back to sign-in
        </Link>
      </div>
    </form>
  );
}
