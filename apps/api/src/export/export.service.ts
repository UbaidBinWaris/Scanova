import { once } from 'node:events';
import { Readable } from 'node:stream';
import { Inject, Injectable } from '@nestjs/common';
import { AppLogger } from '@scanova/config/logger';
import type { Document as DocumentDto } from '@scanova/contracts/documents';
import { CryptoError } from '@scanova/crypto/errors';
import type { DatabaseClient } from '@scanova/database/client';
import { KeyringError } from '@scanova/keyring/errors';
import { StorageError } from '@scanova/storage/errors';
import { AuditService } from '../audit/audit.service.js';
import { AppError } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import { UserSlots } from '../common/user-slots.js';
import {
  DocumentsService,
  visibleTo,
  type DocumentWithFiles,
} from '../documents/documents.service.js';
import { CLOCK, DATABASE, type Clock } from '../platform/tokens.js';
import { ArchiveNames } from './archive-names.js';
import {
  LIST_FILE_NAME,
  PROBLEMS_FILE_NAME,
  documentList,
  problemList,
  type ExportedDocument,
} from './document-list.js';
import { zipStream, type ZipEntry } from './zip-stream.js';

/** One person needs one export at a time; each keeps a database and a storage connection busy. */
const MAX_EXPORTS_PER_USER = 1;
const MAX_EXPORTS_TOTAL = 3;
const RETRY_AFTER_SECONDS = 60;
const STREAM_BUFFER_BYTES = 64 * 1024;

/**
 * The whole library as one ZIP (§7.3): every document's PDF in its folder, and a
 * table with what a PDF cannot carry. The archive is made while it is sent, one
 * document at a time, so its size does not matter to the server.
 *
 * A file that cannot be read any more does not cost the person the rest: it is
 * named in the archive and the export goes on. When the server itself is in
 * trouble, or the session ends, the stream breaks off: a download that
 * looks finished is always complete.
 */
