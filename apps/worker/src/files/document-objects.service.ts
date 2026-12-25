import { createHash, randomUUID } from 'node:crypto';
import { createReadStream, createWriteStream } from 'node:fs';
import { Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { Inject, Injectable } from '@nestjs/common';
import { deriveObjectKey } from '@scanova/crypto/hierarchy';
import { zeroize } from '@scanova/crypto/zeroize';
import type { Keyring } from '@scanova/keyring/keyring';
import type { EncryptedObjectStore } from '@scanova/storage/encrypted';
import { objectKeyFor } from '@scanova/storage/object-keys';
import { ENCRYPTED_STORE, KEYRING } from '../platform/tokens.js';

export interface DocumentRef {
  readonly userId: string;
  readonly documentId: string;
}

export interface StoredFile {
  readonly objectId: string;
  readonly objectKey: string;
  readonly sizeBytes: number;
  readonly sha256: Buffer<ArrayBuffer>;
}

/** Moves a document's files between the encrypted store and a job's scratch directory. */
@Injectable()
export class DocumentObjects {
  public constructor(
    @Inject(KEYRING) private readonly keyring: Keyring,
    @Inject(ENCRYPTED_STORE) private readonly objects: EncryptedObjectStore,
  ) {}

  /** Decrypts a stored file to `path`, which must be on the tmpfs scratch directory. */
  public async decryptTo(
    document: DocumentRef,
    file: { readonly publicId: string; readonly objectKey: string },
    path: string,
  ): Promise<void> {
    const streamKey = await this.streamKey(document, file.publicId);
    try {
      const plaintext = await this.objects.get({
        objectKey: file.objectKey,
        objectId: file.publicId,
        streamKey,
      });
      await pipeline(plaintext, createWriteStream(path, { mode: 0o600 }));
    } finally {
      zeroize(streamKey);
    }
  }

  /** Encrypts the file at `path` under a stream key of its own and stores it. */
  public async encryptFrom(document: DocumentRef, path: string): Promise<StoredFile> {
    const objectId = randomUUID();
    const objectKey = objectKeyFor({ ...document, objectId });
    const hash = createHash('sha256');
    let sizeBytes = 0;
    const measuring = new Transform({
      transform(chunk: Buffer, _encoding, done): void {
        hash.update(chunk);
        sizeBytes += chunk.length;
        done(null, chunk);
      },
    });
    const streamKey = await this.streamKey(document, objectId);
    try {
      const source = createReadStream(path);
      source.on('error', (error) => measuring.destroy(error));
      source.pipe(measuring);
      await this.objects.put({ objectKey, objectId, streamKey }, measuring);
    } finally {
      zeroize(streamKey);
    }
    return { objectId, objectKey, sizeBytes, sha256: hash.digest() };
  }

  public delete(objectKey: string): Promise<void> {
    return this.objects.delete(objectKey);
  }

  private streamKey(document: DocumentRef, objectId: string): Promise<Uint8Array> {
    return this.keyring.useDocumentKey(document.userId, document.documentId, (key) =>
      deriveObjectKey(key, objectId),
    );
  }
}
