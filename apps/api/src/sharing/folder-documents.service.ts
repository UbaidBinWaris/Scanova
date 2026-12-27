import { Inject, Injectable } from '@nestjs/common';
import { MAX_SHARED_FOLDER_DOCUMENTS, type FolderDocument } from '@scanova/contracts/sharing';
import type { DatabaseClient } from '@scanova/database/client';
import { AppError, notFound } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import {
  DocumentsService,
  type DocumentWithFiles,
  type OpenedFile,
} from '../documents/documents.service.js';
import { DATABASE } from '../platform/tokens.js';
import { FoldersService, lockFolder } from './folders.service.js';
import { LIVE_DOCUMENT, LIVE_DOCUMENT_OF_ANYONE } from './live.js';
import { SharedDocumentsService, type NamedUser } from './shared-documents.service.js';

type DocumentOfSomeone = DocumentWithFiles & { readonly user: NamedUser };

/** The documents in a shared folder: each one stays its owner's, under its owner's keys (§5.6). */
@Injectable()
export class FolderDocumentsService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    private readonly folders: FoldersService,
    private readonly documents: DocumentsService,
    private readonly shared: SharedDocumentsService,
  ) {}

  /** Added last first. */
  public async list(auth: AuthContext, folderId: string): Promise<FolderDocument[]> {
    const { folder } = await this.folders.accessTo(auth, folderId);
    const rows = await this.database.sharedFolderDocument.findMany({
      where: { folderId: folder.id, document: LIVE_DOCUMENT_OF_ANYONE },
      orderBy: { id: 'desc' },
      include: {
        document: {
          include: {
            files: true,
            preview: true,
            user: { select: { publicId: true, nameEnc: true } },
          },
        },
      },
    });
    const byOwner = new Map<string, DocumentOfSomeone[]>();
    for (const { document } of rows) {
      const theirs = byOwner.get(document.user.publicId) ?? [];
      theirs.push(document);
      byOwner.set(document.user.publicId, theirs);
    }
    const names = await this.shared.names(rows.map(({ document }) => document.user));
    const visible = new Map(
      (
        await Promise.all(
          [...byOwner].map(([ownerPublicId, theirs]) => this.shared.visible(ownerPublicId, theirs)),
        )
      ).flatMap((documents) => [...documents]),
    );
    return rows.flatMap(({ document, createdAt }) => {
      const seen = visible.get(document.publicId);
      const sharedBy = names.get(document.user.publicId);
      const original = document.files.find((file) => file.variant === 'ORIGINAL');
      if (seen === undefined || sharedBy === undefined || original === undefined) {
        return [];
      }
      return {
        ...seen,
        sharedBy,
        isYours: document.userId === auth.userId,
        capturedAt: document.capturedAt.toISOString(),
        addedAt: createdAt.toISOString(),
        contentSha256: Buffer.from(original.sha256).toString('hex'),
      };
    });
  }

  /** Puts own documents in. One that is in already stays as it is, so a retry is harmless. */
  public async add(
    auth: AuthContext,
    folderId: string,
    publicIds: readonly string[],
  ): Promise<void> {
    const wanted = [...new Set(publicIds)];
    await this.database.$transaction(async (tx) => {
      await lockFolder(tx, folderId);
      const { folder, access } = await this.folders.accessTo(auth, folderId, tx);
      if (access === 'VIEWER') {
        throw new AppError('FORBIDDEN', { message: 'You can look at this folder, not add to it.' });
      }
      const documents = await tx.document.findMany({
        where: { publicId: { in: wanted }, userId: auth.userId, ...LIVE_DOCUMENT },
        select: { id: true },
      });
      if (documents.length !== wanted.length) {
        throw notFound();
      }
      await tx.sharedFolderDocument.createMany({
        data: documents.map(({ id }) => ({ folderId: folder.id, documentId: id })),
        skipDuplicates: true,
      });
      const total = await tx.sharedFolderDocument.count({ where: { folderId: folder.id } });
      if (total > MAX_SHARED_FOLDER_DOCUMENTS) {
        throw new AppError('LIMIT_REACHED', {
          message: `A shared folder holds up to ${MAX_SHARED_FOLDER_DOCUMENTS} documents.`,
        });
      }
    });
  }

  /** Takes a document out of the folder: its owner may, and the folder's owner. */
  public async remove(auth: AuthContext, folderId: string, documentId: string): Promise<void> {
    const { folder, access } = await this.folders.accessTo(auth, folderId);
    const entry = await this.database.sharedFolderDocument.findFirst({
      where: { folderId: folder.id, document: { publicId: documentId } },
      select: { id: true, document: { select: { userId: true } } },
    });
    if (entry === null) {
      throw notFound();
    }
    if (access !== 'OWNER' && entry.document.userId !== auth.userId) {
      throw new AppError('FORBIDDEN', { message: 'This document was added by someone else.' });
    }
    await this.database.sharedFolderDocument.deleteMany({ where: { id: entry.id } });
  }

  public async openFile(
    auth: AuthContext,
    folderId: string,
    documentId: string,
    variant: 'ORIGINAL' | 'SEARCHABLE',
  ): Promise<OpenedFile> {
    const document = await this.documentIn(auth, folderId, documentId);
    return this.documents.openVariant(document.user.publicId, document, variant);
  }

  public async openPreview(
    auth: AuthContext,
    folderId: string,
    documentId: string,
  ): Promise<OpenedFile> {
    const document = await this.documentIn(auth, folderId, documentId);
    return this.documents.openPreviewOf(document.user.publicId, document);
  }

  private async documentIn(
    auth: AuthContext,
    folderId: string,
    documentId: string,
  ): Promise<DocumentOfSomeone> {
    const { folder } = await this.folders.accessTo(auth, folderId);
    const entry = await this.database.sharedFolderDocument.findFirst({
      where: {
        folderId: folder.id,
        document: { publicId: documentId, ...LIVE_DOCUMENT_OF_ANYONE },
      },
      include: {
        document: {
          include: {
            files: true,
            preview: true,
            user: { select: { publicId: true, nameEnc: true } },
          },
        },
      },
    });
    if (entry === null) {
      throw notFound();
    }
    return entry.document;
  }
}
