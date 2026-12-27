'use client';

import {
  INVITATION_DAYS,
  type CreatedInvitation,
  type SharedFolder,
} from '@scanova/contracts/sharing';
import type { SharedFolderRole } from '@scanova/contracts/enums';
import { useState, type ReactNode } from 'react';
import { useServerAction } from '@/components/providers/use-server-action';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Alert } from '@/components/ui/feedback';
import { inviteToFolder } from '@/server/actions/sharing';
import { AddressBox } from './address-box';

const ROLES: readonly (readonly [SharedFolderRole, string, string])[] = [
  ['VIEWER', 'Can look', 'Sees and downloads the documents.'],
  ['CONTRIBUTOR', 'Can add documents', 'Also puts their own documents in the folder.'],
];

/** Makes an invitation for one person. Its address is shown here once, and nowhere again. */
export function InviteDialog({
  folder,
  onClose,
}: {
  folder: SharedFolder;
  onClose: () => void;
}): ReactNode {
  const { pending, run } = useServerAction('shared-folders');
  const [role, setRole] = useState<SharedFolderRole>('VIEWER');
  const [created, setCreated] = useState<CreatedInvitation | null>(null);
  const [failed, setFailed] = useState<string | null>(null);
  if (created !== null) {
    return (
      <Dialog
        open
        onClose={onClose}
        title="The invitation is ready"
        description={`Send it to one person. It lets in the first one who uses it, within ${INVITATION_DAYS} days.`}
        footer={
          <Button variant="ghost" onClick={onClose}>
            Close
          </Button>
        }
      >
        <AddressBox id="invitation-address" label="Address" address={created.url} />
        <Alert tone="info" title="Shown only now">
          Copy it before you close this. If it gets lost, withdraw it and make another.
        </Alert>
      </Dialog>
    );
  }
  return (
    <Dialog
      open
      onClose={onClose}
      title="Invite someone"
      description="They need an account on this server, or make one when they open the invitation."
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button
            pending={pending}
            onClick={() => {
              setFailed(null);
              run(() => inviteToFolder({ id: folder.id, role }), {
                onDone: setCreated,
                onFailed: setFailed,
              });
            }}
          >
            Create invitation
          </Button>
        </>
      }
    >
      {failed === null ? null : <Alert>{failed}</Alert>}
      <fieldset className="flex flex-col gap-2">
        <legend className="pb-2 text-sm font-medium">What may they do?</legend>
        {ROLES.map(([value, label, explanation]) => (
          <label
            key={value}
            className="flex min-h-11 cursor-pointer items-start gap-2 rounded border border-border p-4 has-[:checked]:border-primary has-[:checked]:bg-primary-container/30"
          >
            <input
              type="radio"
              name="role"
              value={value}
              checked={role === value}
              className="mt-0.5 h-4 w-4 accent-primary"
              onChange={() => {
                setRole(value);
              }}
            />
            <span className="flex flex-col gap-1">
              <span className="text-sm font-medium">{label}</span>
              <span className="text-xs text-muted-foreground">{explanation}</span>
            </span>
          </label>
        ))}
      </fieldset>
    </Dialog>
  );
}
