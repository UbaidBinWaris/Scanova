'use client';

import { useEffect, useState, type ReactNode } from 'react';
import { Button, type ButtonVariant } from './button';
import { CheckIcon, CopyIcon } from './icons';
import { useToast } from './toast';

const SHOWN_FOR_MS = 2500;

/** Copies a text. The button itself says that it worked: a message elsewhere could be behind a dialog. */
export function CopyButton({
  value,
  label = 'Copy',
  variant = 'secondary',
}: {
  value: string;
  label?: string;
  variant?: ButtonVariant;
}): ReactNode {
  const { notify } = useToast();
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) {
      return;
    }
    const timer = window.setTimeout(() => {
      setCopied(false);
    }, SHOWN_FOR_MS);
    return () => {
      window.clearTimeout(timer);
    };
  }, [copied]);
  return (
    <Button
      variant={variant}
      size="sm"
      onClick={() => {
        navigator.clipboard.writeText(value).then(
          () => {
            setCopied(true);
          },
          () => {
            notify('Copying failed. Select the text and copy it instead.');
          },
        );
      }}
    >
      {copied ? <CheckIcon width={16} height={16} /> : <CopyIcon width={16} height={16} />}
      <span aria-live="polite">{copied ? 'Copied' : label}</span>
    </Button>
  );
}
