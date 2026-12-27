import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { AppLogger } from '@scanova/config/logger';
import type { ApiConfig } from '@scanova/config/sections';
import { ServerStatusSchema, type ServerStatus } from '@scanova/contracts/admin';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ServerStatusService } from './server-status.service.js';

const NOW = new Date('2026-12-27T12:00:00Z');
const HOUR_MS = 60 * 60_000;
const hoursAgo = (hours: number): string =>
  new Date(NOW.getTime() - hours * HOUR_MS).toISOString().replace('.000Z', 'Z');

let directory: string;

beforeEach(async () => {
  directory = await mkdtemp(join(tmpdir(), 'scanova-status-'));
});

afterEach(async () => {
  await rm(directory, { recursive: true });
});

async function read(from: string | null = directory): Promise<ServerStatus> {
  const service = new ServerStatusService(
    { serverStatusDir: from } as ApiConfig,
    () => NOW,
    new AppLogger('fatal', 'api', () => undefined),
  );
  return ServerStatusSchema.parse(await service.status());
}

const put = (name: string, content: unknown): Promise<void> =>
  writeFile(join(directory, name), typeof content === 'string' ? content : JSON.stringify(content));

describe('the state of the server', () => {
  it('says when the last backup worked, and whether that is too long ago', async () => {
    expect((await read()).backup).toEqual({ state: 'NEVER', finishedAt: null, bytes: null });
    await put('backup.json', { finishedAt: hoursAgo(29), bytes: 12_345 });
    expect((await read()).backup).toEqual({
      state: 'OK',
      finishedAt: hoursAgo(29),
      bytes: 12_345,
    });
    await put('backup.json', { finishedAt: hoursAgo(31), bytes: 12_345 });
    expect((await read()).backup.state).toBe('LATE');
  });

  it('tells a second copy that is not set up from one that has not worked', async () => {
    expect((await read()).secondCopy).toMatchObject({ state: 'OFF', place: null });
    await put('second-copy.json', { place: 'folder', finishedAt: null, files: null, bytes: null });
    expect((await read()).secondCopy).toMatchObject({ state: 'NEVER', place: 'FOLDER' });
    const copied = { place: 's3', files: 41, bytes: 9_000 };
    await put('second-copy.json', { ...copied, finishedAt: hoursAgo(71) });
    expect((await read()).secondCopy).toEqual({
      state: 'OK',
      place: 'S3',
      finishedAt: hoursAgo(71),
      files: 41,
      bytes: 9_000,
    });
    await put('second-copy.json', { ...copied, finishedAt: hoursAgo(73) });
    expect((await read()).secondCopy.state).toBe('LATE');
  });

  it('knows the space on the disk', async () => {
    const { disk } = await read();
    expect(disk!.freeBytes).toBeLessThanOrEqual(disk!.totalBytes);
    expect(disk!.low).toBe(disk!.freeBytes < 10_000_000_000);
  });

  it('says that it does not know, rather than that all is well', async () => {
    const unknown = { backup: { state: 'UNKNOWN' }, secondCopy: { state: 'UNKNOWN' } };
    expect(await read(null)).toMatchObject({ ...unknown, disk: null });
    await put('backup.json', '{"finishedAt": "yester');
    await put('second-copy.json', { place: 'the moon', finishedAt: hoursAgo(1) });
    expect(await read()).toMatchObject(unknown);
  });
});
