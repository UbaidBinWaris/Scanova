'use client';

import type { ReactNode } from 'react';
import { RouteError } from '@/components/layout/route-error';

export default function LinkError({ reset }: { error: Error; reset: () => void }): ReactNode {
  return (
    <main className="mx-auto flex w-full max-w-6xl flex-col px-4 py-16">
      <RouteError reset={reset} />
    </main>
  );
}
