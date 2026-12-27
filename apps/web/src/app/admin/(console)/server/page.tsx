import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { ServerPanel } from '@/components/admin/server-panel';
import { getApi } from '@/server/api/instance';
import { unwrap } from '@/server/guard';
import { requireSession } from '@/server/session/server';

export const metadata: Metadata = { title: 'Server' };

export default async function ServerPage(): Promise<ReactNode> {
  const { context } = await requireSession('admin');
  return <ServerPanel status={unwrap(await getApi().admin.server(context), 'admin')} />;
}
