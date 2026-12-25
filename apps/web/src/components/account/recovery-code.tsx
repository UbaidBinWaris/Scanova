'use client';

import type { ReactNode } from 'react';
import { CopyButton } from '@/components/ui/copy-button';
import { Alert } from '@/components/ui/feedback';

/** A new recovery code, shown exactly once: the server keeps only its hash. */
export function RecoveryCode({ code }: { code: string }): ReactNode {
  return (
    <div className="flex flex-col gap-4">
      <Alert tone="info" title="Shown only now">
        Write it down, or keep it in a password manager. It works once: when you use it, you get a
        new one. Anyone who has it and knows your e-mail address can get into your account.
      </Alert>
      <div className="flex flex-col gap-2 rounded-lg border border-border bg-surface-low p-4">
        <span className="text-xs font-medium text-muted-foreground">Recovery code</span>
        {/* Breaks between the groups only, so it can be copied by hand line by line. */}
        <code className="select-all font-mono text-lg font-medium leading-8 tracking-wide">
          {code.split('-').map((group, index) => (
            <span key={index} className="inline-block whitespace-nowrap">
              {index === 0 ? group : `-${group}`}
            </span>
          ))}
        </code>
        <div>
          <CopyButton value={code} label="Copy code" />
        </div>
      </div>
    </div>
  );
}
