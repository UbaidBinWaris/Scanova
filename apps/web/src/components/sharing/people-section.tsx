'use client';

import type {
  SharedFolder,
  SharedFolderMember,
  SharedFolderPeople,
} from '@scanova/contracts/sharing';
import type { SharedFolderRole } from '@scanova/contracts/enums';
import { useState, type ReactNode } from 'react';
import { useServerAction } from '@/components/providers/use-server-action';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Section } from '@/components/ui/card';
import { Dialog } from '@/components/ui/dialog';
import { LocalTime } from '@/components/ui/local-time';
import { removeFolderMember, withdrawInvitation } from '@/server/actions/sharing';

const ROLE_TEXT: Readonly<Record<SharedFolderRole, string>> = {
  VIEWER: 'Can look',
  CONTRIBUTOR: 'Can add documents',
};

/** Who is in a shared folder; its owner can remove people and take back invitations. */
export function PeopleSection({
  folder,
  people,
}: {
  folder: SharedFolder;
  people: SharedFolderPeople;
}): ReactNode {
  const { pending, run } = useServerAction('shared-folders');
  const [removing, setRemoving] = useState<SharedFolderMember | null>(null);
  const isOwner = folder.access === 'OWNER';
  const close = (): void => {
    setRemoving(null);
  };
  return (
    <Section title="People">
      <ul className="-my-4 divide-y divide-border">
        <PersonRow name={people.ownerName} isYou={isOwner} role="Owner" />
        {people.members.map((member) => (
          <PersonRow
            key={member.id}
            name={member.name}
            isYou={member.isYou}
            role={ROLE_TEXT[member.role]}
            detail={
              <>
                {member.email === null ? null : (
                  <>
                    <span className="break-all">{member.email}</span> ·{' '}
                  </>
                )}
                Joined <LocalTime iso={member.joinedAt} mode="date" />
              </>
            }
            action={
              isOwner ? (
                <Button
                  variant="danger"
                  size="sm"
                  aria-label={`Remove ${member.name}`}
                  onClick={() => {
                    setRemoving(member);
                  }}
                >
                  Remove
                </Button>
              ) : null
            }
          />
        ))}
        {people.invitations.map((invitation) => (
          <PersonRow
            key={invitation.id}
            name="Open invitation"
            role={ROLE_TEXT[invitation.role]}
            detail={
              <>
                For one person, until <LocalTime iso={invitation.expiresAt} />
              </>
            }
            action={
              <Button
                variant="danger"
                size="sm"
                pending={pending}
                onClick={() => {
                  run(() => withdrawInvitation({ id: folder.id, invitationId: invitation.id }), {
                    done: 'Invitation withdrawn',
                  });
                }}
              >
                Withdraw
              </Button>
            }
          />
        ))}
      </ul>
      {removing === null ? null : (
        <Dialog
          open
          onClose={close}
          title={`Remove ${removing.name}?`}
          description="They no longer see this folder, at once. The documents they put in it leave with them; copies they saved stay theirs."
          footer={
            <>
              <Button variant="ghost" onClick={close}>
                Cancel
              </Button>
              <Button
                variant="destructive"
                pending={pending}
                onClick={() => {
                  run(() => removeFolderMember({ id: folder.id, memberId: removing.id }), {
                    done: `${removing.name} is no longer in this folder`,
                    onDone: close,
                  });
                }}
              >
                Remove from folder
              </Button>
            </>
          }
        />
      )}
    </Section>
  );
}

function PersonRow({
  name,
  role,
  isYou = false,
  detail,
  action,
}: {
  name: string;
  role: string;
  isYou?: boolean;
  detail?: ReactNode;
  action?: ReactNode;
}): ReactNode {
  return (
    <li className="flex min-h-14 flex-wrap items-center justify-between gap-2 py-4">
      <div className="flex min-w-0 flex-col gap-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="min-w-0 break-words text-sm font-medium" dir="auto">
            {name}
          </span>
          {isYou ? <Badge tone="positive">You</Badge> : null}
          <Badge>{role}</Badge>
        </div>
        {detail === undefined ? null : (
          <span className="text-xs text-muted-foreground">{detail}</span>
        )}
      </div>
      {action}
    </li>
  );
}
