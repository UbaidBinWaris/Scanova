import { UuidSchema } from '@scanova/contracts/common';
import type { Metadata } from 'next';
import { notFound, redirect } from 'next/navigation';
import type { ReactNode } from 'react';
import { AuthFrame } from '@/components/auth/auth-frame';
import { JoinFolder } from '@/components/sharing/join-folder';
import { PATHS, userTypeFits } from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { requestInfo } from '@/server/request';
import { readSession } from '@/server/session/server';

export const metadata: Metadata = {
  title: 'Invitation',
  description: 'Open this invitation in a browser to join a shared folder.',
};

/** An invitation to a shared folder (§5.6). Open to everyone: the person may not have an account yet. */
export default async function JoinPage({
  params,
}: {
  params: Promise<{ id: string }>;
}): Promise<ReactNode> {
  const info = await requestInfo();
  const id = UuidSchema.safeParse((await params).id);
  if (info.surface !== 'site' || !id.success) {
    notFound();
  }
  const session = await readSession(info);
  const signedIn = session !== null && userTypeFits(session.userType, 'site');
  if (signedIn && session.mustChangePassword) {
    redirect(PATHS.site.password);
  }
  const server = signedIn ? null : await getApi().serverInfo({ clientIp: info.clientIp });
  return (
    <AuthFrame
      surface="site"
      title="Join a shared folder"
      description={
        signedIn
          ? 'You have been invited. Look at who it is from before you join.'
          : 'You have been invited to look at documents together. Sign in to see the folder.'
      }
    >
      <JoinFolder
        invitationId={id.data}
        signedIn={signedIn}
        signUpOpen={server?.ok !== true || server.data.features.signup}
        onPhone={info.userAgent?.includes('Android') === true}
      />
    </AuthFrame>
  );
}
