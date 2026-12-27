import { generatePaperCode, normalizePaperCode } from './paper-code.js';
import { sha256 } from './random.js';

/** 20 characters of 5 bits each: 100 bits. */
const LENGTH = 20;

/** A new code as people see it: `7KQ2-M9XD-0R4T-HB6V-ZC3P`. */
export function generateRecoveryCode(): string {
  return generatePaperCode(LENGTH);
}

/** The 20 characters of a typed code, or null when it cannot be one. */
export function normalizeRecoveryCode(input: string): string | null {
  return normalizePaperCode(input, LENGTH);
}

/**
 * What the database keeps of a code. A plain hash is enough: with 100 random bits there is
 * nothing to guess, unlike with a password a person made up. The owner's id is part of it,
 * so equal codes have different hashes and a hash is worthless on another account.
 */
export function hashRecoveryCode(userId: string, normalizedCode: string): Buffer<ArrayBuffer> {
  return sha256(`scanova:recovery-code:v1|${userId}|${normalizedCode}`);
}
