import { randomUUID } from 'node:crypto';
import { Readable } from 'node:stream';
import { inflateRawSync } from 'node:zlib';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import {
  browserOf,
  bucket,
  closeAllApps,
  closeInspectors,
  createMember,
  mainDb,
  pdf,
  startApp,
  type TestApp,
  type TestUser,
} from './harness.js';

const EXPORT = '/api/v1/me/export';
let api: TestApp;

beforeAll(async () => {
  api = await startApp();
});

afterAll(async () => {
  await closeAllApps();
  await closeInspectors();
});

async function addDocument(
  member: TestUser,
  metadata: Record<string, unknown>,
  file: Buffer | null,
): Promise<string> {
  const id = randomUUID();
  const created = await member.client.post('/api/v1/documents', {
    id,
    pageCount: 1,
    capturedAt: '2026-03-01T10:20:30.000Z',
    ...metadata,
  });
  expect(created.status).toBe(201);
  if (file !== null) {
    expect((await member.client.uploadPdf(id, file)).status).toBe(200);
  }
  return id;
}

/** File name → content, read through the directory at the end like any ZIP program does. */
function unzip(zip: Buffer): Map<string, Buffer> {
  const files = new Map<string, Buffer>();
  const end = zip.lastIndexOf(Buffer.from([0x50, 0x4b, 0x05, 0x06]));
  expect(end).toBeGreaterThanOrEqual(0);
  let at = zip.readUInt32LE(end + 16);
  for (let index = 0; index < zip.readUInt16LE(end + 10); index += 1) {
    const nameLength = zip.readUInt16LE(at + 28);
    const local = zip.readUInt32LE(at + 42);
    const start = local + 30 + zip.readUInt16LE(local + 26) + zip.readUInt16LE(local + 28);
    files.set(
      zip.subarray(at + 46, at + 46 + nameLength).toString('utf8'),
      inflateRawSync(zip.subarray(start, start + zip.readUInt32LE(at + 20))),
    );
    at += 46 + nameLength + zip.readUInt16LE(at + 30);
  }
  return files;
}

async function objectKeyOf(documentId: string): Promise<string> {
  const file = await mainDb().fileObject.findFirstOrThrow({
    where: { document: { publicId: documentId } },
  });
  return file.objectKey;
}

