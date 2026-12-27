import type { Metadata } from 'next';
import type { ReactNode } from 'react';

/** Only the member website can be installed as an app: not the console, and not shared links. */
export const metadata: Metadata = {
  manifest: '/app/manifest.webmanifest',
  appleWebApp: { capable: true, title: 'Scanova', statusBarStyle: 'default' },
  icons: {
    icon: { url: '/favicon.svg', type: 'image/svg+xml' },
    apple: { url: '/app/icons/apple-touch-icon.png', sizes: '180x180' },
  },
};

export default function MemberLayout({ children }: { children: ReactNode }): ReactNode {
  return children;
}
