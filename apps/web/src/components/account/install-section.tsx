'use client';

import { useSyncExternalStore, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Section } from '@/components/ui/card';
import { installOffer, installWay, type InstallWay } from '@/lib/install-app';

const HOW: Record<Exclude<InstallWay, 'ask'>, string> = {
  installed: 'Scanova is open as an app on this device.',
  'share-menu': 'In Safari, tap Share, then “Add to Home Screen”.',
  dock: 'In Safari, open the File menu and choose “Add to Dock”.',
  'browser-menu':
    'Open the menu of your browser and look for “Install” or “Add to Home Screen”. In Chrome and Edge there can also be an icon for it in the address bar. Some browsers cannot do this.',
};

const STANDALONE = '(display-mode: standalone)';

function subscribe(listener: () => void): () => void {
  const display = window.matchMedia(STANDALONE);
  display.addEventListener('change', listener);
  const forget = installOffer.subscribe(listener);
  return () => {
    display.removeEventListener('change', listener);
    forget();
  };
}

function currentWay(): InstallWay {
  return installWay({
    standalone: window.matchMedia(STANDALONE).matches,
    canAsk: installOffer.get() !== null,
    userAgent: navigator.userAgent,
    touchPoints: navigator.maxTouchPoints,
  });
}

export function InstallSection(): ReactNode {
  const way = useSyncExternalStore(subscribe, currentWay, () => null);
  return (
    <Section
      title="Install as an app"
      description="Gives Scanova its own window and its own icon among your apps. It is the same website: it needs a connection to your server, and no documents are kept on this device."
    >
      {way === 'ask' ? (
        <Button variant="secondary" onClick={() => void installOffer.accept()}>
          Install Scanova
        </Button>
      ) : (
        <p className="max-w-prose text-sm">{way === null ? null : HOW[way]}</p>
      )}
    </Section>
  );
}
