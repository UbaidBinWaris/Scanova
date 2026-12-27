import type { ReactNode } from 'react';
import { buttonClasses } from '@/components/ui/button';
import { Section } from '@/components/ui/card';
import { Alert } from '@/components/ui/feedback';
import { DownloadIcon } from '@/components/ui/icons';
import { formatBytes, pluralize } from '@/lib/format';
import { EXPORT_PATH } from '@/lib/surface';

/** What the download route sends people back with when there was no download. */
const PROBLEMS: Readonly<Record<string, string>> = {
  busy: 'A download of your documents is already running, or the server is busy with others. Try again in a minute.',
  failed: 'The download could not be started. Try again.',
};

/** Everything in the account as one ZIP: leaving is as easy as joining. */
export function ExportSection({
  storageUsedBytes,
  privateCount,
  problem,
}: {
  storageUsedBytes: number;
  /** Documents in the private folder: they are not in the ZIP. */
  privateCount: number;
  problem: string | undefined;
}): ReactNode {
  const message = problem === undefined ? undefined : PROBLEMS[problem];
  return (
    <Section
      title="Your data"
      description="Your documents are yours. Take all of them with you whenever you like."
    >
      <div className="flex flex-col gap-4">
        {message !== undefined ? <Alert>{message}</Alert> : null}
        <p className="max-w-prose text-sm">
          One ZIP file with every document as a PDF, sorted into your folders, and a list of titles,
          tags, notes and reminders that opens in any spreadsheet program.
        </p>
        <p className="max-w-prose text-sm text-muted-foreground">
          {storageUsedBytes > 0 ? `At most ${formatBytes(storageUsedBytes)}. ` : null}The files in
          it are not encrypted, so keep it somewhere safe. Not in it: documents in the trash and the
          original camera photos.
        </p>
        {privateCount > 0 ? (
          <Alert tone="info">
            {pluralize(privateCount, 'private document')} will be missing from it. To take those
            with you too, use “Save everything” in the app.
          </Alert>
        ) : null}
        <div>
          {/* A plain link without `download`: when it fails, the answer is a page to show. */}
          <a className={buttonClasses('secondary')} href={EXPORT_PATH}>
            <DownloadIcon width={18} height={18} />
            Download everything
          </a>
        </div>
      </div>
    </Section>
  );
}
