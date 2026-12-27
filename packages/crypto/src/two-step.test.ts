import { describe, expect, it } from 'vitest';
import {
  authenticatorCode,
  authenticatorStep,
  authenticatorUri,
  BACKUP_CODE_COUNT,
  encodeBase32,
  generateAuthenticatorKey,
  generateBackupCodes,
  hashBackupCode,
  matchAuthenticatorCode,
  normalizeAuthenticatorCode,
  normalizeBackupCode,
} from './two-step.js';

/** The key of the examples in RFC 4226 and RFC 6238. */
const RFC_KEY = Buffer.from('1234567890'.repeat(2), 'ascii');
const USER = '0f8fad5b-d9cb-469f-a165-70867728950e';

describe('codes from an authenticator app', () => {
  it('are the ones in RFC 4226, appendix D', () => {
    const expected = [
      '755224',
      '287082',
      '359152',
      '969429',
      '338314',
      '254676',
      '287922',
      '162583',
      '399871',
      '520489',
    ];
    expect(expected.map((_, counter) => authenticatorCode(RFC_KEY, counter))).toEqual(expected);
  });

  it('are the ones in RFC 6238, appendix B, at the same moments', () => {
    // The appendix lists eight digits; six-digit codes are their last six.
    const examples: [number, string][] = [
      [59, '94287082'],
      [1111111109, '07081804'],
      [1111111111, '14050471'],
      [1234567890, '89005924'],
      [2000000000, '69279037'],
      [20000000000, '65353130'],
    ];
    for (const [seconds, code] of examples) {
      const step = authenticatorStep(new Date(seconds * 1000));
      expect(authenticatorCode(RFC_KEY, step)).toBe(code.slice(-6));
    }
  });

  it('are accepted one step early and one late, and no further', () => {
    const at = new Date(1_234_567_890_000);
    const now = authenticatorStep(at);
    for (const offset of [-1, 0, 1]) {
      const code = authenticatorCode(RFC_KEY, now + offset);
      expect(matchAuthenticatorCode(RFC_KEY, code, at)).toBe(now + offset);
    }
    for (const offset of [-2, 2, 100]) {
      const code = authenticatorCode(RFC_KEY, now + offset);
      expect(matchAuthenticatorCode(RFC_KEY, code, at)).toBeNull();
    }
    const other = generateAuthenticatorKey();
    expect(matchAuthenticatorCode(other, authenticatorCode(RFC_KEY, now), at)).toBeNull();
  });

  it('may be typed with a space, and are six digits', () => {
    expect(normalizeAuthenticatorCode(' 287 082 ')).toBe('287082');
    for (const typed of ['', '28708', '2870822', '28708a', '٢٨٧٠٨٢', '7KQ2-M9XD-0R4T']) {
      expect(normalizeAuthenticatorCode(typed)).toBeNull();
    }
  });
});

describe('the key of an authenticator app', () => {
  it('is written in base32 as in RFC 4648, section 10', () => {
    const examples = {
      '': '',
      f: 'MY',
      fo: 'MZXQ',
      foo: 'MZXW6',
      foob: 'MZXW6YQ',
      fooba: 'MZXW6YTB',
      foobar: 'MZXW6YTBOI',
    };
    for (const [text, encoded] of Object.entries(examples)) {
      expect(encodeBase32(Buffer.from(text, 'ascii'))).toBe(encoded);
    }
  });

  it('is new every time and has 160 bits', () => {
    const keys = Array.from({ length: 50 }, () => encodeBase32(generateAuthenticatorKey()));
    expect(new Set(keys).size).toBe(50);
    expect(keys.every((key) => /^[A-Z2-7]{32}$/u.test(key))).toBe(true);
  });

  it('goes into the QR code with the account it belongs to', () => {
    const uri = new URL(authenticatorUri(RFC_KEY, 'Scanova', 'ada+admin@example.org'));
    expect(uri.protocol).toBe('otpauth:');
    expect(uri.href).toContain('//totp/Scanova:ada%2Badmin%40example.org?');
    expect(Object.fromEntries(uri.searchParams)).toEqual({
      secret: encodeBase32(RFC_KEY),
      issuer: 'Scanova',
      algorithm: 'SHA1',
      digits: '6',
      period: '30',
    });
  });
});

describe('backup codes', () => {
  it('are ten different codes that can be typed back carelessly', () => {
    const codes = generateBackupCodes();
    expect(new Set(codes).size).toBe(BACKUP_CODE_COUNT);
    for (const code of codes) {
      expect(code).toMatch(/^[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){2}$/u);
      expect(normalizeBackupCode(` ${code.toLowerCase().replaceAll('-', ' ')} `)).toBe(
        code.replaceAll('-', ''),
      );
    }
    expect(normalizeBackupCode('287082')).toBeNull();
  });

  it('are hashed together with their owner', () => {
    const hash = hashBackupCode(USER, '7KQ2M9XD0R4T');
    expect(hash).toHaveLength(32);
    expect(hashBackupCode('1f8fad5b-d9cb-469f-a165-70867728950e', '7KQ2M9XD0R4T')).not.toEqual(
      hash,
    );
  });
});
