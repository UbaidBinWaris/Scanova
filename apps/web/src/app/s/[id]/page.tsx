import { UuidSchema } from '@scanova/contracts/common';
import type { Metadata } from 'next';
import { notFound, redirect } from 'next/navigation';
import type { ReactNode } from 'react';
import { AuthFrame } from '@/components/auth/auth-frame';
import { OpenLink } from '@/components/sharing/open-link';
import { OpenedLinkScreen } from '@/components/sharing/opened-link';
import { linkPath } from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { ApiRequestError } from '@/server/guard';
import { requestInfo } from '@/server/request';
import { visitContext } from '@/server/session/visit';

// What a chat shows as a preview: the same for every link, so it says nothing about this one.
export const metadata: Metadata = {
  title: 'Shared documents',
  description: 'Open this link in a browser to see the documents.',
};

/** A link (§5.6). Without a visit yet, the browser first hands over the secret in its address. */
export default async function LinkPage({
  params,
  searchParams,
}: {
  params: Promise<{ id: string }>;
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}): Promise<ReactNode> {
  const info = await requestInfo();
  const { id } = await params;
  const linkId = UuidSchema.safeParse(id);
  if (info.surface !== 'site' || !linkId.success) {
    notFound();
  }
  if (linkId.data !== id) {
    // The visit's cookie is kept for exactly this path.
    redirect(linkPath(linkId.data));
  }
  const context = await visitContext(info);
  const opened = context === null ? null : await getApi().visits.view(context, linkId.data);
  if (opened?.ok === true) {
    const { document } = await searchParams;
    return (
      <OpenedLinkScreen
        linkId={linkId.data}
        link={opened.data}
        documentId={typeof document === 'string' ? document : null}
      />
    );
  }
  if (opened !== null && opened.code !== 'NOT_FOUND') {
    throw new ApiRequestError(opened);
  }
  return (
    <AuthFrame
      surface="site"
      title="Shared documents"
      description="Someone has sent you a link to their documents."
    >
      <OpenLink linkId={linkId.data} />
    </AuthFrame>
  );
}
