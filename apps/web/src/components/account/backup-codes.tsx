'use client';

import type { ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { CopyButton } from '@/components/ui/copy-button';
import { Alert } from '@/components/ui/feedback';
import { DownloadIcon } from '@/components/ui/icons';

/** New backup codes, shown exactly once: the server keeps only their hashes. */
export function BackupCodes({
  codes,
  onSaved,
}: {
  codes: readonly string[];
  onSaved: () => void;
}): ReactNode {
  const asText = codes.join('\n');
  const save = (): void => {
    const url = URL.createObjectURL(
      new Blob([`Scanova backup codes. Each works once.\n\n${asText}\n`], { type: 'text/plain' }),
    );
    const link = document.createElement('a');
    link.href = url;
    link.download = 'scanova-backup-codes.txt';
    link.click();
    URL.revokeObjectURL(url);
  };
  return (
    <div className="flex flex-col gap-4">
      <Alert tone="info" title="Shown only now">
        These codes let you in when your phone is lost or broken. Each works once. Print them, or
        keep them in a password manager, but not only on the phone with the authenticator app.
      </Alert>
      <div className="flex flex-col gap-4 rounded-lg border border-border bg-surface-low p-4">
        <ul aria-label="Backup codes" className="grid grid-cols-1 gap-x-8 gap-y-2 sm:grid-cols-2">
          {codes.map((code) => (
            <li key={code}>
              <code className="select-all whitespace-nowrap font-mono text-base font-medium">
                {code}
              </code>
            </li>
          ))}
        </ul>
        <div className="flex flex-wrap gap-2">
          <CopyButton value={asText} label="Copy codes" />
          <Button variant="secondary" size="sm" onClick={save}>
            <DownloadIcon width={16} height={16} />
            Download codes
          </Button>
        </div>
      </div>
      <div>
        <Button onClick={onSaved}>I have saved them</Button>
      </div>
    </div>
  );
}
