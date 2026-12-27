import { describe, expect, it, vi } from 'vitest';
import { installOffer, installWay, keepInstallOffer } from './install-app';

const SAFARI_MAC =
  'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/19.0 Safari/605.1.15';
const CHROME_MAC =
  'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36';
const IPHONE =
  'Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/19.0 Mobile/15E148 Safari/604.1';
const FIREFOX = 'Mozilla/5.0 (X11; Linux x86_64; rv:150.0) Gecko/20100101 Firefox/150.0';

describe('installing the website as an app', () => {
  it('says how it goes in this browser', () => {
    const way = (
      userAgent: string,
      more: { standalone?: boolean; canAsk?: boolean; touchPoints?: number } = {},
    ): string =>
      installWay({ standalone: false, canAsk: false, touchPoints: 0, userAgent, ...more });
    expect(way(CHROME_MAC, { canAsk: true })).toBe('ask');
    expect(way(CHROME_MAC)).toBe('browser-menu');
    expect(way(CHROME_MAC, { standalone: true, canAsk: true })).toBe('installed');
    expect(way(SAFARI_MAC)).toBe('dock');
    expect(way(SAFARI_MAC, { touchPoints: 5 })).toBe('share-menu');
    expect(way(IPHONE, { touchPoints: 5 })).toBe('share-menu');
    expect(way(FIREFOX)).toBe('browser-menu');
  });

  it("keeps the browser's offer until it is used", async () => {
    const target = new EventTarget();
    const stop = keepInstallOffer(target as Window);
    const changed = vi.fn();
    const forget = installOffer.subscribe(changed);
    const prompt = vi.fn(() => Promise.resolve());
    const event = Object.assign(new Event('beforeinstallprompt', { cancelable: true }), { prompt });

    target.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
    expect(installOffer.get()).toBe(event);

    await installOffer.accept();
    expect(prompt).toHaveBeenCalledTimes(1);
    expect(installOffer.get()).toBeNull();
    expect(changed).toHaveBeenCalledTimes(2);

    stop();
    forget();
    target.dispatchEvent(event);
    expect(installOffer.get()).toBeNull();
  });
});
