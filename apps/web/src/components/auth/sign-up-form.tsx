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
import { SignUpSchema } from '@/lib/validation';
import { signUp } from '@/server/actions/auth';

type FormInput = z.input<typeof SignUpSchema>;
type FormOutput = z.output<typeof SignUpSchema>;

const EMAIL_HINT = 'Only for signing in. Scanova sends no mail.';
const PASSWORD_HINT = `At least ${MIN_PASSWORD_LENGTH} characters. A few unrelated words make a strong one.`;
const FIELDS = ['name', 'email', 'password', 'confirmPassword'] as const;

/** Creates an account, then shows its first recovery code (null: it could not be made). */
export function SignUpForm({
  next,
}: {
  /** Where to go afterwards, e.g. the invitation that led here. */
  next: string | null;
}): ReactNode {
  const router = useRouter();
  const [created, setCreated] = useState<{ recoveryCode: string | null } | null>(null);
  const {
    register,
    handleSubmit,
    setError,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<FormInput, unknown, FormOutput>({
    resolver: zodResolver(SignUpSchema),
    defaultValues: { name: '', email: '', password: '', confirmPassword: '' },
  });

  const onSubmit = handleSubmit(async (values) => {
    const result = await signUp(values);
    if (result.ok) {
      reset();
      setCreated(result.data);
      return;
    }
    const known = FIELDS.filter((field) => result.fieldErrors?.[field] !== undefined);
    for (const field of known) {
      setError(
        field,
        { message: result.fieldErrors?.[field] ?? result.message },
        { shouldFocus: true },
      );
    }
    if (known.length === 0) {
      setError('root', { message: result.message });
    }
  });

  if (created !== null) {
    const { recoveryCode } = created;
    const goOn = next === null ? 'Open my documents' : 'Go on';
    return (
      <div className="flex flex-col gap-6">
        <p role="status" className="text-sm">
          {recoveryCode === null
            ? 'Your account is ready and you are signed in. A recovery code could not be made just now: make one in your account settings, so that a forgotten password does not lock you out.'
            : 'Your account is ready and you are signed in. This is your recovery code. It lets you set a new password if you forget yours.'}
        </p>
        {recoveryCode === null ? null : <RecoveryCode code={recoveryCode} />}
        <Button
          className="w-full"
          onClick={() => {
            router.replace(next ?? PATHS.site.home);
          }}
        >
          {recoveryCode === null ? goOn : `I have saved it, ${goOn.toLowerCase()}`}
        </Button>
      </div>
    );
  }
  return (
    <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
      {errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null}
      <Field id="name" label="Your name" error={errors.name?.message}>
        <Input
          type="text"
          autoComplete="name"
          {...fieldAria('name', errors.name?.message)}
          {...register('name')}
        />
      </Field>
      <Field id="email" label="E-mail" error={errors.email?.message} hint={EMAIL_HINT}>
        <Input
          type="email"
          autoComplete="username"
          inputMode="email"
          autoCapitalize="none"
          spellCheck={false}
          {...fieldAria('email', errors.email?.message, EMAIL_HINT)}
          {...register('email')}
        />
      </Field>
      <Field id="password" label="Password" error={errors.password?.message} hint={PASSWORD_HINT}>
        <Input
          type="password"
          autoComplete="new-password"
          {...fieldAria('password', errors.password?.message, PASSWORD_HINT)}
          {...register('password')}
        />
      </Field>
      <Field
        id="confirmPassword"
        label="Repeat the password"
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
        Create account
      </Button>
      <p className="mt-4 flex flex-wrap items-center gap-x-1 text-sm text-muted-foreground">
        Already have an account?
        <Link
          className="inline-flex min-h-11 items-center font-medium text-primary underline-offset-4 hover:underline sm:min-h-0"
          href={`${PATHS.site.signIn}${next === null ? '' : `?next=${encodeURIComponent(next)}`}`}
        >
          Sign in
        </Link>
      </p>
    </form>
  );
}
