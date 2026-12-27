'use client';

import { useSyncExternalStore } from 'react';
import { secretFromHash } from '@/lib/sharing';

function subscribe(listener: () => void): () => void {
  window.addEventListener('hashchange', listener);
  return () => {
    window.removeEventListener('hashchange', listener);
  };
}

/** The part of the address after the `#`, which the server never sees. Empty while it renders. */
export function useAddressHash(): string {
  return useSyncExternalStore(
    subscribe,
    () => window.location.hash,
    () => '',
  );
}

/** The secret in this page's address; null when it is missing or not complete. */
export function useAddressSecret(): string | null {
  return secretFromHash(useAddressHash());
}
