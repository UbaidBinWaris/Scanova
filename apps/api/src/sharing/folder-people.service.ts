import { randomUUID } from 'node:crypto';
import { Inject, Injectable } from '@nestjs/common';
import type { ApiConfig } from '@scanova/config/sections';
import type { SharedFolderRole } from '@scanova/contracts/enums';
import {
  INVITATION_DAYS,
  INVITATION_PATH,
  MAX_OPEN_INVITATIONS,
  MAX_SHARED_FOLDER_MEMBERS,
  type CreatedInvitation,
  type InvitationPreview,
  type SharedFolder as SharedFolderDto,
  type SharedFolderPeople,
} from '@scanova/contracts/sharing';
import { FIELDS } from '@scanova/crypto/bindings';
import { constantTimeEqual } from '@scanova/crypto/constant-time';
import { decryptFieldToString } from '@scanova/crypto/field';
import { generateShareSecret, hashShareSecret } from '@scanova/crypto/share-secret';
import type {
  DatabaseClient,
  DatabaseTransaction,
  Prisma,
  SharedFolderInvitation,
} from '@scanova/database/client';
import type { Keyring } from '@scanova/keyring/keyring';
import { AuditService } from '../audit/audit.service.js';
import { AppError, notFound } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import { API_CONFIG, CLOCK, DATABASE, KEYRING, type Clock } from '../platform/tokens.js';
import { FoldersService, lockFolder } from './folders.service.js';
import { LIVE_OWNER } from './live.js';
import { SharedDocumentsService } from './shared-documents.service.js';

const DAY_MS = 24 * 60 * 60_000;
/** Compared with when there is no such invitation, so every refusal does the same work. */
const NO_HASH = Buffer.alloc(32);

const WITH_FOLDER = {
  folder: { include: { owner: { select: { publicId: true, nameEnc: true } } } },
} as const satisfies Prisma.SharedFolderInvitationInclude;

type OpenInvitation = Prisma.SharedFolderInvitationGetPayload<{ include: typeof WITH_FOLDER }>;

