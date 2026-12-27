import { MAX_LINK_PASSWORD_ATTEMPTS } from '@scanova/contracts/sharing';
import type { Prisma } from '@scanova/database/client';

/**
 * What counts as "there" when something is shared (§5.6). These conditions are part of
 * every single query for other people's documents, so a document that goes to the trash, an
 * account that is disabled or a link that is over is gone for everyone with the next request.
 */

/** Only members share: an administrator's account is for administration. */
export const LIVE_OWNER = {
  status: 'ACTIVE',
  deletedAt: null,
  userType: 'MEMBER',
} as const satisfies Prisma.UserWhereInput;

/** Uploaded, neither in the trash nor deleted, and not in its owner's private folder. */
export const LIVE_DOCUMENT = {
  status: 'READY',
  deletedAt: null,
  trashedAt: null,
  isPrivate: false,
} as const satisfies Prisma.DocumentWhereInput;

/** In a folder the documents belong to several people, so each one's owner counts too. */
export const LIVE_DOCUMENT_OF_ANYONE = {
  ...LIVE_DOCUMENT,
  user: LIVE_OWNER,
} as const satisfies Prisma.DocumentWhereInput;

/** Not over, not stopped, and with something left to show. */
export function liveLink(now: Date): Prisma.ShareLinkWhereInput {
  return {
    expiresAt: { gt: now },
    failedAttempts: { lt: MAX_LINK_PASSWORD_ATTEMPTS },
    user: LIVE_OWNER,
    documents: { some: { document: LIVE_DOCUMENT } },
  };
}
