import { describe, expect, it } from 'vitest';
import { generateRecoveryCode, hashRecoveryCode, normalizeRecoveryCode } from './recovery-code.js';

const USER = '0f8fad5b-d9cb-469f-a165-70867728950e';

describe('recovery codes', () => {
  it('are five groups of four characters without look-alikes, different every time', () => {
    const codes = new Set(Array.from({ length: 200 }, () => generateRecoveryCode()));
    expect(codes.size).toBe(200);
    for (const code of codes) {
      expect(code).toMatch(/^[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){4}$/u);
      expect(normalizeRecoveryCode(code)).toBe(code.replaceAll('-', ''));
    }
  });

  it('accepts what people make of a code when they type it', () => {
    const expected = '7KQ2M9XD0R4THB6V1C1P';
    for (const typed of [
      '7KQ2-M9XD-0R4T-HB6V-1C1P',
      ' 7kq2 m9xd 0r4t hb6v 1c1p ',
      '7KQ2–M9XD–OR4T–HB6V–IClP',
      '7kq2m9xd0r4thb6v1c1p',
    ]) {
      expect(normalizeRecoveryCode(typed)).toBe(expected);
    }
  });

  it('refuses what cannot be a code', () => {
    for (const typed of ['', '7KQ2', '7KQ2-M9XD-0R4T-HB6V-1C1', '7KQ2-M9XD-0R4T-HB6V-1C1PX']) {
      expect(normalizeRecoveryCode(typed)).toBeNull();
    }
    expect(normalizeRecoveryCode('7KQ2-M9XD-0R4T-HB6V-1C1U')).toBeNull();
    expect(normalizeRecoveryCode('7KQ2-M9XD-0R4T-HB6V-1C1é')).toBeNull();
  });

  it('are hashed together with their owner', () => {
    const code = '7KQ2M9XD0R4THB6V1C1P';
    const hash = hashRecoveryCode(USER, code);
    expect(hash).toHaveLength(32);
    expect(hashRecoveryCode(USER, code).equals(hash)).toBe(true);
    expect(hashRecoveryCode('1f8fad5b-d9cb-469f-a165-70867728950e', code).equals(hash)).toBe(false);
  });
});
