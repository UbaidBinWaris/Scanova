import { randomUUID } from 'node:crypto';
import { Inject, Injectable } from '@nestjs/common';
import type { ApiConfig } from '@scanova/config/sections';
import {
  MAX_LINKS_PER_USER,
  MAX_LINK_PASSWORD_ATTEMPTS,
  SHARE_LINK_PATH,
  type CreateLinkRequest,
  type ShareLink as ShareLinkDto,
} from '@scanova/contracts/sharing';
import { FIELDS } from '@scanova/crypto/bindings';
import { decryptFieldToString, encryptField } from '@scanova/crypto/field';
import { generateShareSecret, hashShareSecret } from '@scanova/crypto/share-secret';
import type { DatabaseClient, DatabaseTransaction, Prisma } from '@scanova/database/client';
import type { Keyring } from '@scanova/keyring/keyring';
import { AuditService } from '../audit/audit.service.js';
import { LoginRateLimiter } from '../auth/login-rate-limiter.js';
import { PasswordService } from '../auth/password.service.js';
import { AppError, notFound } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import { API_CONFIG, CLOCK, DATABASE, KEYRING, type Clock } from '../platform/tokens.js';
import { LIVE_DOCUMENT } from './live.js';
import { SharedDocumentsService } from './shared-documents.service.js';

const DAY_MS = 24 * 60 * 60_000;

const WITH_DOCUMENTS = {
  documents: {
    where: { document: LIVE_DOCUMENT },
    orderBy: { position: 'asc' },
    select: { document: { select: { publicId: true, titleEnc: true } } },
  },
} as const satisfies Prisma.ShareLinkInclude;

type LinkRow = Prisma.ShareLinkGetPayload<{ include: typeof WITH_DOCUMENTS }>;

/** The links a member made (§5.6): documents for people without an account. */
@Injectable()
export class LinksService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(KEYRING) private readonly keyring: Keyring,
    @Inject(API_CONFIG) private readonly config: ApiConfig,
    @Inject(CLOCK) private readonly clock: Clock,
    private readonly shared: SharedDocumentsService,
    private readonly passwords: PasswordService,
    private readonly rateLimiter: LoginRateLimiter,
    private readonly audit: AuditService,
  ) {}

  /** Newest first. One that has stopped is listed too, so its owner learns why nobody gets in. */
  public async list(auth: AuthContext): Promise<ShareLinkDto[]> {
    const rows = await this.database.shareLink.findMany({
      where: { userId: auth.userId, expiresAt: { gt: this.clock() } },
      orderBy: [{ createdAt: 'desc' }, { id: 'desc' }],
      include: WITH_DOCUMENTS,
    });
    return this.toDtos(auth, rows);
  }

  public async create(
    auth: AuthContext,
    request: CreateLinkRequest,
    ip: string,
  ): Promise<ShareLinkDto> {
    this.rateLimiter.hitLinkCreation(auth.userId);
    const now = this.clock();
    const documentIds = await this.ownDocuments(auth, request.documentIds);
    const passwordHash =
      request.password === undefined ? null : await this.passwords.hash(request.password);
    const publicId = randomUUID();
    const secret = generateShareSecret();
    const secretEnc = await this.keyring.useProfileKey(auth.userPublicId, (key) =>
      encryptField(key, FIELDS.shareLinkSecret(publicId), secret),
    );
    const row = await this.database.$transaction(async (tx) => {
      await lockUser(tx, auth.userId);
      const existing = await tx.shareLink.count({
        where: { userId: auth.userId, expiresAt: { gt: now } },
      });
      if (existing >= MAX_LINKS_PER_USER) {
        throw new AppError('LIMIT_REACHED', {
          message: `You have ${MAX_LINKS_PER_USER} links already. End one you no longer need.`,
        });
      }
      return tx.shareLink.create({
        data: {
          publicId,
          userId: auth.userId,
          secretHash: hashShareSecret('share-link', publicId, secret),
          secretEnc,
          passwordHash,
          createdAt: now,
          expiresAt: new Date(now.getTime() + request.days * DAY_MS),
          documents: {
            create: documentIds.map((documentId, position) => ({ documentId, position })),
          },
        },
        include: WITH_DOCUMENTS,
      });
    });
    await this.audit.record('LINK_CREATED', auth.userId, {
      ip,
      linkId: publicId,
      documents: documentIds.length,
      days: request.days,
      password: passwordHash !== null,
    });
    const [link] = await this.toDtos(auth, [row]);
    if (link === undefined) {
      throw notFound();
    }
    return link;
  }

  /** Ends a link at once: the row goes, and with it every visit that is open. */
  public async end(auth: AuthContext, linkId: string, ip: string): Promise<void> {
    const ended = await this.database.shareLink.deleteMany({
      where: { publicId: linkId, userId: auth.userId },
    });
    if (ended.count === 0) {
      throw notFound();
    }
    await this.audit.record('LINK_ENDED', auth.userId, { ip, linkId });
  }

  /** Internal ids in the order asked for, each once. One that is missing, trashed or someone else's refuses all. */
  private async ownDocuments(auth: AuthContext, publicIds: readonly string[]): Promise<number[]> {
    const wanted = [...new Set(publicIds)];
    const rows = await this.database.document.findMany({
      where: { publicId: { in: wanted }, userId: auth.userId, ...LIVE_DOCUMENT },
      select: { id: true, publicId: true },
    });
    const ids = new Map(rows.map((row) => [row.publicId, row.id]));
    return wanted.map((publicId) => {
      const id = ids.get(publicId);
      if (id === undefined) {
        throw notFound();
      }
      return id;
    });
  }

  private async toDtos(auth: AuthContext, rows: readonly LinkRow[]): Promise<ShareLinkDto[]> {
    if (rows.length === 0) {
      return [];
    }
    const documents = new Map(
      rows.flatMap((row) => row.documents.map(({ document }) => [document.publicId, document])),
    );
    const titles = await this.shared.titles(auth.userPublicId, [...documents.values()]);
    return this.keyring.useProfileKey(auth.userPublicId, (key) =>
      rows.map((row) => {
        const secret = decryptFieldToString(
          key,
          FIELDS.shareLinkSecret(row.publicId),
          row.secretEnc,
        );
        return {
          id: row.publicId,
          url: `${this.portalOrigin()}${SHARE_LINK_PATH}/${row.publicId}#${secret}`,
          documents: row.documents.flatMap(({ document }) => {
            const title = titles.get(document.publicId);
            return title === undefined ? [] : [{ id: document.publicId, title }];
          }),
          hasPassword: row.passwordHash !== null,
          stopped: row.failedAttempts >= MAX_LINK_PASSWORD_ATTEMPTS,
          openCount: row.openCount,
          lastOpenedAt: row.lastOpenedAt?.toISOString() ?? null,
          expiresAt: row.expiresAt.toISOString(),
          createdAt: row.createdAt.toISOString(),
        };
      }),
    );
  }

  private portalOrigin(): string {
    const { portalOrigin } = this.config.sharing;
    if (portalOrigin === null) {
      throw new Error('Links need a member portal; the guard lets nobody get this far.');
    }
    return portalOrigin;
  }
}

/** Two requests of one person count and add one after the other, so a limit holds. */
export async function lockUser(tx: DatabaseTransaction, userId: number): Promise<void> {
  await tx.$queryRaw`SELECT id FROM users WHERE id = ${userId} FOR UPDATE`;
}
