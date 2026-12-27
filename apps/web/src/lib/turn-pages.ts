import { unzlibSync } from 'fflate';
import { joined, latin1 } from './scan-pdf';

/**
 * Turns pages of a PDF that pdf.js has just written (`extractPages`), which cannot do it
 * itself: new versions of the page objects are added at the end of the file, the way PDFs
 * are meant to be changed. `rotations` says for the object number of a page how far it is
 * turned when shown, in clockwise degrees.
 *
 * It relies on how pdf.js writes: page objects as plain text with a `/Rotate`, and one table
 * of objects at the end. Anything else throws, and the caller opens the result again to see
 * that the pages are turned.
 */
export function withPageRotations(
  file: Uint8Array<ArrayBuffer>,
  rotations: ReadonlyMap<number, number>,
): Uint8Array<ArrayBuffer> {
  const end = latin1(file.subarray(-64));
  const tableAt = Number(/startxref\n(\d+)\n%%EOF\n$/u.exec(end)?.[1]);
  const head = latin1(file.subarray(tableAt, tableAt + 4096));
  const dictionary = /^\d+ 0 obj\n(<<[^]*?\/Length \d+>>) stream\n/u.exec(head);
  const described = dictionary?.[1] ?? '';
  const size = Number(/\/Size (\d+) /u.exec(described)?.[1]);
  const offsetBytes = Number(/\/W \[1 (\d) 2\]/u.exec(described)?.[1]);
  const stored = Number(/\/Length (\d+)>>$/u.exec(described)?.[1]);
  if (dictionary === null || !(size > 0 && offsetBytes > 0 && stored > 0)) {
    throw new Error('The table of objects is not as expected.');
  }
  const tableStart = tableAt + dictionary[0].length;
  const tableBytes = file.subarray(tableStart, tableStart + stored);
  // A long table is compressed.
  const entriesBefore = described.includes(' /Filter /FlateDecode ')
    ? unzlibSync(tableBytes)
    : tableBytes;

  const parts: Uint8Array[] = [file];
  let length = file.length;
  const written: { number: number; offset: number }[] = [];
  const write = (number: number, bytes: Uint8Array): void => {
    written.push({ number, offset: length });
    parts.push(bytes);
    length += bytes.length;
  };
  for (const [number, rotation] of rotations) {
    const entry = entriesBefore.subarray(number * (offsetBytes + 3));
    const at = entry.subarray(1, 1 + offsetBytes).reduce((sum, byte) => sum * 256 + byte, 0);
    const object = objectText(file, number, entry[0] === 1 ? at : -1);
    const turned = object.replace(/ \/Rotate -?\d+(?= )/u, ` /Rotate ${rotation}`);
    if (!object.includes(' /Type /Page ') || !/ \/Rotate -?\d+ /u.test(object)) {
      throw new Error('A page is not as expected.');
    }
    write(number, fromLatin1(turned));
  }

  // The new table: only the changed objects and itself, pointing to the one before.
  const table = size;
  written.push({ number: table, offset: length });
  const entries = new Uint8Array(written.length * 7);
  const view = new DataView(entries.buffer);
  written.forEach(({ offset }, index) => {
    view.setUint8(index * 7, 1);
    view.setUint32(index * 7 + 1, offset);
  });
  const newDictionary = described
    .replace(' /Filter /FlateDecode ', ' ')
    .replace(/\/Size \d+ /u, `/Size ${size + 1} `)
    .replace(
      /\/Index \[[^\]]*\]/u,
      `/Index [${written.map(({ number }) => `${number} 1`).join(' ')}]`,
    )
    .replace(/\/W \[[^\]]*\]/u, '/W [1 4 2]')
    .replace(/\/Length \d+>>$/u, `/Length ${entries.length} /Prev ${tableAt}>>`);
  parts.push(
    fromLatin1(`${table} 0 obj\n${newDictionary} stream\n`),
    entries,
    fromLatin1(`\nendstream\nendobj\nstartxref\n${length}\n%%EOF\n`),
  );
  return joined(
    parts,
    parts.reduce((sum, part) => sum + part.length, 0),
  );
}

function objectText(file: Uint8Array, number: number, at: number): string {
  const start = `${number} 0 obj\n<<`;
  if (at < 0 || latin1(file.subarray(at, at + start.length)) !== start) {
    throw new Error('An object is not where it should be.');
  }
  const mark = '\nendobj\n';
  for (let size = 4096; ; size *= 4) {
    const text = latin1(file.subarray(at, at + size));
    const end = text.indexOf(mark);
    if (end !== -1) {
      return text.slice(0, end + mark.length);
    }
    if (at + size >= file.length) {
      throw new Error('An object has no end.');
    }
  }
}

/** Every character of [text] is one byte again. */
function fromLatin1(text: string): Uint8Array {
  return Uint8Array.from(text, (character) => character.charCodeAt(0));
}
