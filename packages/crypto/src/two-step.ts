import { createHmac, randomBytes } from 'node:crypto';
import { constantTimeEqual } from './constant-time.js';
import { generatePaperCode, normalizePaperCode } from './paper-code.js';
import { sha256 } from './random.js';

/**
 * Two-step sign-in: codes from an authenticator app (TOTP, RFC 6238) and one-time backup codes.
 *
 * The parameters are the ones every authenticator app understands: HMAC-SHA-1, 6 digits,
 * 30 seconds. Several apps silently ignore any other choice and then show wrong codes.
 * SHA-1's collision weakness does not matter inside an HMAC.
 */
const STEP_MS = 30_000;
const DIGITS = 6;
/** 160 bits, as RFC 4226 §4 recommends. */
const KEY_BYTES = 20;
/** One step early and one late: clocks differ a little, and typing takes a moment. */
const WINDOW = [-1, 0, 1] as const;

const BASE32 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'; // gitleaks:allow -- not a secret (test fixture, alphabet or config pass-through)

/** 12 characters of 5 bits each: 60 bits. Guessing online is limited, and they work once. */
const BACKUP_CODE_LENGTH = 12;
export const BACKUP_CODE_COUNT = 10;

/** A new key, shared once with the authenticator app. */
export function generateAuthenticatorKey(): Buffer<ArrayBuffer> {
  return randomBytes(KEY_BYTES);
}

/** The number of the 30-second step that a moment falls into. */
export function authenticatorStep(at: Date): number {
  return Math.floor(at.getTime() / STEP_MS);
}

/** The code an authenticator app shows during a step (HOTP, RFC 4226 §5.3). */
export function authenticatorCode(key: Uint8Array, step: number): string {
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(step));
  const mac = createHmac('sha1', key).update(counter).digest();
  const offset = mac.readUInt8(mac.length - 1) & 0x0f;
  const number = mac.readUInt32BE(offset) & 0x7fffffff;
  return String(number % 10 ** DIGITS).padStart(DIGITS, '0');
}

/** Six digits, with or without a space in the middle; null when it is something else. */
export function normalizeAuthenticatorCode(input: string): string | null {
  const code = input.replace(/\s/gu, '');
  return /^[0-9]{6}$/u.test(code) ? code : null;
}

/**
 * The step a code belongs to, or null when it is not right now's code. Every candidate is
 * compared, so the time taken says nothing about which one matched.
 */
export function matchAuthenticatorCode(key: Uint8Array, code: string, at: Date): number | null {
  const current = authenticatorStep(at);
  let matched: number | null = null;
  for (const offset of WINDOW) {
    if (constantTimeEqual(authenticatorCode(key, current + offset), code)) {
      matched = current + offset;
    }
  }
  return matched;
}

/** RFC 4648 base32 without padding: how a key is typed into an authenticator app by hand. */
export function encodeBase32(bytes: Uint8Array): string {
  let text = '';
  let bits = 0;
  let value = 0;
  for (const byte of bytes) {
    value = (value << 8) | byte;
    bits += 8;
    while (bits >= 5) {
      bits -= 5;
      text += BASE32.charAt((value >>> bits) & 31);
      value &= (1 << bits) - 1;
    }
  }
  return bits === 0 ? text : text + BASE32.charAt((value << (5 - bits)) & 31);
}

/** What the QR code says: the address format authenticator apps read. */
export function authenticatorUri(key: Uint8Array, issuer: string, account: string): string {
  const label = `${encodeURIComponent(issuer)}:${encodeURIComponent(account)}`;
  const query = [
    `secret=${encodeBase32(key)}`,
    `issuer=${encodeURIComponent(issuer)}`,
    'algorithm=SHA1',
    `digits=${DIGITS}`,
    `period=${STEP_MS / 1000}`,
  ].join('&');
  return `otpauth://totp/${label}?${query}`;
}

/** New backup codes as people see them: `7KQ2-M9XD-0R4T`. */
export function generateBackupCodes(): string[] {
  return Array.from({ length: BACKUP_CODE_COUNT }, () => generatePaperCode(BACKUP_CODE_LENGTH));
}

/** The 12 characters of a typed backup code, or null when it cannot be one. */
export function normalizeBackupCode(input: string): string | null {
  return normalizePaperCode(input, BACKUP_CODE_LENGTH);
}

/** What the database keeps of a backup code; bound to its owner like a recovery code. */
export function hashBackupCode(userId: string, normalizedCode: string): Buffer<ArrayBuffer> {
  return sha256(`scanova:backup-code:v1|${userId}|${normalizedCode}`);
}
