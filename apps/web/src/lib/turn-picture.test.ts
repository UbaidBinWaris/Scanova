import { describe, expect, it } from 'vitest';
import { withoutExif } from './turn-picture';

describe('withoutExif', () => {
  const start = [0xff, 0xd8];
  const table = [0xff, 0xdb, 0x00, 0x04, 0x01, 0x02];
  const notes = [0xff, 0xe1, 0x00, 0x05, 0x45, 0x78, 0x69];
  // What follows the start of the picture is not looked at, whatever it looks like.
  const picture = [0xff, 0xda, 0x00, 0x03, 0x01, ...notes, 0xff, 0xd9];

  it('takes out the camera notes and nothing else', () => {
    const jpeg = Uint8Array.from([...start, ...notes, ...table, ...picture]);
    expect([...withoutExif(jpeg)]).toEqual([...start, ...table, ...picture]);
    const plain = Uint8Array.from([...start, ...table, ...picture]);
    expect([...withoutExif(plain)]).toEqual([...plain]);
  });

  it('leaves alone what it does not understand', () => {
    for (const bytes of [[], [0xff], start, [...start, 0x00, 0x01, 0x02]]) {
      expect([...withoutExif(Uint8Array.from(bytes))]).toEqual(bytes);
    }
  });
});
