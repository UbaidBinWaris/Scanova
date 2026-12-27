import type { ReactNode } from 'react';
import { ConsoleNotices } from '@/components/admin/console-notices';
import { Shell } from '@/components/layout/shell';
import { AppProviders } from '@/components/providers/query-provider';
import { serverProblems } from '@/lib/server-status';
import { getApi } from '@/server/api/instance';
import { unwrap } from '@/server/guard';
import { requireSession } from '@/server/session/server';

export default async function ConsoleLayout({
  children,
}: {
  children: ReactNode;
}): Promise<ReactNode> {
  const { context } = await requireSession('admin');
  const api = getApi();
  const [meResult, server] = await Promise.all([api.me.get(context), api.admin.server(context)]);
  const me = unwrap(meResult, 'admin');
  return (
    <AppProviders>
      <Shell
        surface="admin"
        user={{ name: me.name, email: me.email }}
        notices={
          <ConsoleNotices
            // Without an answer there is no reminder; the page "Server" shows the error.
            problems={server.ok ? serverProblems(server.data) : []}
            twoStepOff={me.twoStepSince === null}
          />
        }
      >
        {children}
      </Shell>
    </AppProviders>
  );
}
