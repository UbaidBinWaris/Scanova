/** How this browser puts a website among a device's apps. */
export type InstallWay =
  /** The browser offers it, and a button can open its question. */
  | 'ask'
  /** Safari on iPhone and iPad: only by hand, from the Share menu. */
  | 'share-menu'
  /** Safari on a Mac: only by hand, from the File menu. */
  | 'dock'
  /** It is open as an app already. */
  | 'installed'
  /** Perhaps from the browser's own menu; some browsers cannot do it at all. */
  | 'browser-menu';

/** Chrome's and Edge's event; not in TypeScript's library, because it is not a standard. */
export interface InstallPromptEvent extends Event {
  prompt(): Promise<unknown>;
}

export function installWay(browser: {
  readonly standalone: boolean;
  readonly canAsk: boolean;
  readonly userAgent: string;
  readonly touchPoints: number;
}): InstallWay {
  if (browser.standalone) {
    return 'installed';
  }
  if (browser.canAsk) {
    return 'ask';
  }
  // An iPad says that it is a Mac, but no Mac has a touchscreen.
  const mac = browser.userAgent.includes('Macintosh');
  if (/iPhone|iPad|iPod/u.test(browser.userAgent) || (mac && browser.touchPoints > 1)) {
    return 'share-menu';
  }
  return mac && !/Chrome|Firefox|Edg/u.test(browser.userAgent) ? 'dock' : 'browser-menu';
}

/**
 * The browser offers the installation once, soon after a page was loaded, and that can be
 * long before someone opens the page with the button. So the offer is kept here.
 */
let offer: InstallPromptEvent | null = null;
const listeners = new Set<() => void>();

function setOffer(next: InstallPromptEvent | null): void {
  offer = next;
  for (const listener of listeners) {
    listener();
  }
}

/** Starts listening; gives back how to stop. */
export function keepInstallOffer(target: Window): () => void {
  const onOffer = (event: Event): void => {
    // Chrome would show a bar of its own at the bottom of a phone's screen.
    event.preventDefault();
    setOffer(event as InstallPromptEvent);
  };
  const onInstalled = (): void => {
    setOffer(null);
  };
  target.addEventListener('beforeinstallprompt', onOffer);
  target.addEventListener('appinstalled', onInstalled);
  return () => {
    target.removeEventListener('beforeinstallprompt', onOffer);
    target.removeEventListener('appinstalled', onInstalled);
  };
}

export const installOffer = {
  subscribe: (listener: () => void): (() => void) => {
    listeners.add(listener);
    return () => {
      listeners.delete(listener);
    };
  },
  get: (): InstallPromptEvent | null => offer,
  /** Opens the browser's question. It can be asked once for each offer. */
  accept: async (): Promise<void> => {
    const asked = offer;
    setOffer(null);
    await asked?.prompt();
  },
};
