'use client';

import { zodResolver } from '@hookform/resolvers/zod';
import {
  DEFAULT_LINK_DAYS,
  LINK_DAYS_CHOICES,
  MAX_LINK_PASSWORD_LENGTH,
  type ShareLink,
} from '@scanova/contracts/sharing';
import { useState, type ReactNode } from 'react';
import { useForm, useWatch } from 'react-hook-form';
import { useServerAction } from '@/components/providers/use-server-action';
import { Button } from '@/components/ui/button';
import { Alert } from '@/components/ui/feedback';
import { Field, fieldAria, Input, Select } from '@/components/ui/field';
import { LocalTime } from '@/components/ui/local-time';
import { pluralize } from '@/lib/format';
import { LinkFormSchema, type LinkFormValues } from '@/lib/validation';
import { createLink } from '@/server/actions/sharing';
import { AddressBox } from './address-box';

const PASSWORD_HINT = 'Tell it to them another way, for example by phone.';

/** Makes a link to documents, then shows its address. */
export function LinkForm({
  documentIds,
  children,
}: {
  documentIds: readonly string[];
  /** Below the form, until there is a link to show. */
  children?: ReactNode;
}): ReactNode {
  const { pending, run } = useServerAction('links');
  const [created, setCreated] = useState<ShareLink | null>(null);
  const [failed, setFailed] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    control,
    formState: { errors },
  } = useForm<LinkFormValues>({
    resolver: zodResolver(LinkFormSchema),
    defaultValues: { days: String(DEFAULT_LINK_DAYS), withPassword: false, password: '' },
  });
  const withPassword = useWatch({ control, name: 'withPassword' });

  if (created !== null) {
    return (
      <div className="flex flex-col gap-4">
        <AddressBox id="link-address" label="The link is ready" address={created.url} />
        <p className="text-sm text-muted-foreground">
          Anyone with this address can see{' '}
          {created.documents.length === 1 ? 'the document' : 'the documents'}
          {created.hasPassword ? ', once they type the password,' : ''} until{' '}
          <LocalTime iso={created.expiresAt} />. You can end it sooner under Shared.
        </p>
      </div>
    );
  }

  const onSubmit = handleSubmit(({ days, withPassword: wanted, password }) => {
    setFailed(null);
    run(() => createLink({ documentIds, days: Number(days), ...(wanted ? { password } : {}) }), {
      onDone: setCreated,
      onFailed: setFailed,
    });
  });
  return (
    <>
      <form onSubmit={(event) => void onSubmit(event)} noValidate className="flex flex-col gap-4">
        {failed === null ? null : <Alert>{failed}</Alert>}
        <p className="text-sm text-muted-foreground">
          For someone without an account. They see the pages and the title, never your notes, tags
          or original photos.
        </p>
        <Field id="link-days" label="Works for">
          <Select {...fieldAria('link-days', undefined)} {...register('days')}>
            {LINK_DAYS_CHOICES.map((days) => (
              <option key={days} value={days}>
                {pluralize(days, 'day')}
              </option>
            ))}
          </Select>
        </Field>
        <label className="flex min-h-11 w-fit cursor-pointer items-center gap-2 text-sm font-medium sm:min-h-9">
          <input type="checkbox" className="h-4 w-4 accent-primary" {...register('withPassword')} />
          Ask for a password
        </label>
        {withPassword ? (
          <Field
            id="link-password"
            label="Password"
            error={errors.password?.message}
            hint={PASSWORD_HINT}
          >
            {/* Readable on purpose: it is made up here to be told to someone. */}
            <Input
              type="text"
              autoComplete="off"
              autoCapitalize="none"
              spellCheck={false}
              maxLength={MAX_LINK_PASSWORD_LENGTH}
              {...fieldAria('link-password', errors.password?.message, PASSWORD_HINT)}
              {...register('password')}
            />
          </Field>
        ) : null}
        <Button type="submit" pending={pending} className="sm:self-end">
          Create link
        </Button>
      </form>
      {children}
    </>
  );
}
