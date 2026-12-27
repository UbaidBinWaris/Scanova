import { describe, expect, it } from 'vitest';
import { generateShareSecret, hashShareSecret } from './share-secret.js';

const LINK = '0f8fad5b-d9cb-469f-a165-70867728950e';
const OTHER = '1f8fad5b-d9cb-469f-a165-70867728950e';

describe('share secrets', () => {
  it('are 22 characters that need no escaping in an address, different every time', () => {
    const secrets = new Set(Array.from({ length: 200 }, () => generateShareSecret()));
    expect(secrets.size).toBe(200);
    for (const secret of secrets) {
      expect(secret).toMatch(/^[A-Za-z0-9_-]{22}$/u);
    }
  });

  it('are hashed together with what they open', () => {
    const secret = generateShareSecret();
    const hash = hashShareSecret('share-link', LINK, secret);
    expect(hash).toHaveLength(32);
    expect(hashShareSecret('share-link', LINK, secret).equals(hash)).toBe(true);
    expect(hashShareSecret('share-link', OTHER, secret).equals(hash)).toBe(false);
    expect(hashShareSecret('invitation', LINK, secret).equals(hash)).toBe(false);
    expect(hashShareSecret('share-link', LINK, generateShareSecret()).equals(hash)).toBe(false);
  });
});
