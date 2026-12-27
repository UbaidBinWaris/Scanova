import { Inject, Injectable } from '@nestjs/common';
import { AppLogger } from '@scanova/config/logger';
import type { VisibleDocument } from '@scanova/contracts/sharing';
import { FIELDS } from '@scanova/crypto/bindings';
import { openDocumentTitle } from '@scanova/crypto/document';
import { decryptFieldToString } from '@scanova/crypto/field';
import type { User } from '@scanova/database/client';
import { KeyringError } from '@scanova/keyring/errors';
import type { Keyring } from '@scanova/keyring/keyring';
import { currentPreview, type DocumentWithFiles } from '../documents/documents.service.js';
import { KEYRING } from '../platform/tokens.js';

/** Someone's name, still encrypted. */
export type NamedUser = Pick<User, 'publicId' | 'nameEnc'>;

/** Reads what other people may see of documents and accounts, each under its owner's keys. */
@Injectable()
export class SharedDocumentsService {
  public constructor(
    @Inject(KEYRING) private readonly keyring: Keyring,
    private readonly logger: AppLogger,
  ) {}

  /**
   * One owner's documents as others see them, by public id. One whose key is gone is on its
   * way out and is left out.
   */
  public async visible(
    ownerPublicId: string,
    documents: readonly DocumentWithFiles[],
  ): Promise<Map<string, VisibleDocument>> {
    const titles = await this.titles(ownerPublicId, documents);
    const visible = new Map<string, VisibleDocument>();
    for (const document of documents) {
      const title = titles.get(document.publicId);
      const original = document.files.find((file) => file.variant === 'ORIGINAL');
      if (title !== undefined && original !== undefined) {
        visible.set(document.publicId, {
          id: document.publicId,
          title,
          pageCount: document.pageCount,
          sizeBytes: Number(original.sizeBytes),
          hasSearchablePdf: document.files.some((file) => file.variant === 'SEARCHABLE'),
          hasPreview: currentPreview(document) !== null,
        });
      }
    }
    return visible;
  }

  /** The titles of one owner's documents, by public id. */
  public async titles(
    ownerPublicId: string,
    documents: readonly { readonly publicId: string; readonly titleEnc: Uint8Array }[],
  ): Promise<Map<string, string>> {
    const titles = await this.whileKeysExist(ownerPublicId, () =>
      this.keyring.useDocumentKeys(
        ownerPublicId,
        documents.map((document) => document.publicId),
        (keys) => {
          const opened = new Map<string, string>();
          for (const { publicId, titleEnc } of documents) {
            const key = keys.get(publicId);
            if (key !== undefined) {
              opened.set(publicId, openDocumentTitle(key, publicId, titleEnc));
            }
          }
          return opened;
        },
      ),
    );
    return titles ?? new Map<string, string>();
  }

  /** Names by public id. An account that is being deleted right now has none. */
  public async names(users: readonly NamedUser[]): Promise<Map<string, string>> {
    const names = new Map<string, string>();
    for (const { publicId, nameEnc } of users) {
      if (!names.has(publicId)) {
        const name = await this.whileKeysExist(publicId, () =>
          this.keyring.useProfileKey(publicId, (key) =>
            decryptFieldToString(key, FIELDS.userName(publicId), nameEnc),
          ),
        );
        if (name !== null) {
          names.set(publicId, name);
        }
      }
    }
    return names;
  }

  /**
   * An account's keys are destroyed a moment before its row says so (§5.2). Someone else's
   * list must not fail for that moment, so the person is left out instead.
   */
  private async whileKeysExist<Result>(
    ownerPublicId: string,
    read: () => Promise<Result>,
  ): Promise<Result | null> {
    try {
      return await read();
    } catch (error) {
      if (!(error instanceof KeyringError)) {
        throw error;
      }
      this.logger.event('warn', 'sharing.keys_missing', { userId: ownerPublicId });
      return null;
    }
  }
}
