import { Inject, Injectable } from '@nestjs/common';
import { PageEditSchema } from '@scanova/contracts/documents';
import type { PageChanges } from '@scanova/contracts/page-changes';
import { openPageEdits, sealPageEdits } from '@scanova/crypto/document';
import type { DatabaseClient, DatabaseTransaction, DocumentPage } from '@scanova/database/client';
import type { Keyring } from '@scanova/keyring/keyring';
import { AppError } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import { DATABASE, KEYRING } from '../platform/tokens.js';
import { turnedEdit, turnedSize } from './page-turn.js';
import { removePages } from './pages.service.js';

/** What a PDF with rearranged pages does to the page list, worked out before the transaction. */
export interface PreparedPageChanges {
  /** How many pages the new PDF has. */
  readonly pageCount: number;
  /** The page list this was worked out from. */
  readonly before: readonly DocumentPage[];
  readonly kept: readonly {
    readonly row: DocumentPage;
    readonly position: number;
    readonly width: number;
    readonly height: number;
    /** The recipe, sealed again; absent when it stays as it is. */
    readonly editEnc?: Uint8Array<ArrayBuffer>;
  }[];
}

/**
 * Keeps the page list in step with a PDF whose pages were rearranged elsewhere than on
 * the phone (§7.3, `X-Page-Changes`): order, turned recipes, deleted pages. The phone
 * makes PDF and list from the same pages and sends one after the other; a browser only
 * changes the PDF, and a list that did not follow would give pages the wrong originals.
 */
@Injectable()
export class PageChangesService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(KEYRING) private readonly keyring: Keyring,
  ) {}

  /** Everything that needs keys, so that none of it happens while the document is locked. */
  public async prepare(
    auth: AuthContext,
    document: { readonly id: number; readonly publicId: string },
    changes: PageChanges,
  ): Promise<PreparedPageChanges> {
    const before = await this.database.documentPage.findMany({
      where: { documentId: document.id },
      orderBy: { position: 'asc' },
    });
    if (before.length === 0) {
      // No page list: nothing but the number of pages to keep.
      return { pageCount: changes.pages.length, before, kept: [] };
    }
    if (before.length !== changes.pageCount) {
      // The phone has sent a new PDF but not its pages yet.
      throw new AppError('DOCUMENT_CHANGED');
    }
    const kept = changes.pages.map(({ from, turn }, position) => {
      const row = before[from - 1]!;
      return { row, position, turn, ...turnedSize(row, turn) };
    });
    const recipes = kept.flatMap(({ row, turn }) =>
      turn === 0 || row.editEnc === null
        ? []
        : [
            {
              pageId: row.publicId,
              editEnc: row.editEnc,
              turn,
              width: row.width,
              height: row.height,
            },
          ],
    );
    const sealed =
      recipes.length === 0
        ? []
        : await this.keyring.useDocumentKey(auth.userPublicId, document.publicId, (key) => {
            const opened = openPageEdits(key, recipes);
            return sealPageEdits(
              key,
              recipes.map(({ pageId, turn, ...size }, index) => ({
                pageId,
                json: JSON.stringify(
                  turnedEdit(PageEditSchema.parse(JSON.parse(opened[index]!)), turn, size),
                ),
              })),
            );
          });
    const editByPage = new Map(recipes.map(({ pageId }, index) => [pageId, sealed[index]!]));
    return {
      pageCount: changes.pages.length,
      before,
      kept: kept.map(({ row, position, width, height }) => {
        const editEnc = editByPage.get(row.publicId);
        return { row, position, width, height, ...(editEnc === undefined ? {} : { editEnc }) };
      }),
    };
  }

  /**
   * Writes them, in the transaction that makes the new PDF current and with the document
   * locked. Returns the bucket keys of the deleted pages' originals.
   */
  public async apply(
    tx: DatabaseTransaction,
    auth: AuthContext,
    documentDbId: number,
    { pageCount, before, kept }: PreparedPageChanges,
  ): Promise<string[]> {
    const current = await tx.documentPage.findMany({ where: { documentId: documentDbId } });
    const versions = new Map(before.map((row) => [row.id, row.updatedAt.getTime()]));
    if (
      current.length !== before.length ||
      current.some((row) => versions.get(row.id) !== row.updatedAt.getTime())
    ) {
      throw new AppError('DOCUMENT_CHANGED');
    }
    const now = new Date();
    for (const { row, position, width, height, editEnc } of kept) {
      if (row.position === position && row.width === width && editEnc === undefined) {
        continue;
      }
      await tx.documentPage.update({
        where: { id: row.id },
        data: {
          position,
          width,
          height,
          ...(editEnc === undefined ? {} : { editEnc }),
          updatedAt: now,
        },
      });
    }
    const keptIds = new Set(kept.map(({ row }) => row.id));
    const released = await removePages(
      tx,
      auth,
      current.filter((row) => !keptIds.has(row.id)),
    );
    await tx.document.update({
      where: { id: documentDbId },
      data: { pageCount, ...(before.length === 0 ? {} : { pagesUpdatedAt: now }) },
    });
    return released;
  }
}