@Injectable()
export class ExportService {
  private readonly slots = new UserSlots(MAX_EXPORTS_PER_USER, MAX_EXPORTS_TOTAL);

  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(CLOCK) private readonly clock: Clock,
    private readonly documents: DocumentsService,
    private readonly audit: AuditService,
    private readonly logger: AppLogger,
  ) {}

  /** Opens the archive. Resolves once its first bytes exist, so a problem at the start is a proper error. */
  public async open(auth: AuthContext, ip: string): Promise<Readable> {
    const release = this.slots.tryAcquire(auth.userId);
    if (release === null) {
      throw new AppError('RATE_LIMITED', {
        message: 'Another download is still running. Try again in a few minutes.',
        headers: { 'retry-after': String(RETRY_AFTER_SECONDS) },
      });
    }
    const archive = Readable.from(zipStream(this.entries(auth)), {
      objectMode: false,
      highWaterMark: STREAM_BUFFER_BYTES,
    });
    // On `close`, not in the generator: a generator that never started runs no `finally`.
    archive.once('close', release);
    try {
      await once(archive, 'readable');
      await this.audit.record('DATA_EXPORTED', auth.userId, { ip, client: auth.client });
    } catch (error) {
      archive.destroy();
      throw error;
    }
    archive.once('error', (error) => {
      this.logger.failure('export.broken_off', error, { userId: auth.userPublicId });
    });
    return archive;
  }

  private async *entries(auth: AuthContext): AsyncGenerator<ZipEntry> {
    const names = new ArchiveNames([LIST_FILE_NAME, PROBLEMS_FILE_NAME]);
    const exported: ExportedDocument[] = [];
    let afterId = 0;
    for (;;) {
      await this.assertStillSignedIn(auth);
      const document = await this.next(auth, afterId);
      if (document === null) {
        break;
      }
      afterId = document.id;
      const dto = await this.describe(auth, document);
      if (dto === null) {
        continue;
      }
      const pdf = await this.openPdf(auth, document);
      if (pdf === null) {
        const problem = document.files.length === 0 ? 'NOT_UPLOADED' : 'UNREADABLE';
        exported.push({ document: dto, file: null, problem });
        continue;
      }
      const row: ExportedDocument = {
        document: dto,
        file: names.pdf(dto.folder, dto.title),
        problem: null,
      };
      exported.push(row);
      try {
        yield {
          name: row.file ?? '',
          modifiedAt: document.capturedAt,
          content: this.content(pdf, row),
        };
      } finally {
        // Also when the download ended before this file was read.
        pdf.destroy();
      }
    }

    const now = this.clock();
    yield { name: LIST_FILE_NAME, modifiedAt: now, content: single(documentList(exported)) };
    const problems = problemList(exported);
    if (problems !== null) {
      yield { name: PROBLEMS_FILE_NAME, modifiedAt: now, content: single(problems) };
    }
    this.logger.info('export.completed', {
      userId: auth.userPublicId,
      documents: exported.length,
      problems: exported.filter((row) => row.problem !== null).length,
    });
  }

  /**
   * The next document of the library (not the trash, and in a browser not the private folder),
   * read at its turn: an export can take long.
   */
  private next(auth: AuthContext, afterId: number): Promise<DocumentWithFiles | null> {
    return this.database.document.findFirst({
      where: { ...visibleTo(auth), deletedAt: null, trashedAt: null, id: { gt: afterId } },
      orderBy: { id: 'asc' },
      include: { files: true, preview: true },
    });
  }

  /** Signing out everywhere, disabling or deleting the account also ends a running export. */
  private async assertStillSignedIn(auth: AuthContext): Promise<void> {
    const session = await this.database.session.findFirst({
      where: {
        id: auth.sessionId,
        revokedAt: null,
        user: { deletedAt: null, status: 'ACTIVE' },
      },
      select: { id: true },
    });
    if (session === null) {
      throw new AppError('SESSION_REVOKED');
    }
  }

  /** Null for a document whose key is gone: it is being purged. */
  private async describe(
    auth: AuthContext,
    document: DocumentWithFiles,
  ): Promise<DocumentDto | null> {
    try {
      return await this.documents.toDto(auth, document);
    } catch (error) {
      if (error instanceof AppError && error.code === 'NOT_FOUND') {
        return null;
      }
      throw error;
    }
  }

  /**
   * The PDF with its text layer when there is one, else the PDF as it was uploaded.
   * A file replaced since the row was read is looked up once more.
   */
  private async openPdf(auth: AuthContext, document: DocumentWithFiles): Promise<Readable | null> {
    if (document.files.length === 0) {
      return null;
    }
    const pdf = await this.openAnyVariant(auth, document);
    if (pdf !== null) {
      return pdf;
    }
    const again = await this.database.document.findUnique({
      where: { id: document.id },
      include: { files: true, preview: true },
    });
    return again === null ? null : this.openAnyVariant(auth, again);
  }

  private async openAnyVariant(
    auth: AuthContext,
    document: DocumentWithFiles,
  ): Promise<Readable | null> {
    for (const variant of ['SEARCHABLE', 'ORIGINAL'] as const) {
      const file = document.files.find((candidate) => candidate.variant === variant);
      if (file === undefined) {
        continue;
      }
      try {
        const opened = await this.documents.openObject(auth.userPublicId, document.publicId, {
          objectId: file.publicId,
          objectKey: file.objectKey,
          sizeBytes: file.sizeBytes,
          sha256: file.sha256,
        });
        return opened.stream;
      } catch (error) {
        if (!isLost(error)) {
          throw error;
        }
        this.logger.failure('export.file_unreadable', error, {
          documentId: document.publicId,
          variant,
        });
      }
    }
    return null;
  }

  /** The bytes of one PDF. Damage found on the way ends this file, not the archive. */
  private async *content(pdf: Readable, row: ExportedDocument): AsyncGenerator<Uint8Array> {
    try {
      for await (const chunk of pdf) {
        yield chunk as Uint8Array;
      }
    } catch (error) {
      if (!(error instanceof CryptoError)) {
        throw error;
      }
      row.problem = 'DAMAGED';
      this.logger.failure('export.file_damaged', error, { documentId: row.document.id });
    }
  }
}

/** True when the file itself is lost or damaged, false when the server is in trouble. */
function isLost(error: unknown): boolean {
  return (
    error instanceof CryptoError ||
    (error instanceof StorageError && error.code === 'NOT_FOUND') ||
    (error instanceof KeyringError &&
      (error.code === 'KEY_NOT_FOUND' || error.code === 'KEY_DESTROYED'))
  );
}

async function* single(content: Uint8Array): AsyncGenerator<Uint8Array> {
  yield await Promise.resolve(content);
}
