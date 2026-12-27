import { Inject, Injectable } from '@nestjs/common';
import {
  MAX_LINK_PASSWORD_ATTEMPTS,
  type LinkVisit,
  type OpenLinkRequest,
  type OpenedLink,
} from '@scanova/contracts/sharing';
import { constantTimeEqual } from '@scanova/crypto/constant-time';
import { randomToken } from '@scanova/crypto/random';
import { hashShareSecret } from '@scanova/crypto/share-secret';
import type { DatabaseClient, Prisma, ShareLink } from '@scanova/database/client';
import { AuditService } from '../audit/audit.service.js';
import { LoginRateLimiter } from '../auth/login-rate-limiter.js';
import { PasswordService } from '../auth/password.service.js';
import { AppError, notFound } from '../common/app-error.js';
import { UserSlots } from '../common/user-slots.js';
import {
  DocumentsService,
  type DocumentWithFiles,
  type OpenedFile,
} from '../documents/documents.service.js';
import { CLOCK, DATABASE, type Clock } from '../platform/tokens.js';
import { LIVE_DOCUMENT, liveLink } from './live.js';
import { SharedDocumentsService } from './shared-documents.service.js';

/** How long a browser stays in after opening a link. Never longer than the link itself. */
const VISIT_MS = 12 * 60 * 60_000;
/** Of one link. The oldest make room, and get in again with the address they have. */
const MAX_VISITS_PER_LINK = 200;
/** PDFs being sent at once: visitors are strangers, so they must not take all the server has. */
const MAX_DOWNLOADS_PER_LINK = 4;
const MAX_DOWNLOADS_TOTAL = 16;
const RETRY_AFTER_SECONDS = 15;

/** Compared with when there is no such link, so every refusal does the same work. */
const NO_HASH = Buffer.alloc(32);

type VisitedLink = Prisma.ShareLinkGetPayload<{
  include: {
    user: { select: { publicId: true; nameEnc: true } };
    documents: { select: { document: { include: { files: true; preview: true } } } };
  };
}>;

/**
 * Links from the other side: someone without an account opens one (§5.6). Whatever is
 * wrong (no such link, a wrong secret, ended, over, stopped, the owner gone), the answer
 * is the same `NOT_FOUND`.
 */
