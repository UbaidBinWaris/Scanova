import type { ReactNode } from 'react';
import { Button } from './button';
import { Dialog } from './dialog';

/** Asked before unsaved changes are given up. */
export function DiscardDialog({
  description,
  onKeep,
  onDiscard,
}: {
  description: string;
  onKeep: () => void;
  onDiscard: () => void;
}): ReactNode {
  return (
    <Dialog
      open
      onClose={onKeep}
      title="Discard your changes?"
      description={description}
      footer={
        <>
          <Button variant="ghost" onClick={onKeep}>
            Keep editing
          </Button>
          <Button variant="destructive" onClick={onDiscard}>
            Discard changes
          </Button>
        </>
      }
    />
  );
}
