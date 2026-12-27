'use client';

import { useSyncExternalStore, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { CopyButton } from '@/components/ui/copy-button';
import { Field, fieldAria, Input } from '@/components/ui/field';
import { ShareIcon } from '@/components/ui/icons';

const never = (): (() => void) => () => undefined;

/** An address to pass on: to copy, and on phones to hand to a messenger. */
export function AddressBox({
  id,
  label,
  address,
}: {
  id: string;
  label: string;
  address: string;
}): ReactNode {
  const canShare = useSyncExternalStore(
    never,
    () => typeof navigator.share === 'function',
    () => false,
  );
  return (
    <div className="flex flex-col gap-2">
      <Field id={id} label={label}>
        <Input
          readOnly
          value={address}
          className="font-mono text-xs"
          {...fieldAria(id, undefined)}
          onFocus={(event) => {
            event.target.select();
          }}
        />
      </Field>
      <div className="flex flex-wrap gap-2">
        <CopyButton value={address} label="Copy link" variant="primary" />
        {canShare ? (
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              // Closing the system's sheet again is not a failure.
              navigator.share({ url: address }).catch(() => undefined);
            }}
          >
            <ShareIcon width={16} height={16} />
            Send
          </Button>
        ) : null}
      </div>
    </div>
  );
}
