import type { RoutineState, ServerStatus } from '@scanova/contracts/admin';
import type { ReactNode } from 'react';
import { Badge, type BadgeTone } from '@/components/ui/badge';
import { Section } from '@/components/ui/card';
import { CopyButton } from '@/components/ui/copy-button';
import { PageHeader, ProgressBar } from '@/components/ui/feedback';
import { LocalTime } from '@/components/ui/local-time';
import { formatBytes, usagePercent } from '@/lib/format';

const STATE: Record<RoutineState, { label: string; tone: BadgeTone }> = {
  OK: { label: 'Working', tone: 'positive' },
  LATE: { label: 'Too long ago', tone: 'destructive' },
  NEVER: { label: 'Not made yet', tone: 'destructive' },
  OFF: { label: 'Not set up', tone: 'caution' },
  UNKNOWN: { label: 'Unknown', tone: 'neutral' },
};

/** infra/deploy/backup-setup.sh of the running release: it sets up, and it repairs. */
const SET_UP = 'sudo bash /opt/scanova/current/infra/deploy/backup-setup.sh';

/** What the server does by itself: backups, and the room it has left. */
export function ServerPanel({ status }: { status: ServerStatus }): ReactNode {
  const { backup, secondCopy, disk } = status;
  return (
    <div className="flex flex-col gap-8">
      <PageHeader
        title="Server"
        description="Whether the backups work, and how much room is left. Restoring is done on the server itself."
      />

      <Section
        title="Nightly backup"
        description="The databases, the keys and the settings, every night on the server’s own disk. Seven days are kept. The documents themselves are not in it: they are in the second copy."
        actions={<StateBadge state={backup.state} />}
      >
        <div className="flex flex-col gap-4">
          <Facts
            facts={[
              ['Last backup', <Time key="time" iso={backup.finishedAt} />],
              ['Size', formatBytes(backup.bytes)],
            ]}
          />
          {backup.state === 'LATE' || backup.state === 'NEVER' ? (
            <Commands
              text="Run this on the server. It repairs the nightly backup and makes one right away:"
              commands={[SET_UP]}
            />
          ) : null}
          {backup.state === 'UNKNOWN' ? <NotKnown /> : null}
        </div>
      </Section>

      <Section
        title="Second copy"
        description="Everything, documents included, encrypted in another place. It is what remains when the server’s disk breaks or the server is stolen."
        actions={<StateBadge state={secondCopy.state} />}
      >
        <div className="flex flex-col gap-4">
          {secondCopy.place !== null ? (
            <Facts
              facts={[
                ['Last copy', <Time key="time" iso={secondCopy.finishedAt} />],
                ['Place', secondCopy.place === 'S3' ? 'Cloud storage (S3)' : 'Folder or disk'],
                ['Files', secondCopy.files?.toLocaleString('en-US') ?? '—'],
                ['Size', formatBytes(secondCopy.bytes)],
              ]}
            />
          ) : null}
          {secondCopy.state === 'OFF' ? (
            <>
              <p className="max-w-prose text-sm">
                Without it, the documents exist only once, on this server’s disk.
              </p>
              <Commands
                text="Run one of these on the server. The first is for a USB disk, the second for cloud storage (it asks for the address and the access key):"
                commands={[
                  `${SET_UP} --second-copy /mnt/usb/scanova`,
                  `${SET_UP} --second-copy s3`,
                ]}
              />
            </>
          ) : null}
          {secondCopy.state === 'LATE' || secondCopy.state === 'NEVER' ? (
            <Commands
              text="Is the disk connected, or the cloud storage reachable? This shows what went wrong:"
              commands={['sudo journalctl -u scanova-second-copy.service -n 50']}
            />
          ) : null}
          {secondCopy.state === 'UNKNOWN' ? <NotKnown /> : null}
        </div>
      </Section>

      <Section
        title="Disk space"
        description="Of the disk Scanova runs on. Other programs on this server use it too."
        actions={
          disk === null ? (
            <StateBadge state="UNKNOWN" />
          ) : (
            <Badge tone={disk.low ? 'destructive' : 'positive'}>
              {disk.low ? 'Almost full' : 'Enough'}
            </Badge>
          )
        }
      >
        {disk === null ? (
          <NotKnown />
        ) : (
          <div className="flex flex-col gap-2">
            <p className="text-sm">
              <span className="font-medium">{formatBytes(disk.freeBytes)} free</span>{' '}
              <span className="text-muted-foreground">of {formatBytes(disk.totalBytes)}</span>
            </p>
            <ProgressBar
              value={usagePercent(disk.totalBytes - disk.freeBytes, disk.totalBytes) ?? 0}
              label="Disk space used"
              tone={disk.low ? 'destructive' : 'primary'}
            />
            {disk.low ? (
              <p className="max-w-prose pt-2 text-sm">
                Make room soon: with a full disk nobody can save documents, and new versions cannot
                be installed.
              </p>
            ) : null}
          </div>
        )}
      </Section>
    </div>
  );
}

function StateBadge({ state }: { state: RoutineState }): ReactNode {
  return <Badge tone={STATE[state].tone}>{STATE[state].label}</Badge>;
}

function Time({ iso }: { iso: string | null }): ReactNode {
  return iso === null ? '—' : <LocalTime iso={iso} />;
}

function Facts({ facts }: { facts: readonly (readonly [string, ReactNode])[] }): ReactNode {
  return (
    <dl className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
      {facts.map(([label, value]) => (
        <div key={label} className="flex flex-col gap-1">
          <dt className="text-xs text-muted-foreground">{label}</dt>
          <dd className="text-sm font-medium tabular-nums">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

function NotKnown(): ReactNode {
  return (
    <p className="max-w-prose text-sm text-muted-foreground">
      The server could not read its own record of this. The log of the api service says why.
    </p>
  );
}

function Commands({ text, commands }: { text: string; commands: readonly string[] }): ReactNode {
  return (
    <div className="flex flex-col gap-2">
      <p className="max-w-prose text-sm">{text}</p>
      <ul className="flex flex-col gap-2">
        {commands.map((command) => (
          <li
            key={command}
            className="flex flex-col gap-2 rounded border border-border bg-surface-low p-4 sm:flex-row sm:items-center sm:justify-between"
          >
            <code className="min-w-0 select-all break-words font-mono text-xs">{command}</code>
            <span className="shrink-0">
              <CopyButton value={command} label="Copy command" />
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
