import { mkdir, mkdtemp, rm } from 'node:fs/promises';
import { join } from 'node:path';
import { Inject, Injectable } from '@nestjs/common';
import { AppLogger } from '@scanova/config/logger';
import type { WorkerConfig } from '@scanova/config/sections';
import { JOB_NAMES } from '@scanova/contracts/jobs';
import type { DatabaseClient } from '@scanova/database/client';
import type { JobContext, JobProducer } from '@scanova/jobs/queue';
import { KeyringError } from '@scanova/keyring/errors';
import { DocumentObjects, type StoredFile } from '../files/document-objects.service.js';
import { ToolError } from '../platform/run-tool.js';
import { DATABASE, JOBS, PREVIEW_ENGINE, WORKER_CONFIG } from '../platform/tokens.js';
import type { PreviewEngine } from './preview-engine.js';

/** Previews queued by one catch-up; the next one continues. */
const CATCH_UP_LIMIT = 5000;

export type PreviewOutcome =
  | 'STORED'
  /** The file has no page that can be drawn. Recorded, so it is not tried again. */
  | 'NONE'
  | 'SKIPPED'
  | 'SUPERSEDED';

/**
 * A small picture of a document's first page, for lists (§5.1, §6): decrypt the original
 * to the tmpfs scratch directory → draw → encrypt → store. It says which original it was
 * made from, and is never served for another one. Previews are the server's own
 * convenience: they do not count towards the owner's storage, and making one does not
 * change the document's `updatedAt`, so no phone syncs because of it.
 */
@Injectable()
export class PreviewService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(PREVIEW_ENGINE) private readonly engine: PreviewEngine,
    @Inject(JOBS) private readonly jobs: JobProducer,
    @Inject(WORKER_CONFIG) private readonly config: WorkerConfig,
    private readonly files: DocumentObjects,
    private readonly logger: AppLogger,
  ) {}

  public async process(
    documentId: string,
    context: Pick<JobContext, 'isFinalAttempt' | 'signal'>,
  ): Promise<PreviewOutcome> {
    const document = await this.database.document.findUnique({
      where: { publicId: documentId },
      include: {
        files: { where: { variant: 'ORIGINAL' } },
        preview: true,
        user: { select: { publicId: true, deletedAt: true } },
      },
    });
    const original = document?.files[0];
    if (
      document === null ||
      original === undefined ||
      document.deletedAt !== null ||
      document.user.deletedAt !== null ||
      document.preview?.sourceObjectId === original.publicId
    ) {
      return 'SKIPPED';
    }
    const ref = { userId: document.user.publicId, documentId };
    await mkdir(this.config.ocr.tmpDir, { recursive: true, mode: 0o700 });
    const workDir = await mkdtemp(join(this.config.ocr.tmpDir, 'preview-'));
    let stored: StoredFile | null = null;
    try {
      const inputPath = join(workDir, 'input.pdf');
      const outputPath = join(workDir, 'preview.jpg');
      await this.files.decryptTo(ref, original, inputPath);
      if (await this.draw({ inputPath, outputPath, workDir, signal: context.signal }, context)) {
        stored = await this.files.encryptFrom(ref, outputPath);
      }
      const stale = await this.commit(document.id, original.publicId, stored);
      if (stale === null) {
        await this.discard(stored, documentId);
        return 'SUPERSEDED';
      }
      for (const objectKey of stale) {
        await this.files.delete(objectKey).catch((error: unknown) => {
          this.logger.failure('preview.stale_object_not_deleted', error, { documentId });
        });
      }
      return stored === null ? 'NONE' : 'STORED';
    } catch (error) {
      await this.discard(stored, documentId);
      if (
        error instanceof KeyringError &&
        (error.code === 'KEY_NOT_FOUND' || error.code === 'KEY_DESTROYED')
      ) {
        // The document or its owner was deleted meanwhile: nothing left to do.
        return 'SKIPPED';
      }
      throw error;
    } finally {
      // Always: the scratch directory holds plaintext.
      await rm(workDir, { recursive: true, force: true });
    }
  }

  /**
   * Queues a preview for every document that has none for its current file: documents from
   * before previews existed, and uploads whose job was lost. Newest first, and all of them
   * after new uploads, which would otherwise wait for a whole library to be drawn.
   */
  public async queueMissing(): Promise<number> {
    const missing = await this.database.$queryRaw<{ id: string }[]>`
      SELECT d.public_id AS id
      FROM documents d
      JOIN file_objects f ON f.document_id = d.id AND f.variant = 'ORIGINAL'
      LEFT JOIN document_previews p ON p.document_id = d.id
      WHERE d.status = 'READY' AND d.deleted_at IS NULL
        AND (p.id IS NULL OR p.source_object_id <> f.public_id)
      ORDER BY d.updated_at DESC
      LIMIT ${CATCH_UP_LIMIT}`;
    let queued = 0;
    for (const { id } of missing) {
      const job = await this.jobs.enqueue(
        JOB_NAMES.documentPreview,
        { documentId: id },
        { background: true },
      );
      if (job !== null) {
        queued += 1;
      }
    }
    return queued;
  }

  /** A file the engine still chokes on at the last attempt has no preview; that is not an error. */
  private async draw(
    request: Parameters<PreviewEngine['run']>[0],
    context: Pick<JobContext, 'isFinalAttempt' | 'signal'>,
  ): Promise<boolean> {
    try {
      return await this.engine.run(request);
    } catch (error) {
      const broken = error instanceof ToolError && /^(EXIT|SIGNAL)_/u.test(error.code);
      if (broken && context.isFinalAttempt && !context.signal.aborted) {
        return false;
      }
      throw error;
    }
  }

  /** Object keys that are garbage now, or null when the file was replaced or deleted meanwhile. */
  private commit(
    documentDbId: number,
    sourceObjectId: string,
    stored: StoredFile | null,
  ): Promise<string[] | null> {
    return this.database.$transaction(async (tx) => {
      // Same row lock as the upload commit, so the file cannot change in between.
      await tx.$queryRaw`SELECT id FROM documents WHERE id = ${documentDbId} FOR UPDATE`;
      const current = await tx.document.findFirst({
        where: { id: documentDbId, deletedAt: null },
        include: { files: { where: { variant: 'ORIGINAL' } }, preview: true },
      });
      if (current?.files[0]?.publicId !== sourceObjectId) {
        return null;
      }
      const row = {
        sourceObjectId,
        objectId: stored?.objectId ?? null,
        objectKey: stored?.objectKey ?? null,
        sizeBytes: stored?.sizeBytes ?? null,
        sha256: stored?.sha256 ?? null,
        createdAt: new Date(),
      };
      await tx.documentPreview.upsert({
        where: { documentId: documentDbId },
        create: { documentId: documentDbId, ...row },
        update: row,
      });
      const previous = current.preview?.objectKey ?? null;
      return previous === null ? [] : [previous];
    });
  }

  private async discard(stored: StoredFile | null, documentId: string): Promise<void> {
    if (stored === null) {
      return;
    }
    await this.files.delete(stored.objectKey).catch((error: unknown) => {
      this.logger.failure('preview.object_not_deleted', error, { documentId });
    });
  }
}
