import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { DocumentsBrowser } from '@/components/documents/documents-browser';
import { getApi } from '@/server/api/instance';
import { requireSession } from '@/server/session/server';

export const metadata: Metadata = { title: 'Documents' };

export default async function DocumentsPage(): Promise<ReactNode> {
  const { context } = await requireSession('site');
  const hidden = await getApi().documents.countPrivate(context);
  // Only a line below the list: without it the documents are still worth showing.
  return <DocumentsBrowser privateCount={hidden.ok ? hidden.data.count : 0} />;
}
