'use client';

import { useEffect, type ReactNode } from 'react';
import { keepInstallOffer } from '@/lib/install-app';

/** Remembers that the browser can install the website, for the button on the account page. */
export function InstallOfferKeeper(): ReactNode {
  useEffect(() => keepInstallOffer(window), []);
  return null;
}
