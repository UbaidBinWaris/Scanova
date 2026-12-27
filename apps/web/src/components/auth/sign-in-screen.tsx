import Link from 'next/link';
import { notFound, redirect } from 'next/navigation';
import type { ReactNode } from 'react';
import { Alert } from '@/components/ui/feedback';
import {
  PATHS,
  RECOVER_PATH,
  safeReturnPath,
  SIGN_UP_PATH,
  userTypeFits,
  type Surface,
} from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { requestInfo } from '@/server/request';
import { readSession } from '@/server/session/server';
import { AuthFrame } from './auth-frame';
import { SignInForm } from './sign-in-form';

/** The one sign-in form, rendered on the member host and on the admin host. */
export async function SignInScreen({
  surface,
  searchParams,
}: {
  surface: Surface;
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}): Promise<ReactNode> {
  const info = await requestInfo();
  if (info.surface !== surface) {
    notFound();
  }
  const session = await readSession(info);
  if (session !== null && userTypeFits(session.userType, surface)) {
    redirect(session.mustChangePassword ? PATHS[surface].password : PATHS[surface].home);
  }
  const params = await searchParams;
  const next = safeReturnPath(params.next, surface);
  const expired = params.expired === '1';
  const deleted = surface === 'site' && params.deleted === '1';
  const server = surface === 'site' ? await getApi().serverInfo({ clientIp: info.clientIp }) : null;
  // Not knowing is no reason to hide it: the sign-up page asks again.
  const signUpOpen = server?.ok !== true || server.data.features.signup;

  return (
    <AuthFrame
      surface={surface}
      title={surface === 'admin' ? 'Sign in to the admin console' : 'Sign in to your documents'}
      description={
        surface === 'admin'
          ? 'For administrators only. Every sign-in is recorded in the audit log.'
          : 'One account for this website and the Scanova app.'
      }
    >
      {expired ? <Alert tone="info">Your session ended. Sign in again to continue.</Alert> : null}
      {deleted ? (
        <Alert tone="info" title="Your account is deleted">
          Your documents are gone from this server, and every phone and browser is signed out.
        </Alert>
      ) : null}
      <SignInForm next={next} />
      {surface === 'site' ? (
        <div className="flex flex-col gap-4">
          <Link
            className="inline-flex min-h-11 w-fit items-center text-sm font-medium text-primary underline-offset-4 hover:underline sm:min-h-0"
            href={RECOVER_PATH}
          >
            Forgot your password?
          </Link>
          <p className="text-xs text-muted-foreground">
            {signUpOpen ? (
              <>
                No account yet?{' '}
                <Link
                  className="font-medium text-primary underline-offset-4 hover:underline"
                  href={`${SIGN_UP_PATH}${next === null ? '' : `?next=${encodeURIComponent(next)}`}`}
                >
                  Create an account
                </Link>{' '}
                here, or in the app:{' '}
              </>
            ) : (
              'No account yet? Ask the person who runs this server for one, then '
            )}
            <a className="font-medium text-primary underline-offset-4 hover:underline" href="/">
              download the app
            </a>
            .
          </p>
        </div>
      ) : null}
    </AuthFrame>
  );
}
