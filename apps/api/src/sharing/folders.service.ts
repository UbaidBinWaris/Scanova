import { randomUUID } from 'node:crypto';
import { Inject, Injectable } from '@nestjs/common';
import type { SharedFolderRole } from '@scanova/contracts/enums';
import {
  MAX_SHARED_FOLDERS_PER_USER,
  type SharedFolder as SharedFolderDto,
} from '@scanova/contracts/sharing';
import { FIELDS } from '@scanova/crypto/bindings';
import { decryptFieldToString, encryptField } from '@scanova/crypto/field';
import type { DatabaseClient, DatabaseTransaction, Prisma } from '@scanova/database/client';
import type { Keyring } from '@scanova/keyring/keyring';
import { AuditService } from '../audit/audit.service.js';
import { AppError, notFound } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import { DATABASE, KEYRING } from '../platform/tokens.js';
import { lockUser } from './links.service.js';
import { LIVE_DOCUMENT_OF_ANYONE, LIVE_OWNER } from './live.js';
import { SharedDocumentsService } from './shared-documents.service.js';

const WITH_OWNER_AND_COUNTS = {
  owner: { select: { publicId: true, nameEnc: true } },
  _count: {
    select: {
      // A disabled account is still one of the people; a deleted one is not.
      members: { where: { user: { deletedAt: null } } },
      documents: { where: { document: LIVE_DOCUMENT_OF_ANYONE } },
    },
  },
} as const satisfies Prisma.SharedFolderInclude;

type FolderRow = Prisma.SharedFolderGetPayload<{ include: typeof WITH_OWNER_AND_COUNTS }>;

/** A folder the caller is in, and what they are there. */
export interface FolderAccess {
  readonly folder: FolderRow;
  readonly access: 'OWNER' | SharedFolderRole;
}

