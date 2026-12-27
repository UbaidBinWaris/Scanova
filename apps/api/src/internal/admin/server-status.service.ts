import { readFile, statfs } from 'node:fs/promises';
import { join } from 'node:path';
import { Inject, Injectable } from '@nestjs/common';
import { AppLogger } from '@scanova/config/logger';
import type { ApiConfig } from '@scanova/config/sections';
import type { RoutineState, ServerStatus } from '@scanova/contracts/admin';
import { IsoDateTimeSchema } from '@scanova/contracts/common';
import { z } from 'zod';
import { API_CONFIG, CLOCK, type Clock } from '../../platform/tokens.js';

const HOUR_MS = 60 * 60_000;
/** The backup runs every night; a server that was off catches up when it starts. */
const BACKUP_LATE_MS = 30 * HOUR_MS;
/** The same three days as in infra/deploy/deploy.sh: a disk may be unplugged for a night. */
const SECOND_COPY_LATE_MS = 72 * HOUR_MS;
/** Installing a new version takes 4 GB for a moment, and a full disk stops the databases. */
const DISK_LOW_BYTES = 10_000_000_000;

const count = z.number().int().nonnegative();
/** Written by publish_status in infra/scripts/lib.sh. */
const BackupFileSchema = z.object({ finishedAt: IsoDateTimeSchema, bytes: count });
const SecondCopyFileSchema = z.object({
  place: z.enum(['folder', 's3']),
  finishedAt: IsoDateTimeSchema.nullable(),
  files: count.nullable(),
  bytes: count.nullable(),
});

type FromFile<Value> = Value | 'MISSING' | 'UNREADABLE';

/** What the server does by itself at night, for the admin console (§7.4, §12.6). */
@Injectable()
export class ServerStatusService {
  public constructor(
    @Inject(API_CONFIG) private readonly config: ApiConfig,
    @Inject(CLOCK) private readonly clock: Clock,
    private readonly logger: AppLogger,
  ) {}

  public async status(): Promise<ServerStatus> {
    const directory = this.config.serverStatusDir;
    const [backup, secondCopy, disk] = await Promise.all([
      this.read(directory, 'backup.json', BackupFileSchema),
      this.read(directory, 'second-copy.json', SecondCopyFileSchema),
      this.disk(directory),
    ]);
    return {
      backup:
        typeof backup === 'string'
          ? { state: backup === 'MISSING' ? 'NEVER' : 'UNKNOWN', finishedAt: null, bytes: null }
          : { state: this.judge(backup.finishedAt, BACKUP_LATE_MS), ...backup },
      secondCopy:
        typeof secondCopy === 'string'
          ? {
              state: secondCopy === 'MISSING' ? 'OFF' : 'UNKNOWN',
              place: null,
              finishedAt: null,
              files: null,
              bytes: null,
            }
          : {
              ...secondCopy,
              state: this.judge(secondCopy.finishedAt, SECOND_COPY_LATE_MS),
              place: secondCopy.place === 's3' ? 'S3' : 'FOLDER',
            },
      disk,
    };
  }

  private judge(finishedAt: string | null, lateAfterMs: number): RoutineState {
    if (finishedAt === null) {
      return 'NEVER';
    }
    const age = this.clock().getTime() - Date.parse(finishedAt);
    return age > lateAfterMs ? 'LATE' : 'OK';
  }

  private async read<Schema extends z.ZodType>(
    directory: string | null,
    name: string,
    schema: Schema,
  ): Promise<FromFile<z.infer<Schema>>> {
    if (directory === null) {
      return 'UNREADABLE';
    }
    try {
      return schema.parse(JSON.parse(await readFile(join(directory, name), 'utf8')));
    } catch (error) {
      if (error instanceof Error && 'code' in error && error.code === 'ENOENT') {
        return 'MISSING';
      }
      this.logger.failure('admin.server_status_unreadable', error, { file: name });
      return 'UNREADABLE';
    }
  }

  /** Of the disk the folder is on: it is mounted from the server, so that is the server's own. */
  private async disk(directory: string | null): Promise<ServerStatus['disk']> {
    if (directory === null) {
      return null;
    }
    try {
      const { bavail, blocks, bsize } = await statfs(directory);
      const freeBytes = bavail * bsize;
      return { freeBytes, totalBytes: blocks * bsize, low: freeBytes < DISK_LOW_BYTES };
    } catch (error) {
      this.logger.failure('admin.disk_space_unknown', error);
      return null;
    }
  }
}