/** Who is in a shared folder, and how others get in (§5.6). */
@Injectable()
export class FolderPeopleService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(KEYRING) private readonly keyring: Keyring,
    @Inject(API_CONFIG) private readonly config: ApiConfig,
    @Inject(CLOCK) private readonly clock: Clock,
    private readonly folders: FoldersService,
    private readonly shared: SharedDocumentsService,
    private readonly audit: AuditService,
  ) {}

  /** Everyone sees who is in; only the owner sees addresses and open invitations. */
  public async list(auth: AuthContext, folderId: string): Promise<SharedFolderPeople> {
    const { folder, access } = await this.folders.accessTo(auth, folderId);
    const members = await this.database.sharedFolderMember.findMany({
      where: { folderId: folder.id, user: { deletedAt: null } },
      orderBy: { id: 'asc' },
      include: { user: { select: { id: true, publicId: true, nameEnc: true, emailEnc: true } } },
    });
    const names = await this.shared.names([folder.owner, ...members.map(({ user }) => user)]);
    const isOwner = access === 'OWNER';
    const people: SharedFolderPeople['members'] = [];
    for (const { publicId, user, role, createdAt } of members) {
      const name = names.get(user.publicId);
      if (name === undefined) {
        continue;
      }
      people.push({
        id: publicId,
        name,
        email: isOwner
          ? await this.keyring.useProfileKey(user.publicId, (key) =>
              decryptFieldToString(key, FIELDS.userEmail(user.publicId), user.emailEnc),
            )
          : null,
        role,
        isYou: user.id === auth.userId,
        joinedAt: createdAt.toISOString(),
      });
    }
    const invitations = isOwner
      ? await this.database.sharedFolderInvitation.findMany({
          where: { folderId: folder.id, expiresAt: { gt: this.clock() } },
          orderBy: { id: 'desc' },
        })
      : [];
    return {
      ownerName: names.get(folder.owner.publicId) ?? '',
      members: people,
      invitations: invitations.map(invitationToDto),
    };
  }

  /** Leaves someone else's folder, with the own documents. An owner deletes the folder instead. */
  public async leave(auth: AuthContext, folderId: string, ip: string): Promise<void> {
    await this.database.$transaction(async (tx) => {
      await lockFolder(tx, folderId);
      const { folder, access } = await this.folders.accessTo(auth, folderId, tx);
      if (access === 'OWNER') {
        throw new AppError('FORBIDDEN', {
          message: 'This folder is yours. Delete it to stop sharing.',
        });
      }
      await this.takeOut(tx, folder.id, auth.userId);
    });
    await this.audit.record('FOLDER_LEFT', auth.userId, { ip, folderId });
  }

  public async remove(
    auth: AuthContext,
    folderId: string,
    memberId: string,
    ip: string,
  ): Promise<void> {
    const removed = await this.database.$transaction(async (tx) => {
      await lockFolder(tx, folderId);
      const { folder } = await this.folders.ownedBy(auth, folderId, tx);
      const member = await tx.sharedFolderMember.findFirst({
        where: { publicId: memberId, folderId: folder.id },
        include: { user: { select: { publicId: true } } },
      });
      if (member === null) {
        throw notFound();
      }
      await this.takeOut(tx, folder.id, member.userId);
      return member.user.publicId;
    });
    await this.audit.record('FOLDER_MEMBER_REMOVED', auth.userId, {
      ip,
      folderId,
      targetUserId: removed,
    });
  }

  /** The answer is the only place the address ever appears. */
  public async invite(
    auth: AuthContext,
    folderId: string,
    role: SharedFolderRole,
    ip: string,
  ): Promise<CreatedInvitation> {
    const now = this.clock();
    const publicId = randomUUID();
    const secret = generateShareSecret();
    const invitation = await this.database.$transaction(async (tx) => {
      await lockFolder(tx, folderId);
      const { folder } = await this.folders.ownedBy(auth, folderId, tx);
      const open = await tx.sharedFolderInvitation.count({
        where: { folderId: folder.id, expiresAt: { gt: now } },
      });
      if (open >= MAX_OPEN_INVITATIONS) {
        throw new AppError('LIMIT_REACHED', {
          message: `${MAX_OPEN_INVITATIONS} invitations are open already. Withdraw one first.`,
        });
      }
      return tx.sharedFolderInvitation.create({
        data: {
          publicId,
          folderId: folder.id,
          secretHash: hashShareSecret('invitation', publicId, secret),
          role,
          createdAt: now,
          expiresAt: new Date(now.getTime() + INVITATION_DAYS * DAY_MS),
        },
      });
    });
    await this.audit.record('FOLDER_INVITATION_CREATED', auth.userId, {
      ip,
      folderId,
      invitationId: publicId,
      role,
    });
    return {
      ...invitationToDto(invitation),
      url: `${this.portalOrigin()}${INVITATION_PATH}/${publicId}#${secret}`,
    };
  }

  public async withdraw(auth: AuthContext, folderId: string, invitationId: string): Promise<void> {
    const { folder } = await this.folders.ownedBy(auth, folderId);
    const withdrawn = await this.database.sharedFolderInvitation.deleteMany({
      where: { publicId: invitationId, folderId: folder.id },
    });
    if (withdrawn.count === 0) {
      throw notFound();
    }
  }

  /** What an invitation is for, before it is accepted. Looking does not use it up. */
  public async look(
    auth: AuthContext,
    invitationId: string,
    secret: string,
  ): Promise<InvitationPreview> {
    const invitation = await this.openInvitation(invitationId, secret, this.database);
    const { folder } = invitation;
    const ownerName = (await this.shared.names([folder.owner])).get(folder.owner.publicId);
    if (ownerName === undefined) {
      throw notFound();
    }
    return {
      folderName: await this.folders.openName(folder),
      ownerName,
      role: invitation.role,
      alreadyIn: await this.isIn(this.database, auth, folder),
      expiresAt: invitation.expiresAt.toISOString(),
    };
  }

  /** Joins the folder and uses the invitation up. Someone who is in already changes nothing. */
  public async accept(
    auth: AuthContext,
    invitationId: string,
    secret: string,
    ip: string,
  ): Promise<SharedFolderDto> {
    const { folder } = await this.openInvitation(invitationId, secret, this.database);
    const joined = await this.database.$transaction(async (tx) => {
      await lockFolder(tx, folder.publicId);
      // Again, now that nobody else can use it: of two people at the same time, one gets in.
      const invitation = await this.openInvitation(invitationId, secret, tx);
      if (await this.isIn(tx, auth, folder)) {
        return false;
      }
      const members = await tx.sharedFolderMember.count({ where: { folderId: folder.id } });
      if (members >= MAX_SHARED_FOLDER_MEMBERS) {
        throw new AppError('LIMIT_REACHED', { message: 'This folder is full.' });
      }
      await tx.sharedFolderInvitation.delete({ where: { id: invitation.id } });
      await tx.sharedFolderMember.create({
        data: { folderId: folder.id, userId: auth.userId, role: invitation.role },
      });
      return true;
    });
    if (joined) {
      await this.audit.record('FOLDER_JOINED', auth.userId, {
        ip,
        folderId: folder.publicId,
        invitationId,
      });
    }
    return this.folders.get(auth, folder.publicId);
  }

  /** One answer for every refusal, as with links. */
  private async openInvitation(
    invitationId: string,
    secret: string,
    database: DatabaseTransaction,
  ): Promise<OpenInvitation> {
    const invitation = await database.sharedFolderInvitation.findFirst({
      where: {
        publicId: invitationId,
        expiresAt: { gt: this.clock() },
        folder: { owner: LIVE_OWNER },
      },
      include: WITH_FOLDER,
    });
    const presented = hashShareSecret('invitation', invitationId, secret);
    const matches = constantTimeEqual(presented, invitation?.secretHash ?? NO_HASH);
    if (invitation === null || !matches) {
      throw notFound();
    }
    return invitation;
  }

  private async isIn(
    database: DatabaseTransaction,
    auth: AuthContext,
    folder: { readonly id: number; readonly ownerId: number },
  ): Promise<boolean> {
    return (
      folder.ownerId === auth.userId ||
      (await database.sharedFolderMember.count({
        where: { folderId: folder.id, userId: auth.userId },
      })) > 0
    );
  }

  /** Someone who goes takes their documents along. */
  private async takeOut(tx: DatabaseTransaction, folderId: number, userId: number): Promise<void> {
    await tx.sharedFolderDocument.deleteMany({ where: { folderId, document: { userId } } });
    await tx.sharedFolderMember.deleteMany({ where: { folderId, userId } });
  }

  private portalOrigin(): string {
    const { portalOrigin } = this.config.sharing;
    if (portalOrigin === null) {
      throw new Error('Invitations need a member portal; the guard lets nobody get this far.');
    }
    return portalOrigin;
  }
}

function invitationToDto(row: SharedFolderInvitation): SharedFolderPeople['invitations'][number] {
  return {
    id: row.publicId,
    role: row.role,
    expiresAt: row.expiresAt.toISOString(),
    createdAt: row.createdAt.toISOString(),
  };
}
