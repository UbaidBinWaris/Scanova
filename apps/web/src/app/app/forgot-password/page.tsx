import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { AuthFrame } from '@/components/auth/auth-frame';
import { RecoverForm } from '@/components/auth/recover-form';
import { AppProviders } from '@/components/providers/query-provider';
import { requestInfo } from '@/server/request';

export const metadata: Metadata = { title: 'Set a new password' };

/**
 * Members only. It never redirects someone who is signed in: recovering signs in, and the
 * page (rendered again because the cookie changed) must stay to show the next code.
 */
export default async function ForgotPasswordPage(): Promise<ReactNode> {
  if ((await requestInfo()).surface !== 'site') {
    notFound();
  }
  return (
    <AppProviders>
      <AuthFrame
        surface="site"
        title="Set a new password"
        description="Use the recovery code you saved for your account."
      >
        <RecoverForm />
      </AuthFrame>
    </AppProviders>
  );
}
