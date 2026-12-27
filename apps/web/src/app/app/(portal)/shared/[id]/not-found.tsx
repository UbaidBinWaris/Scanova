import type { Metadata } from 'next';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { buttonClasses } from '@/components/ui/button';
import { EmptyState } from '@/components/ui/feedback';
import { UsersIcon } from '@/components/ui/icons';
import { SHARED_PATH } from '@/lib/surface';

export const metadata: Metadata = { title: 'Not shared any more' };

/** Whoever had this open may have been removed a moment ago; the server does not say which it was. */
export default function SharedNotFound(): ReactNode {
  return (
    <>
      <h1 className="sr-only">Not shared with you</h1>
      <EmptyState
        icon={<UsersIcon />}
        title="This is not shared with you, or not any more"
        description="The folder may be gone, you may no longer be in it, or the document was taken out."
        action={
          <Link href={SHARED_PATH} className={buttonClasses('primary')}>
            Show shared folders
          </Link>
        }
      />
    </>
  );
}