describe('exporting everything', () => {
  it('sends the whole library as one ZIP with folders and a list', async () => {
    const member = await createMember(api);
    const lease = pdf(200_000);
    const receipt = pdf(5000);
    const receiptAgain = pdf(6000);
    await addDocument(
      member,
      {
        title: 'Lease/2026',
        folder: 'Home',
        tags: ['rent'],
        favorite: true,
        note: 'Ends in May',
        reminder: { date: '2027-05-31', kind: 'EXPIRY', daysBefore: 30 },
      },
      lease,
    );
    await addDocument(member, { title: 'Receipt' }, receipt);
    await addDocument(member, { title: 'Receipt' }, receiptAgain);
    const trashed = await addDocument(member, { title: 'Thrown away' }, pdf());
    await member.client.patch(`/api/v1/documents/${trashed}`, { trashed: true });
    const deleted = await addDocument(member, { title: 'Deleted' }, pdf());
    await member.client.delete(`/api/v1/documents/${deleted}`);
    // Someone else's documents never appear.
    await addDocument(await createMember(api), { title: 'Not mine' }, pdf());

    const response = await member.client.get(EXPORT);
    expect(response.status).toBe(200);
    expect(response.headers.get('content-type')).toBe('application/zip');
    expect(response.headers.get('cache-control')).toBe('private, no-store');
    expect(response.headers.get('content-length')).toBeNull();

    const files = unzip(response.raw);
    expect([...files.keys()]).toEqual([
      'Home/Lease 2026.pdf',
      'Receipt.pdf',
      'Receipt (2).pdf',
      'Documents.csv',
    ]);
    expect(files.get('Home/Lease 2026.pdf')?.equals(lease)).toBe(true);
    expect(files.get('Receipt.pdf')?.equals(receipt)).toBe(true);
    expect(files.get('Receipt (2).pdf')?.equals(receiptAgain)).toBe(true);
    const rows = files.get('Documents.csv')!.toString('utf8').split('\r\n');
    expect(rows).toHaveLength(5);
    expect(rows[1]).toBe(
      'Home/Lease 2026.pdf,Lease/2026,Home,rent,Yes,2026-03-01 10:20,1,Ends in May,2027-05-31,Expires,30,',
    );

    const user = await mainDb().user.findUniqueOrThrow({ where: { publicId: member.id } });
    expect(
      await mainDb().auditEvent.count({ where: { actorId: user.id, action: 'DATA_EXPORTED' } }),
    ).toBe(1);
  });

  it('leaves private documents out in a browser, and only there', async () => {
    const member = await createMember(api);
    await addDocument(member, { title: 'Lease' }, pdf());
    await addDocument(member, { title: 'Medical report', private: true }, pdf());

    const names = async (client: typeof member.client): Promise<string[]> => [
      ...unzip((await client.get(EXPORT)).raw).keys(),
    ];
    expect(await names(await browserOf(api, member))).toEqual(['Lease.pdf', 'Documents.csv']);
    expect(await names(member.client)).toEqual([
      'Lease.pdf',
      'Medical report.pdf',
      'Documents.csv',
    ]);
  });

  it('gives an empty library an archive with just the list', async () => {
    const member = await createMember(api);
    const response = await member.client.get(EXPORT);
    expect(response.status).toBe(200);
    expect([...unzip(response.raw).keys()]).toEqual(['Documents.csv']);
  });

  it('goes on past files that are lost, damaged or not uploaded, and names them', async () => {
    const member = await createMember(api);
    const good = pdf(3000);
    const damaged = pdf(300_000);
    const lostId = await addDocument(member, { title: 'Lost' }, pdf());
    const damagedId = await addDocument(member, { title: 'Damaged' }, damaged);
    await addDocument(member, { title: 'Still on the phone' }, null);
    await addDocument(member, { title: 'Good' }, good);

    await bucket().delete(await objectKeyOf(lostId));
    const damagedKey = await objectKeyOf(damagedId);
    const stored: Buffer[] = [];
    for await (const chunk of await bucket().get(damagedKey)) {
      stored.push(chunk as Buffer);
    }
    const bytes = Buffer.concat(stored);
    bytes[200_000] = bytes[200_000]! ^ 0xff;
    await bucket().put(damagedKey, Readable.from([bytes]));

    const response = await member.client.get(EXPORT);
    expect(response.status).toBe(200);
    const files = unzip(response.raw);
    expect([...files.keys()]).toEqual([
      'Damaged.pdf',
      'Good.pdf',
      'Documents.csv',
      'Not everything is here.txt',
    ]);
    expect(files.get('Good.pdf')?.equals(good)).toBe(true);
    // Only bytes that were verified are in it.
    const part = files.get('Damaged.pdf')!;
    expect(part.length).toBeLessThan(damaged.length);
    expect(part.equals(damaged.subarray(0, part.length))).toBe(true);
    const problems = files.get('Not everything is here.txt')!.toString('utf8');
    expect(problems).toContain('- Lost: ');
    expect(problems).toContain('- Damaged: ');
    expect(problems).toContain('- Still on the phone: ');
    expect(problems).not.toContain('- Good');
  });

  it('needs a session', async () => {
    expect((await api.client.get(EXPORT)).status).toBe(401);
  });
});

describe('a running export', () => {
  /** Enough that it cannot disappear into network buffers before anyone reads it. */
  async function memberWithLargeLibrary(): Promise<TestUser> {
    const member = await createMember(api);
    for (let index = 0; index < 4; index += 1) {
      await addDocument(member, { title: `Large ${index}` }, pdf(12 * 1024 * 1024));
    }
    return member;
  }

  function start(member: TestUser): Promise<Response> {
    return fetch(`${api.client.baseUrl}${EXPORT}`, {
      headers: { authorization: `Bearer ${member.tokens.accessToken}` },
    });
  }

  it('is the only one of its owner, and a browser that hangs up makes room for the next', async () => {
    const member = await memberWithLargeLibrary();
    const first = await start(member);
    expect(first.status).toBe(200);
    const reader = first.body!.getReader();
    await reader.read();

    const second = await member.client.get(EXPORT);
    expect([second.status, second.body?.error?.code]).toEqual([429, 'RATE_LIMITED']);
    expect(second.headers.get('retry-after')).toBe('60');

    await reader.cancel();
    await expect
      .poll(async () => (await member.client.get(EXPORT)).status, { timeout: 15_000 })
      .toBe(200);
  });

  it('ends as a broken download when the session ends', async () => {
    const member = await memberWithLargeLibrary();
    const response = await start(member);
    expect(response.status).toBe(200);
    const reader = response.body!.getReader();
    await reader.read();
    await api.client.post('/api/v1/auth/logout', { refreshToken: member.tokens.refreshToken });
    await expect(
      (async () => {
        while (!(await reader.read()).done) {
          // Reading on until the server hangs up.
        }
      })(),
    ).rejects.toThrow();
  });
});
