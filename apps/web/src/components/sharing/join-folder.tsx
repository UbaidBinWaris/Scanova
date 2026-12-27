'use client';

import type { InvitationPreview } from '@scanova/contracts/sharing';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useState, useSyncExternalStore, type ReactNode } from 'react';
import { Button, buttonClasses } from '@/components/ui/button';
import { Alert, Skeleton } from '@/components/ui/feedback';
import { LocalTime, useIsClient } from '@/components/ui/local-time';
import type { ActionResult } from '@/lib/action-result';
import { ACCESS_TEXT, appInvitationHref, secretFromHash } from '@/lib/sharing';
import { invitationPath, PATHS, SHARED_PATH, sharedFolderPath, SIGN_UP_PATH } from '@/lib/surface';
import { acceptInvitation, lookAtInvitation } from '@/server/actions/sharing';
import { useAddressSecret } from './use-address-secret';

/**
 * Signing in or up leads away from this page, and an address after a redirect has no `#`
 * part. Until then the secret waits in this tab's own storage, which ends with the tab.
 */
const storageKey = (invitationId: string): string => `scanova.invitation.${invitationId}`;

function readStored(key: string): string | null {
  try {
    return secretFromHash(window.sessionStorage.getItem(key) ?? '');
  } catch {
    return null; // Storage can be switched off in the browser.
  }
}

function store(key: string, secret: string | null): void {
  try {
    if (secret === null) {
      window.sessionStorage.removeItem(key);
    } else {
      window.sessionStorage.setItem(key, secret);
    }
  } catch {
    // Without storage the invitation has to be opened again after signing in.
  }
}

const never = (): (() => void) => () => undefined;

/** An invitation to a shared folder: sign in or up first, then see what it is, then join. */
export function JoinFolder({
  invitationId,
  signedIn,
  signUpOpen,
  onPhone,
}: {
  invitationId: string;
  signedIn: boolean;
  signUpOpen: boolean;
  /** An Android phone: the app can take the invitation instead. */
  onPhone: boolean;
}): ReactNode {
  const isClient = useIsClient();
  const key = storageKey(invitationId);
  const fromAddress = useAddressSecret();
  const stored = useSyncExternalStore(
    never,
    () => readStored(key),
    () => null,
  );
  const secret = fromAddress ?? stored;
  useEffect(() => {
    if (fromAddress !== null) {
      store(key, fromAddress);
    }
  }, [fromAddress, key]);

  if (!isClient) {
    return <Skeleton className="h-24 w-full" />;
  }
  if (secret === null) {
    return (
      <Alert title="This address is not complete">
        Its last part is missing. Open the whole address you were sent, or copy and paste all of it.
      </Alert>
    );
  }
  const next = `?next=${encodeURIComponent(invitationPath(invitationId))}`;
  const inApp = onPhone ? (
    <a
      href={appInvitationHref(`${window.location.origin}${invitationPath(invitationId)}#${secret}`)}
      className={buttonClasses('ghost')}
    >
      Open in the Scanova app
    </a>
  ) : null;
  return (
    <div className="flex flex-col gap-4">
      {signedIn ? (
        <Invitation
          key={secret}
          invitationId={invitationId}
          secret={secret}
          onUsed={() => {
            store(key, null);
          }}
        >
          {inApp}
        </Invitation>
      ) : (
        <>
          <Link href={`${PATHS.site.signIn}${next}`} className={buttonClasses('primary')}>
            Sign in
          </Link>
          {signUpOpen ? (
            <Link href={`${SIGN_UP_PATH}${next}`} className={buttonClasses('secondary')}>
              Create an account
            </Link>
          ) : (
            <p className="text-xs text-muted-foreground">
              No account yet? Ask the person who runs this server for one.
            </p>
          )}
          {inApp}
        </>
      )}
    </div>
  );
}

function Invitation({
  invitationId,
  secret,
  onUsed,
  children,
}: {
  invitationId: string;
  secret: string;
  onUsed: () => void;
  /** Shown while the invitation still works. */
  children: ReactNode;
}): ReactNode {
  const router = useRouter();
  const [looked, setLooked] = useState<ActionResult<InvitationPreview> | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [joining, setJoining] = useState(false);
  const [failed, setFailed] = useState<string | null>(null);

  useEffect(() => {
    let left = false;
    void lookAtInvitation({ id: invitationId, secret })
      .catch(
        () => ({ ok: false, code: 'NETWORK_ERROR', message: 'You appear to be offline.' }) as const,
      )
      .then((result) => {
        if (!left) {
          setLooked(result);
        }
      });
    return () => {
      left = true;
    };
  }, [invitationId, secret, attempt]);

  if (looked === null) {
    return (
      <div role="status" aria-label="Looking at the invitation">
        <Skeleton className="h-24 w-full" />
      </div>
    );
  }
  if (!looked.ok) {
    return looked.code === 'NOT_FOUND' ? (
      <>
        <Alert title="This invitation does not work any more">
          It was used already, withdrawn, or is too old. Ask for a new one.
        </Alert>
        <Link href={SHARED_PATH} className={buttonClasses('secondary')}>
          Show my shared folders
        </Link>
      </>
    ) : (
      <>
        <Alert title="The invitation could not be opened">{looked.message}</Alert>
        <Button
          variant="secondary"
          onClick={() => {
            setLooked(null);
            setAttempt((value) => value + 1);
          }}
        >
          Try again
        </Button>
      </>
    );
  }
  const { folderName, ownerName, role, alreadyIn, expiresAt } = looked.data;
  const join = async (): Promise<void> => {
    setJoining(true);
    setFailed(null);
    const result = await acceptInvitation({ id: invitationId, secret }).catch(() => null);
    if (result?.ok === true) {
      onUsed();
      router.replace(sharedFolderPath(result.data.id));
      return;
    }
    setJoining(false);
    setFailed(result?.message ?? 'You appear to be offline. Try again.');
  };
  return (
    <>
      <div className="flex flex-col gap-1 rounded-lg border border-border bg-card p-6">
        <h2 className="break-words text-xl font-semibold" dir="auto">
          {folderName}
        </h2>
        <p className="text-sm text-muted-foreground">
          From <span dir="auto">{ownerName}</span> · {ACCESS_TEXT[role]}
        </p>
        <p className="text-xs text-muted-foreground">
          {alreadyIn ? (
            'You are in this folder already.'
          ) : (
            <>
              Everyone in it will see your name, and its owner your e-mail address. Works until{' '}
              <LocalTime iso={expiresAt} mode="date" />.
            </>
          )}
        </p>
      </div>
      {failed === null ? null : <Alert>{failed}</Alert>}
      <Button pending={joining} onClick={() => void join()}>
        {alreadyIn ? 'Open folder' : 'Join folder'}
      </Button>
      {children}
      <Link href={PATHS.site.home} className={buttonClasses('ghost')}>
        Not now
      </Link>
    </>
  );
}