@Injectable()
export class LinkVisitsService {
  private readonly downloads = new UserSlots(MAX_DOWNLOADS_PER_LINK, MAX_DOWNLOADS_TOTAL);

  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(CLOCK) private readonly clock: Clock,
    private readonly documents: DocumentsService,
    private readonly shared: SharedDocumentsService,
    private readonly passwords: PasswordService,
    private readonly rateLimiter: LoginRateLimiter,
    private readonly audit: AuditService,
  ) {}

  /** Exchanges the secret, and the password if there is one, for a visit. */
  public async open(linkId: string, request: OpenLinkRequest, ip: string): Promise<LinkVisit> {
    this.rateLimiter.hitLinkOpening(ip);
    const now = this.clock();
    const link = await this.database.shareLink.findFirst({
      where: { publicId: linkId, ...liveLink(now) },
    });
    const presented = hashShareSecret('share-link', linkId, request.secret);
    const matches = constantTimeEqual(presented, link?.secretHash ?? NO_HASH);
    if (link === null || !matches) {
      throw notFound();
    }
    if (link.passwordHash !== null) {
      await this.checkPassword(link, link.passwordHash, request.password, ip);
    }

    const token = randomToken();
    const expiresAt = new Date(Math.min(now.getTime() + VISIT_MS, link.expiresAt.getTime()));
    await this.database.$transaction(async (tx) => {
      // Also locks the row, so a link that is being ended gets no visit after that.
      const counted = await tx.shareLink.updateMany({
        where: { id: link.id },
        data: { openCount: { increment: 1 }, lastOpenedAt: now },
      });
      if (counted.count === 0) {
        throw notFound();
      }
      const surplus = await tx.shareLinkVisit.findMany({
        where: { linkId: link.id },
        orderBy: { id: 'desc' },
        skip: MAX_VISITS_PER_LINK - 1,
        select: { id: true },
      });
      await tx.shareLinkVisit.deleteMany({ where: { id: { in: surplus.map(({ id }) => id) } } });
      await tx.shareLinkVisit.create({
        data: { linkId: link.id, tokenHash: hashShareSecret('visit', linkId, token), expiresAt },
      });
    });
    await this.audit.record('LINK_OPENED', null, { ip, linkId });
    return { token, expiresAt: expiresAt.toISOString() };
  }

  /** What the link shows right now. */
  public async view(linkId: string, token: string): Promise<OpenedLink> {
    const link = await this.visited(linkId, token);
    const [names, visible] = await Promise.all([
      this.shared.names([link.user]),
      this.shared.visible(
        link.user.publicId,
        link.documents.map(({ document }) => document),
      ),
    ]);
    const sharedBy = names.get(link.user.publicId);
    if (sharedBy === undefined) {
      throw notFound();
    }
    return {
      sharedBy,
      expiresAt: link.expiresAt.toISOString(),
      documents: link.documents.flatMap(({ document }) => visible.get(document.publicId) ?? []),
    };
  }

  public async openFile(
    linkId: string,
    token: string,
    documentId: string,
    variant: 'ORIGINAL' | 'SEARCHABLE',
  ): Promise<OpenedFile> {
    const { link, document } = await this.visitedDocument(linkId, token, documentId);
    const release = this.downloads.tryAcquire(link.id);
    if (release === null) {
      throw new AppError('RATE_LIMITED', {
        message: 'Too many downloads at the same time. Try again in a moment.',
        headers: { 'retry-after': String(RETRY_AFTER_SECONDS) },
      });
    }
    try {
      const file = await this.documents.openVariant(link.user.publicId, document, variant);
      if (file.stream.closed) {
        release();
      } else {
        file.stream.once('close', release);
      }
      return file;
    } catch (error) {
      release();
      throw error;
    }
  }

  public async openPreview(linkId: string, token: string, documentId: string): Promise<OpenedFile> {
    const { link, document } = await this.visitedDocument(linkId, token, documentId);
    return this.documents.openPreviewOf(link.user.publicId, document);
  }

  private async visitedDocument(
    linkId: string,
    token: string,
    documentId: string,
  ): Promise<{ link: VisitedLink; document: DocumentWithFiles }> {
    const link = await this.visited(linkId, token, documentId);
    const [found] = link.documents;
    if (found === undefined) {
      throw notFound();
    }
    return { link, document: found.document };
  }

  /**
   * The link of a visit that still holds, with its documents or only the one asked for.
   * Looked up for every request, files included.
   */
  private async visited(linkId: string, token: string, documentId?: string): Promise<VisitedLink> {
    const now = this.clock();
    const link = await this.database.shareLink.findFirst({
      where: {
        publicId: linkId,
        ...liveLink(now),
        visits: {
          some: { tokenHash: hashShareSecret('visit', linkId, token), expiresAt: { gt: now } },
        },
      },
      include: {
        user: { select: { publicId: true, nameEnc: true } },
        documents: {
          where: {
            document: {
              ...LIVE_DOCUMENT,
              ...(documentId === undefined ? {} : { publicId: documentId }),
            },
          },
          orderBy: { position: 'asc' },
          select: { document: { include: { files: true, preview: true } } },
        },
      },
    });
    if (link === null) {
      throw notFound();
    }
    return link;
  }

  /**
   * People choose short passwords for links, so the tries are limited for the link's whole
   * life. Each one is counted before it is checked: any number at the same time still get no
   * more than the limit. A right one, and one the server could not check, is given back.
   */
  private async checkPassword(
    link: ShareLink,
    passwordHash: string,
    password: string | undefined,
    ip: string,
  ): Promise<void> {
    if (password === undefined) {
      throw new AppError('LINK_PASSWORD_REQUIRED');
    }
    const [counted] = await this.database.shareLink.updateManyAndReturn({
      where: { id: link.id, failedAttempts: { lt: MAX_LINK_PASSWORD_ATTEMPTS } },
      data: { failedAttempts: { increment: 1 } },
      select: { failedAttempts: true },
    });
    if (counted === undefined) {
      throw notFound();
    }
    let right: boolean;
    try {
      right = await this.passwords.verify(passwordHash, password);
    } catch (error) {
      await this.giveBack(link.id);
      throw error;
    }
    if (right) {
      await this.giveBack(link.id);
      return;
    }
    if (counted.failedAttempts >= MAX_LINK_PASSWORD_ATTEMPTS) {
      await this.audit.record('LINK_STOPPED', null, { ip, linkId: link.publicId });
    }
    throw new AppError('LINK_PASSWORD_WRONG');
  }

  private async giveBack(linkId: number): Promise<void> {
    await this.database.shareLink.updateMany({
      where: { id: linkId },
      data: { failedAttempts: { decrement: 1 } },
    });
  }
}
