import type { Metadata } from 'next';
import Link from 'next/link';
import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { AuthFrame } from '@/components/auth/auth-frame';
import { SignUpForm } from '@/components/auth/sign-up-form';
import { AppProviders } from '@/components/providers/query-provider';
import { buttonClasses } from '@/components/ui/button';
import { PATHS, safeReturnPath } from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { requestInfo } from '@/server/request';

export const metadata: Metadata = { title: 'Create an account' };

/**
 * Members only. It never redirects someone who is signed in: signing up signs in, and the
 * page (rendered again because the cookie changed) must stay to show the recovery code.
 */
export default async function SignUpPage({
  searchParams,
}: {
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}): Promise<ReactNode> {
  const { surface, clientIp } = await requestInfo();
  if (surface !== 'site') {
    notFound();
  }
  const server = await getApi().serverInfo({ clientIp });
  if (server.ok && !server.data.features.signup) {
    return (
      <AuthFrame
        surface="site"
        title="Sign-up is closed"
        description="On this server, accounts are made by the person who runs it. Ask them for one."
      >
        <Link className={buttonClasses('primary', 'md', 'w-full')} href={PATHS.site.signIn}>
          Go to sign-in
        </Link>
      </AuthFrame>
    );
  }
  return (
    <AppProviders>
      <AuthFrame
        surface="site"
        title="Create an account"
        description="One account for this website and the Scanova app: your documents are the same in both."
      >
        <SignUpForm next={safeReturnPath((await searchParams).next, surface)} />
      </AuthFrame>
    </AppProviders>
  );
}
