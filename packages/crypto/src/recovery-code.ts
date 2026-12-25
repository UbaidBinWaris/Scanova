import { randomInt } from 'node:crypto';
import { sha256 } from './random.js';

/**
 * Crockford's base32: digits and capital letters without I, L, O and U, because a
 * recovery code is copied by hand onto paper and typed back months later.
 */
const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ'; // gitleaks:allow -- not a secret (test fixture, alphabet or config pass-through)
/** 20 characters of 5 bits each: 100 bits. */
const LENGTH = 20;
const GROUP = 4;

/** A new code as people see it: `7KQ2-M9XD-0R4T-HB6V-ZC3P`. */
export function generateRecoveryCode(): string {
  let code = '';
  for (let index = 0; index < LENGTH; index += 1) {
    if (index > 0 && index % GROUP === 0) {
      code += '-';
    }
    code += ALPHABET.charAt(randomInt(ALPHABET.length));
  }
  return code;
}

/**
 * What a person typed, brought back to the 20 characters of a code: case, spaces and
 * dashes do not matter, and the letters that look like digits count as those digits.
 * Null when it cannot be a code.
 */
export function normalizeRecoveryCode(input: string): string | null {
  const code = input
    .toUpperCase()
    .replace(/[\s\-–—_.]/gu, '')
    .replace(/O/gu, '0')
    .replace(/[IL]/gu, '1');
  const valid = code.length === LENGTH && [...code].every((symbol) => ALPHABET.includes(symbol));
  return valid ? code : null;
}

/**
 * What the database keeps of a code. A plain hash is enough: with 100 random bits there is
 * nothing to guess, unlike with a password a person made up. The owner's id is part of it,
 * so equal codes have different hashes and a hash is worthless on another account.
 */
export function hashRecoveryCode(userId: string, normalizedCode: string): Buffer<ArrayBuffer> {
  return sha256(`scanova:recovery-code:v1|${userId}|${normalizedCode}`);
}
