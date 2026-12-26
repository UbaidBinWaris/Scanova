import { crc32 } from 'node:zlib';

export interface ZipEntry {
  /** Path inside the archive, with `/` between folders. Already safe and unique (see ArchiveNames). */
  readonly name: string;
  readonly modifiedAt: Date;
  readonly content: AsyncIterable<Uint8Array>;
}

const LOCAL_HEADER = 0x04034b50;
const DATA_DESCRIPTOR = 0x08074b50;
const CENTRAL_HEADER = 0x02014b50;
const ZIP64_END = 0x06064b50;
const ZIP64_LOCATOR = 0x07064b50;
const END = 0x06054b50;

/** Bit 3: sizes and checksum follow the content. Bit 11: names are UTF-8. */
const FLAGS = 0x0808;
const DEFLATE = 8;
const VERSION_DEFLATE = 20;
const VERSION_ZIP64 = 45;
/** Made on Unix, so the attributes below are read as Unix permissions. */
const MADE_BY_UNIX = 3 << 8;
/** A regular file, readable by all and writable by its owner. */
const FILE_ATTRIBUTES = (0o100644 << 16) >>> 0;

const MAX_UINT16 = 0xffff;
const MAX_UINT32 = 0xffffffff;
const FINAL_EMPTY_BLOCK = Buffer.from([0x01, 0x00, 0x00, 0xff, 0xff]);

interface WrittenEntry {
  readonly name: Buffer;
  readonly time: Buffer;
  readonly modifiedAt: Buffer;
  readonly offset: number;
  readonly crc: number;
  readonly compressedSize: number;
  readonly size: number;
}

/**
 * A ZIP archive as a stream: nothing but the entry being sent and a short record
 * of the ones before is held in memory, whatever the size of the archive.
 *
 * PDFs are already compressed, so nothing is compressed again. The content is
 * still framed as DEFLATE ("stored" blocks, 5 bytes per 64 KiB): sizes are only
 * known afterwards, and common readers accept that for DEFLATE but not for STORE.
 * ZIP64 records are written only when an archive needs them: for files that start
 * beyond 4 GiB, and at the end.
 */
export async function* zipStream(entries: AsyncIterable<ZipEntry>): AsyncGenerator<Buffer> {
  const written: WrittenEntry[] = [];
  let offset = 0;

  for await (const entry of entries) {
    const start = offset;
    const name = Buffer.from(entry.name, 'utf8');
    const time = dosTime(entry.modifiedAt);
    const modifiedAt = extendedTimestamp(entry.modifiedAt);
    // Readers expect 8-byte sizes behind every file whose position needs 8 bytes.
    const zip64 = start >= MAX_UINT32;
    const header = localHeader(name, time, modifiedAt, zip64);
    offset += header.length;
    yield header;

    let crc = 0;
    let size = 0;
    let compressedSize = 0;
    for await (const chunk of entry.content) {
      crc = crc32(chunk, crc);
      size += chunk.length;
      for (const piece of storedBlocks(chunk)) {
        compressedSize += piece.length;
        offset += piece.length;
        yield piece;
      }
    }
    compressedSize += FINAL_EMPTY_BLOCK.length;
    if (compressedSize >= MAX_UINT32) {
      // One file is at most MAX_UPLOAD_BYTES, far below this.
      throw new RangeError('A single entry is too large for this archive.');
    }
    const end = Buffer.concat([
      FINAL_EMPTY_BLOCK,
      dataDescriptor(crc, compressedSize, size, zip64),
    ]);
    offset += end.length;
    yield end;
    written.push({ name, time, modifiedAt, offset: start, crc, compressedSize, size });
  }

  const directoryStart = offset;
  for (const entry of written) {
    const record = centralHeader(entry);
    offset += record.length;
    yield record;
  }
  yield endOfArchive(written.length, directoryStart, offset - directoryStart);
}

function* storedBlocks(chunk: Uint8Array): Generator<Buffer> {
  for (let start = 0; start < chunk.length; start += MAX_UINT16) {
    const block = chunk.subarray(start, start + MAX_UINT16);
    const head = Buffer.alloc(5);
    head.writeUInt16LE(block.length, 1);
    head.writeUInt16LE(~block.length & MAX_UINT16, 3);
    yield head;
    yield Buffer.from(block.buffer, block.byteOffset, block.length);
  }
}

function localHeader(name: Buffer, time: Buffer, modifiedAt: Buffer, zip64: boolean): Buffer {
  const extra = zip64 ? Buffer.concat([zip64Extra(0, 0), modifiedAt]) : modifiedAt;
  const head = Buffer.alloc(30);
  head.writeUInt32LE(LOCAL_HEADER, 0);
  head.writeUInt16LE(zip64 ? VERSION_ZIP64 : VERSION_DEFLATE, 4);
  head.writeUInt16LE(FLAGS, 6);
  head.writeUInt16LE(DEFLATE, 8);
  time.copy(head, 10);
  // The checksum and the sizes stay open here: they are in the data descriptor.
  head.writeUInt32LE(zip64 ? MAX_UINT32 : 0, 18);
  head.writeUInt32LE(zip64 ? MAX_UINT32 : 0, 22);
  head.writeUInt16LE(name.length, 26);
  head.writeUInt16LE(extra.length, 28);
  return Buffer.concat([head, name, extra]);
}

