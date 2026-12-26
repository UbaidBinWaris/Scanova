import { randomBytes } from 'node:crypto';
import { crc32, inflateRawSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { zipStream, type ZipEntry } from './zip-stream.js';

async function* chunks(...parts: Uint8Array[]): AsyncGenerator<Uint8Array> {
  for (const part of parts) {
    yield await Promise.resolve(part);
  }
}

async function* list(entries: Iterable<ZipEntry>): AsyncGenerator<ZipEntry> {
  for (const entry of entries) {
    yield await Promise.resolve(entry);
  }
}

async function collect(entries: Iterable<ZipEntry>): Promise<Buffer> {
  const parts: Buffer[] = [];
  for await (const part of zipStream(list(entries))) {
    parts.push(part);
  }
  return Buffer.concat(parts);
}

interface ReadEntry {
  readonly name: string;
  readonly content: Buffer;
  readonly modifiedAt: number;
}

/** `expect` is too slow to call for every field of tens of thousands of files. */
function check(holds: boolean, what: string): void {
  if (!holds) {
    throw new Error(`Damaged archive: ${what}`);
  }
}

/** Reads an archive the way programs do: from the end, through the directory, to each file. */
function read(zip: Buffer): ReadEntry[] {
  const end = zip.lastIndexOf(Buffer.from([0x50, 0x4b, 0x05, 0x06]));
  let count = zip.readUInt16LE(end + 10);
  let at = zip.readUInt32LE(end + 16);
  if (count === 0xffff) {
    const locator = end - 20;
    check(zip.readUInt32LE(locator) === 0x07064b50, 'no ZIP64 locator');
    const zip64 = Number(zip.readBigUInt64LE(locator + 8));
    check(zip.readUInt32LE(zip64) === 0x06064b50, 'no ZIP64 end record');
    count = Number(zip.readBigUInt64LE(zip64 + 32));
    at = Number(zip.readBigUInt64LE(zip64 + 48));
  }
  const entries: ReadEntry[] = [];
  for (let index = 0; index < count; index += 1) {
    check(zip.readUInt32LE(at) === 0x02014b50, `no directory record ${index}`);
    const crc = zip.readUInt32LE(at + 16);
    const compressedSize = zip.readUInt32LE(at + 20);
    const size = zip.readUInt32LE(at + 24);
    const nameLength = zip.readUInt16LE(at + 28);
    const extraLength = zip.readUInt16LE(at + 30);
    const local = zip.readUInt32LE(at + 42);
    const name = zip.subarray(at + 46, at + 46 + nameLength);
    const extra = zip.subarray(at + 46 + nameLength, at + 46 + nameLength + extraLength);
    check(zip.readUInt32LE(local) === 0x04034b50, `no header for file ${index}`);
    const localName = zip.subarray(local + 30, local + 30 + zip.readUInt16LE(local + 26));
    check(localName.equals(name), `two names for file ${index}`);
    const start = local + 30 + zip.readUInt16LE(local + 26) + zip.readUInt16LE(local + 28);
    const content = inflateRawSync(zip.subarray(start, start + compressedSize));
    check(content.length === size, `wrong size of file ${index}`);
    check(crc32(content) === crc, `wrong checksum of file ${index}`);
    // The descriptor behind the content repeats what the directory says.
    const descriptor = start + compressedSize;
    check(
      [0x08074b50, crc, compressedSize, size].every(
        (value, field) => zip.readUInt32LE(descriptor + field * 4) === value,
      ),
      `wrong descriptor of file ${index}`,
    );
    entries.push({ name: name.toString('utf8'), content, modifiedAt: extra.readInt32LE(5) });
    at += 46 + nameLength + extraLength;
  }
  return entries;
}

describe('zipStream', () => {
  const modifiedAt = new Date('2026-12-26T08:42:54Z');

  it('writes files that come back byte for byte, whatever the chunk sizes', async () => {
    const large = randomBytes(200_000);
    const zip = await collect([
      {
        name: 'Taxes/Bescheid für 2025.pdf',
        modifiedAt,
        content: chunks(large.subarray(0, 65_536), large.subarray(65_536)),
      },
      { name: 'empty.txt', modifiedAt, content: chunks() },
      { name: 'exact.bin', modifiedAt, content: chunks(large.subarray(0, 65_535)) },
    ]);
    const entries = read(zip);
    expect(entries.map((entry) => entry.name)).toEqual([
      'Taxes/Bescheid für 2025.pdf',
      'empty.txt',
      'exact.bin',
    ]);
    expect(entries[0]?.content.equals(large)).toBe(true);
    expect(entries[1]?.content).toHaveLength(0);
    expect(entries[2]?.content.equals(large.subarray(0, 65_535))).toBe(true);
    expect(entries[0]?.modifiedAt).toBe(modifiedAt.getTime() / 1000);
    // Framing costs next to nothing.
    expect(zip.length).toBeLessThan(200_000 + 65_535 + 1000);
  });

  it('is a valid archive without any file, and with dates no ZIP can hold', async () => {
    expect(read(await collect([]))).toEqual([]);
    const old = await collect([{ name: 'a', modifiedAt: new Date(0), content: chunks() }]);
    expect(read(old)).toHaveLength(1);
    // 1 January 1980, the first day the format knows.
    expect(old.readUInt16LE(12)).toBe((1 << 5) | 1);
  });

  it('switches to ZIP64 when there are more files than the old format can count', async () => {
    const many = Array.from({ length: 65_536 }, (_, index) => ({
      name: `${index}.txt`,
      modifiedAt,
      content: chunks(),
    }));
    const entries = read(await collect(many));
    expect(entries).toHaveLength(65_536);
    expect(entries.at(-1)?.name).toBe('65535.txt');
  }, 60_000);

  it('gives files that start beyond 4 GiB 8-byte positions and sizes', async () => {
    const zeros = Buffer.alloc(65_535);
    async function* twoGibibytes(): AsyncGenerator<Uint8Array> {
      await Promise.resolve();
      for (let index = 0; index < 33_000; index += 1) {
        yield zeros;
      }
    }
    const small = Buffer.from('beyond the border');
    const archive = zipStream(
      list([
        { name: 'one.bin', modifiedAt, content: twoGibibytes() },
        { name: 'two.bin', modifiedAt, content: twoGibibytes() },
        { name: 'far.txt', modifiedAt, content: chunks(small) },
      ]),
    );
    // Only what follows the two large files is kept.
    let offset = 0;
    let farStart = 0;
    const tail: Buffer[] = [];
    for await (const piece of archive) {
      if (piece.includes('far.txt') && farStart === 0) {
        farStart = offset;
      }
      if (farStart > 0) {
        tail.push(piece);
      }
      offset += piece.length;
    }
    expect(farStart).toBeGreaterThan(0xffffffff);
    const far = Buffer.concat(tail);

    // In front of the file: ZIP64 sizes, still open. Behind it: the sizes in 8 bytes.
    expect([far.readUInt32LE(0), far.readUInt32LE(18), far.readUInt32LE(22)]).toEqual([
      0x04034b50, 0xffffffff, 0xffffffff,
    ]);
    const start = 30 + far.readUInt16LE(26) + far.readUInt16LE(28);
    const descriptor = far.indexOf(Buffer.from([0x50, 0x4b, 0x07, 0x08]));
    expect(inflateRawSync(far.subarray(start, descriptor)).equals(small)).toBe(true);
    expect(far.readUInt32LE(descriptor + 4)).toBe(crc32(small));
    expect(Number(far.readBigUInt64LE(descriptor + 8))).toBe(descriptor - start);
    expect(Number(far.readBigUInt64LE(descriptor + 16))).toBe(small.length);
    expect(far.readUInt32LE(descriptor + 24)).toBe(0x02014b50);

    // In the directory: the position in the ZIP64 field.
    const record = far.lastIndexOf(Buffer.from([0x50, 0x4b, 0x01, 0x02]));
    expect(far.readUInt32LE(record + 42)).toBe(0xffffffff);
    const extra = record + 46 + far.readUInt16LE(record + 28);
    expect([far.readUInt16LE(extra), far.readUInt16LE(extra + 2)]).toEqual([0x0001, 8]);
    expect(Number(far.readBigUInt64LE(extra + 4))).toBe(farStart);
  }, 60_000);

  it('breaks off when a file fails, instead of finishing an archive that lacks it', async () => {
    async function* failing(): AsyncGenerator<Uint8Array> {
      yield await Promise.resolve(Buffer.from('half'));
      throw new Error('storage is gone');
    }
    await expect(collect([{ name: 'a.pdf', modifiedAt, content: failing() }])).rejects.toThrow(
      'storage is gone',
    );
  });
});
