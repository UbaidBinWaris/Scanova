import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { SharedOverview } from '@/components/sharing/shared-overview';
import { getApi } from '@/server/api/instance';
import { unwrap } from '@/server/guard';
import { requireSession } from '@/server/session/server';

export const metadata: Metadata = { title: 'Shared' };

export default async function SharedPage(): Promise<ReactNode> {
  const { context } = await requireSession('site');
  const api = getApi();
  const [folders, links] = await Promise.all([
    api.sharedFolders.list(context),
    api.links.list(context),
  ]);
  return <SharedOverview folders={unwrap(folders, 'site')} links={unwrap(links, 'site')} />;
}
