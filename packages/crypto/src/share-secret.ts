import { randomToken, sha256 } from './random.js';

/** 128 random bits: 22 base64url characters. */
const SECRET_BYTES = 16;

/**
 * What a secret opens. It is part of the hash, so the secret of an invitation can never
 * open a link, and a hash copied to another row is worthless there.
 */
export type ShareSecretKind = 'share-link' | 'invitation' | 'visit';

/** The secret in the address of a link or an invitation (§5.6). */
export function generateShareSecret(): string {
  return randomToken(SECRET_BYTES);
}

/**
 * What the database keeps of a secret. A plain hash is enough: the secret is random and
 * long, so there is nothing to guess, unlike with a password a person made up.
 */
export function hashShareSecret(
  kind: ShareSecretKind,
  id: string,
  secret: string,
): Buffer<ArrayBuffer> {
  return sha256(`scanova:${kind}:v1|${id}|${secret}`);
}