/** Shared folders (§5.6): lists of documents that several members see. */
@Injectable()
export class FoldersService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(KEYRING) private readonly keyring: Keyring,
    private readonly shared: SharedDocumentsService,
    private readonly audit: AuditService,
  ) {}

  /** Every folder the caller owns or is a member of, newest first. */
  public async list(auth: AuthContext): Promise<SharedFolderDto[]> {
    const rows = await this.database.sharedFolder.findMany({
      where: { owner: LIVE_OWNER, ...folderOf(auth) },
      orderBy: [{ createdAt: 'desc' }, { id: 'desc' }],
      include: { ...WITH_OWNER_AND_COUNTS, members: { where: { userId: auth.userId } } },
    });
    const names = await this.shared.names(rows.map((row) => row.owner));
    const folders: SharedFolderDto[] = [];
    for (const row of rows) {
      const ownerName = names.get(row.owner.publicId);
      const access = accessOf(auth, row, row.members);
      if (ownerName !== undefined && access !== null) {
        folders.push(await this.toDto({ folder: row, access }, ownerName));
      }
    }
    return folders;
  }

  public async get(auth: AuthContext, folderId: string): Promise<SharedFolderDto> {
    return this.describe(await this.accessTo(auth, folderId));
  }

  public async create(auth: AuthContext, name: string, ip: string): Promise<SharedFolderDto> {
    const publicId = randomUUID();
    const nameEnc = await this.sealName(auth.userPublicId, publicId, name);
    await this.database.$transaction(async (tx) => {
      await lockUser(tx, auth.userId);
      const existing = await tx.sharedFolder.count({ where: { ownerId: auth.userId } });
      if (existing >= MAX_SHARED_FOLDERS_PER_USER) {
        throw new AppError('LIMIT_REACHED', {
          message: `You have ${MAX_SHARED_FOLDERS_PER_USER} shared folders already.`,
        });
      }
      await tx.sharedFolder.create({ data: { publicId, ownerId: auth.userId, nameEnc } });
    });
    await this.audit.record('FOLDER_CREATED', auth.userId, { ip, folderId: publicId });
    return this.get(auth, publicId);
  }

  public async rename(auth: AuthContext, folderId: string, name: string): Promise<SharedFolderDto> {
    const { folder } = await this.ownedBy(auth, folderId);
    await this.database.sharedFolder.updateMany({
      where: { id: folder.id },
      data: { nameEnc: await this.sealName(auth.userPublicId, folderId, name) },
    });
    return this.get(auth, folderId);
  }

  /** Ends the sharing. Every document stays with its owner. */
  public async delete(auth: AuthContext, folderId: string, ip: string): Promise<void> {
    const { folder } = await this.ownedBy(auth, folderId);
    await this.database.sharedFolder.deleteMany({ where: { id: folder.id } });
    await this.audit.record('FOLDER_DELETED', auth.userId, { ip, folderId });
  }

  /**
   * The folder, if the caller is in it. To everyone else it does not exist.
   * Inside a transaction, pass it: the answer is then as fresh as the lock.
   */
  public async accessTo(
    auth: AuthContext,
    folderId: string,
    database: DatabaseTransaction = this.database,
  ): Promise<FolderAccess> {
    const row = await database.sharedFolder.findFirst({
      where: { publicId: folderId, owner: LIVE_OWNER, ...folderOf(auth) },
      include: { ...WITH_OWNER_AND_COUNTS, members: { where: { userId: auth.userId } } },
    });
    const access = row === null ? null : accessOf(auth, row, row.members);
    if (row === null || access === null) {
      throw notFound();
    }
    return { folder: row, access };
  }

  /** The folder, if it is the caller's own. Its members learn that this is not theirs to do. */
  public async ownedBy(
    auth: AuthContext,
    folderId: string,
    database: DatabaseTransaction = this.database,
  ): Promise<FolderAccess> {
    const found = await this.accessTo(auth, folderId, database);
    if (found.access !== 'OWNER') {
      throw new AppError('FORBIDDEN', { message: 'Only the owner of this folder can do this.' });
    }
    return found;
  }

  public async describe(found: FolderAccess): Promise<SharedFolderDto> {
    const { owner } = found.folder;
    const ownerName = (await this.shared.names([owner])).get(owner.publicId);
    if (ownerName === undefined) {
      throw notFound();
    }
    return this.toDto(found, ownerName);
  }

  public openName(folder: Pick<FolderRow, 'publicId' | 'nameEnc' | 'owner'>): Promise<string> {
    return this.keyring.useProfileKey(folder.owner.publicId, (key) =>
      decryptFieldToString(key, FIELDS.sharedFolderName(folder.publicId), folder.nameEnc),
    );
  }

  private async toDto(
    { folder, access }: FolderAccess,
    ownerName: string,
  ): Promise<SharedFolderDto> {
    return {
      id: folder.publicId,
      name: await this.openName(folder),
      access,
      ownerName,
      peopleCount: folder._count.members + 1,
      documentCount: folder._count.documents,
      createdAt: folder.createdAt.toISOString(),
    };
  }

  private sealName(
    ownerPublicId: string,
    folderId: string,
    name: string,
  ): Promise<Buffer<ArrayBuffer>> {
    return this.keyring.useProfileKey(ownerPublicId, (key) =>
      encryptField(key, FIELDS.sharedFolderName(folderId), name),
    );
  }
}

function folderOf(auth: AuthContext): Prisma.SharedFolderWhereInput {
  return { OR: [{ ownerId: auth.userId }, { members: { some: { userId: auth.userId } } }] };
}

function accessOf(
  auth: AuthContext,
  folder: { readonly ownerId: number },
  ownMembership: readonly { readonly role: SharedFolderRole }[],
): FolderAccess['access'] | null {
  return folder.ownerId === auth.userId ? 'OWNER' : (ownMembership[0]?.role ?? null);
}

/** Joining, leaving, adding and removing in one folder happen one after the other. */
export async function lockFolder(tx: DatabaseTransaction, folderId: string): Promise<void> {
  await tx.$queryRaw`SELECT id FROM shared_folders WHERE public_id = ${folderId}::uuid FOR UPDATE`;
}