function dataDescriptor(crc: number, compressedSize: number, size: number, zip64: boolean): Buffer {
  const record = Buffer.alloc(zip64 ? 24 : 16);
  record.writeUInt32LE(DATA_DESCRIPTOR, 0);
  record.writeUInt32LE(crc, 4);
  if (zip64) {
    record.writeBigUInt64LE(BigInt(compressedSize), 8);
    record.writeBigUInt64LE(BigInt(size), 16);
    return record;
  }
  record.writeUInt32LE(compressedSize, 8);
  record.writeUInt32LE(size, 12);
  return record;
}

function centralHeader(entry: WrittenEntry): Buffer {
  const farAway = entry.offset >= MAX_UINT32;
  const extra = farAway
    ? Buffer.concat([zip64Extra(entry.offset), entry.modifiedAt])
    : entry.modifiedAt;
  const version = farAway ? VERSION_ZIP64 : VERSION_DEFLATE;
  const head = Buffer.alloc(46);
  head.writeUInt32LE(CENTRAL_HEADER, 0);
  head.writeUInt16LE(MADE_BY_UNIX | version, 4);
  head.writeUInt16LE(version, 6);
  head.writeUInt16LE(FLAGS, 8);
  head.writeUInt16LE(DEFLATE, 10);
  entry.time.copy(head, 12);
  head.writeUInt32LE(entry.crc, 16);
  head.writeUInt32LE(entry.compressedSize, 20);
  head.writeUInt32LE(entry.size, 24);
  head.writeUInt16LE(entry.name.length, 28);
  head.writeUInt16LE(extra.length, 30);
  head.writeUInt32LE(FILE_ATTRIBUTES, 38);
  head.writeUInt32LE(farAway ? MAX_UINT32 : entry.offset, 42);
  return Buffer.concat([head, entry.name, extra]);
}

/** The values that do not fit their 4-byte field, in the order the format gives them. */
function zip64Extra(...values: readonly number[]): Buffer {
  const extra = Buffer.alloc(4 + values.length * 8);
  extra.writeUInt16LE(0x0001, 0);
  extra.writeUInt16LE(values.length * 8, 2);
  values.forEach((value, index) => {
    extra.writeBigUInt64LE(BigInt(value), 4 + index * 8);
  });
  return extra;
}

function endOfArchive(count: number, directoryStart: number, directorySize: number): Buffer {
  const end = Buffer.alloc(22);
  end.writeUInt32LE(END, 0);
  end.writeUInt16LE(Math.min(count, MAX_UINT16), 8);
  end.writeUInt16LE(Math.min(count, MAX_UINT16), 10);
  end.writeUInt32LE(Math.min(directorySize, MAX_UINT32), 12);
  end.writeUInt32LE(Math.min(directoryStart, MAX_UINT32), 16);
  if (count < MAX_UINT16 && directorySize < MAX_UINT32 && directoryStart < MAX_UINT32) {
    return end;
  }
  const zip64 = Buffer.alloc(56);
  zip64.writeUInt32LE(ZIP64_END, 0);
  // The size of this record, without its first 12 bytes.
  zip64.writeBigUInt64LE(44n, 4);
  zip64.writeUInt16LE(MADE_BY_UNIX | VERSION_ZIP64, 12);
  zip64.writeUInt16LE(VERSION_ZIP64, 14);
  zip64.writeBigUInt64LE(BigInt(count), 24);
  zip64.writeBigUInt64LE(BigInt(count), 32);
  zip64.writeBigUInt64LE(BigInt(directorySize), 40);
  zip64.writeBigUInt64LE(BigInt(directoryStart), 48);
  const locator = Buffer.alloc(20);
  locator.writeUInt32LE(ZIP64_LOCATOR, 0);
  locator.writeBigUInt64LE(BigInt(directoryStart + directorySize), 8);
  locator.writeUInt32LE(1, 16);
  return Buffer.concat([zip64, locator, end]);
}

/** MS-DOS time and date (UTC here, in steps of two seconds, from 1980 on). */
function dosTime(date: Date): Buffer {
  const packed = Buffer.alloc(4);
  const year = Math.min(Math.max(date.getUTCFullYear(), 1980), 2107);
  if (year !== date.getUTCFullYear()) {
    packed.writeUInt16LE(((year - 1980) << 9) | (1 << 5) | 1, 2);
    return packed;
  }
  packed.writeUInt16LE(
    (date.getUTCHours() << 11) | (date.getUTCMinutes() << 5) | (date.getUTCSeconds() >> 1),
    0,
  );
  packed.writeUInt16LE(
    ((year - 1980) << 9) | ((date.getUTCMonth() + 1) << 5) | date.getUTCDate(),
    2,
  );
  return packed;
}

/** The exact time with a known time zone, for the readers that look at it (most do). */
function extendedTimestamp(date: Date): Buffer {
  const seconds = Math.floor(date.getTime() / 1000);
  const extra = Buffer.alloc(9);
  extra.writeUInt16LE(0x5455, 0);
  extra.writeUInt16LE(5, 2);
  extra.writeUInt8(1, 4);
  extra.writeInt32LE(Math.min(Math.max(seconds, -0x80000000), 0x7fffffff), 5);
  return extra;
}
