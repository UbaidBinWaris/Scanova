'use client';

import { useRouter } from 'next/navigation';
import { useCallback, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Alert, Skeleton } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { useIsClient } from '@/components/ui/local-time';
import { openLink } from '@/server/actions/visits';
import { useAddressSecret } from './use-address-secret';

/** By then the page has been drawn again with the documents, unless the cookie was refused. */
const COOKIE_WAIT_MS = 10_000;
const PASSWORD_HINT = 'The person who sent you the link knows it.';

type State =
  | { readonly status: 'opening' }
  | { readonly status: 'password'; readonly error: string | null }
  | { readonly status: 'failed'; readonly message: string };

/**
 * Opens a link: only this script can read the secret after the `#` and hand it to the server.
 * It goes with the first look at the page; the robots that make previews for chats run no
 * scripts, so they never open anything. Afterwards the server draws the documents instead.
 */
export function OpenLink({ linkId }: { linkId: string }): ReactNode {
  const isClient = useIsClient();
  const secret = useAddressSecret();
  const router = useRouter();
  const [state, setState] = useState<State>({ status: 'opening' });
  const [password, setPassword] = useState('');
  const [pending, setPending] = useState(false);
  const tried = useRef<string | null>(null);
  const timer = useRef(0);

  useEffect(
    () => () => {
      window.clearTimeout(timer.current);
    },
    [],
  );

  const open = useCallback(
    async (withSecret: string, withPassword?: string): Promise<void> => {
      setPending(true);
      const result = await openLink({
        id: linkId,
        secret: withSecret,
        ...(withPassword === undefined ? {} : { password: withPassword }),
      }).catch(() => ({ ok: false, code: 'NETWORK_ERROR', message: '' }) as const);
      setPending(false);
      if (result.ok) {
        router.refresh();
        timer.current = window.setTimeout(() => {
          setState({
            status: 'failed',
            message: 'Your browser did not keep the link open. Allow cookies for this page.',
          });
        }, COOKIE_WAIT_MS);
        return;
      }
      switch (result.code) {
        case 'LINK_PASSWORD_REQUIRED':
          setState({ status: 'password', error: null });
          return;
        case 'LINK_PASSWORD_WRONG':
          setState({ status: 'password', error: 'This is not the right password.' });
          return;
        case 'NOT_FOUND':
          setState({ status: 'failed', message: '' });
          return;
        case 'NETWORK_ERROR':
          setState({ status: 'failed', message: 'You appear to be offline.' });
          return;
        default:
          setState({ status: 'failed', message: result.message });
      }
    },
    [linkId, router],
  );

  useEffect(() => {
    // Once for each secret: React runs effects twice in development.
    if (secret !== null && tried.current !== secret) {
      tried.current = secret;
      void open(secret);
    }
  }, [secret, open]);

  if (isClient && secret === null) {
    return (
      <Alert title="This address is not complete">
        Its last part is missing. Open the whole address you were sent, or copy and paste all of it.
      </Alert>
    );
  }
  if (state.status === 'failed') {
    return state.message === '' ? (
      <Alert title="This link does not work any more">
        It has ended, or the address is not right. Ask the person who sent it for a new one.
      </Alert>
    ) : (
      <div className="flex flex-col items-start gap-4">
        <Alert title="The link could not be opened">{state.message}</Alert>
        <Button
          variant="secondary"
          pending={pending}
          onClick={() => {
            if (secret !== null) {
              setState({ status: 'opening' });
              void open(secret);
            }
          }}
        >
          Try again
        </Button>
      </div>
    );
  }
  if (state.status === 'password' && secret !== null) {
    const submit = (event: FormEvent): void => {
      event.preventDefault();
      if (password !== '') {
        void open(secret, password);
      }
    };
    return (
      <form onSubmit={submit} className="flex flex-col gap-4">
        <Field
          id="link-password"
          label="Password"
          error={state.error ?? undefined}
          hint={PASSWORD_HINT}
        >
          <Input
            type="password"
            autoComplete="off"
            autoFocus
            value={password}
            maxLength={1024}
            {...fieldAria('link-password', state.error ?? undefined, PASSWORD_HINT)}
            onChange={(event) => {
              setPassword(event.target.value);
            }}
          />
        </Field>
        <Button type="submit" pending={pending} disabled={password === ''} className="w-full">
          Open documents
        </Button>
      </form>
    );
  }
  return (
    <div className="flex flex-col gap-4" role="status">
      <span className="text-sm">Opening the documents…</span>
      <Skeleton className="h-24 w-full" />
      <noscript>This page needs JavaScript to open the link. Switch it on and reload.</noscript>
    </div>
  );
}
