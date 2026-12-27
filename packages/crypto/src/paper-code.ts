import { randomInt } from 'node:crypto';

/**
 * Codes that people copy by hand onto paper and type back months later: recovery codes and
 * the backup codes of two-step sign-in.
 *
 * Crockford's base32: digits and capital letters without I, L, O and U. 5 bits a character.
 */
const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ'; // gitleaks:allow -- not a secret (test fixture, alphabet or config pass-through)
const GROUP = 4;

/** A new random code in groups of four, such as `7KQ2-M9XD-0R4T`. */
export function generatePaperCode(length: number): string {
  let code = '';
  for (let index = 0; index < length; index += 1) {
    if (index > 0 && index % GROUP === 0) {
      code += '-';
    }
    code += ALPHABET.charAt(randomInt(ALPHABET.length));
  }
  return code;
}

/**
 * What a person typed, brought back to the characters of a code: case, spaces and dashes do
 * not matter, and the letters that look like digits count as those digits. Null when it
 * cannot be a code of this length.
 */
export function normalizePaperCode(input: string, length: number): string | null {
  const code = input
    .toUpperCase()
    .replace(/[\s\-–—_.]/gu, '')
    .replace(/O/gu, '0')
    .replace(/[IL]/gu, '1');
  const valid = code.length === length && [...code].every((symbol) => ALPHABET.includes(symbol));
  return valid ? code : null;
}
