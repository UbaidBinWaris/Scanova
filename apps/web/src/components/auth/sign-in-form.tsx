'use client';

import { zodResolver } from '@hookform/resolvers/zod';
import { useForm } from 'react-hook-form';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import type { z } from 'zod';
import { Button } from '@/components/ui/button';
import { Alert } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { SignInSchema } from '@/lib/validation';
import { signIn } from '@/server/actions/auth';

type FormInput = z.input<typeof SignInSchema>;
type FormOutput = z.output<typeof SignInSchema>;

/** E-mail and password; then, for an administrator with two-step sign-in, a code. */
export function SignInForm({ next }: { next: string | null }): ReactNode {
  const [step, setStep] = useState<'password' | 'app-code' | 'backup-code'>('password');
  const {
    register,
    unregister,
    handleSubmit,
    setError,
    setFocus,
    clearErrors,
    getValues,
    resetField,
    formState: { errors, isSubmitting },
  } = useForm<FormInput, unknown, FormOutput>({
    resolver: zodResolver(SignInSchema),
    defaultValues: { email: '', password: '', ...(next === null ? {} : { next }) },
  });

  // The field of the new step takes the focus; not the first one when the page opens.
  const shown = useRef(step);
  useEffect(() => {
    if (shown.current !== step) {
      shown.current = step;
      setFocus(step === 'password' ? 'password' : 'code');
    }
  }, [step, setFocus]);

  const backToPassword = (): void => {
    unregister('code');
    resetField('password');
    clearErrors();
    setStep('password');
  };

  const onSubmit = handleSubmit(async (values) => {
    // On success the action redirects; it only returns on failure.
    const result = await signIn(values);
    if (result === undefined || result.ok) {
      return;
    }
    if (result.code === 'TWO_STEP_REQUIRED') {
      setStep('app-code');
      return;
    }
    if (result.code === 'TWO_STEP_WRONG') {
      setError('code', { message: result.message }, { shouldFocus: true });
      return;
    }
    if (result.code === 'INVALID_CREDENTIALS') {
      // The password can have changed between the two steps.
      unregister('code');
      setStep('password');
    }
    if (result.fieldErrors?.email !== undefined) {
      setError('email', { message: result.fieldErrors.email });
    }
    setError('root', { message: result.message });
  });

  const problem = errors.root?.message !== undefined ? <Alert>{errors.root.message}</Alert> : null;

  if (step !== 'password') {
    const withApp = step === 'app-code';
    return (
      <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
        {problem}
        <p className="break-words text-sm">
          Second step for <span className="font-medium">{getValues('email')}</span>.
        </p>
        <Field
          key={step}
          id="code"
          label={withApp ? 'Code from your authenticator app' : 'Backup code'}
          hint={
            withApp
              ? 'Six digits. A new code appears every 30 seconds.'
              : 'One of the ten codes you saved. Each works once.'
          }
          error={errors.code?.message}
        >
          <Input
            type="text"
            autoComplete="one-time-code"
            inputMode={withApp ? 'numeric' : 'text'}
            autoCapitalize="none"
            spellCheck={false}
            className="font-mono text-base tracking-widest"
            {...fieldAria('code', errors.code?.message, 'hint')}
            {...register('code')}
          />
        </Field>
        <Button type="submit" pending={isSubmitting} className="mt-2 w-full">
          Sign in
        </Button>
        <div className="flex flex-wrap justify-between gap-2">
          <Button variant="ghost" size="sm" onClick={backToPassword}>
            Back
          </Button>
          <Button
            variant="ghost"
            size="sm"
            onClick={() => {
              unregister('code');
              clearErrors();
              setStep(withApp ? 'backup-code' : 'app-code');
            }}
          >
            {withApp ? 'Use a backup code' : 'Use the authenticator app'}
          </Button>
        </div>
      </form>
    );
  }

  return (
    <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
      {problem}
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
      <Field id="password" label="Password" error={errors.password?.message}>
        <Input
          type="password"
          autoComplete="current-password"
          {...fieldAria('password', errors.password?.message)}
          {...register('password')}
        />
      </Field>
      <Button type="submit" pending={isSubmitting} className="mt-2 w-full">
        Sign in
      </Button>
    </form>
  );
}
