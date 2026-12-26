import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { AccountScreen } from '@/components/account/account-screen';

export const metadata: Metadata = { title: 'Account' };

export default async function AccountPage({
  searchParams,
}: {
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}): Promise<ReactNode> {
  const { export: problem } = await searchParams;
  return AccountScreen({
    surface: 'site',
    exportProblem: typeof problem === 'string' ? problem : undefined,
  });
}
