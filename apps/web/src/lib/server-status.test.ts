import type { ServerStatus } from '@scanova/contracts/admin';
import { describe, expect, it } from 'vitest';
import { serverProblems } from './server-status';

const AT = '2026-12-27T03:31:00.000Z';
const GOOD: ServerStatus = {
  backup: { state: 'OK', finishedAt: AT, bytes: 1 },
  secondCopy: { state: 'OK', place: 'S3', finishedAt: AT, files: 1, bytes: 1 },
  disk: { freeBytes: 50, totalBytes: 100, low: false },
};

describe('what the console reminds of', () => {
  it('says nothing while all is well, and nothing about what it does not know', () => {
    expect(serverProblems(GOOD)).toEqual([]);
    expect(
      serverProblems({
        backup: { state: 'UNKNOWN', finishedAt: null, bytes: null },
        secondCopy: { state: 'OFF', place: null, finishedAt: null, files: null, bytes: null },
        disk: null,
      }),
    ).toEqual([]);
  });

  it('names everything that needs a person, the full disk first', () => {
    expect(
      serverProblems({
        backup: { ...GOOD.backup, state: 'LATE' },
        secondCopy: { ...GOOD.secondCopy, state: 'LATE' },
        disk: { freeBytes: 1, totalBytes: 100, low: true },
      }),
    ).toEqual([
      expect.stringContaining('disk is almost full'),
      expect.stringContaining('backup did not work'),
      expect.stringContaining('second copy has not worked for three days'),
    ]);
    expect(
      serverProblems({
        ...GOOD,
        backup: { state: 'NEVER', finishedAt: null, bytes: null },
        secondCopy: { ...GOOD.secondCopy, state: 'NEVER', finishedAt: null },
      }),
    ).toHaveLength(2);
  });
});
