import { z } from 'zod';
import { IsoDateTimeSchema, UuidSchema } from './common.js';
import { SharedFolderRoleSchema } from './enums.js';

// ── Links: documents for someone without an account (§5.6) ──────────────────

/** What the apps offer; the API takes any number of days up to the maximum. */
export const LINK_DAYS_CHOICES = [1, 7, 30, 90] as const;
export const DEFAULT_LINK_DAYS = 7;
export const MAX_LINK_DAYS = 365;
export const MAX_LINK_DOCUMENTS = 50;
export const MAX_LINKS_PER_USER = 100;
export const MIN_LINK_PASSWORD_LENGTH = 6;
export const MAX_LINK_PASSWORD_LENGTH = 128;
/** Wrong passwords in a link's whole life; then it has stopped for good. */
export const MAX_LINK_PASSWORD_ATTEMPTS = 20;

/** Where a link and an invitation lead, on the member portal's host. The secret follows after `#`. */
export const SHARE_LINK_PATH = '/s';
export const INVITATION_PATH = '/app/join';

/** 128 random bits, base64url. It stands after the `#`, which browsers never send. */
export const ShareSecretSchema = z.string().regex(/^[A-Za-z0-9_-]{22}$/u, 'is not complete');

export const LinkPasswordSchema = z
  .string()
  .min(MIN_LINK_PASSWORD_LENGTH)
  .max(MAX_LINK_PASSWORD_LENGTH);

/** `POST /links`. Days instead of a date: a phone's clock may be wrong. */
export const CreateLinkRequestSchema = z.object({
  documentIds: z.array(UuidSchema).min(1).max(MAX_LINK_DOCUMENTS),
  days: z.number().int().min(1).max(MAX_LINK_DAYS),
  password: LinkPasswordSchema.optional(),
});
export type CreateLinkRequest = z.infer<typeof CreateLinkRequestSchema>;

/** A link as its owner sees it. A link that is over or was ended is not listed any more. */
export const ShareLinkSchema = z.object({
  id: UuidSchema,
  /** The complete address, secret included. */
  url: z.string(),
  /** Without those that are in the trash or deleted: the link does not show them either. */
  documents: z.array(z.object({ id: UuidSchema, title: z.string() })),
  hasPassword: z.boolean(),
  /** Too many wrong passwords: nobody can open it any more. */
  stopped: z.boolean(),
  openCount: z.number().int().nonnegative(),
  lastOpenedAt: IsoDateTimeSchema.nullable(),
  expiresAt: IsoDateTimeSchema,
  createdAt: IsoDateTimeSchema,
});
export type ShareLink = z.infer<typeof ShareLinkSchema>;

export const ShareLinkListSchema = z.array(ShareLinkSchema);

/** `POST /internal/web/v1/links/:id/open` — the web app, for a visitor's browser. */
export const OpenLinkRequestSchema = z.object({
  secret: ShareSecretSchema,
  password: z.string().min(1).max(1024).optional(),
});
export type OpenLinkRequest = z.infer<typeof OpenLinkRequestSchema>;

/** The visit's token goes into a cookie of the visitor's browser. */
export const LinkVisitSchema = z.object({ token: z.string(), expiresAt: IsoDateTimeSchema });
export type LinkVisit = z.infer<typeof LinkVisitSchema>;

/** Carries the visit's token on every request that follows (lower-cased by the HTTP layer). */
export const VISIT_HEADER = 'x-scanova-visit';
export const VisitHeadersSchema = z.object({
  [VISIT_HEADER]: z.string().regex(/^[A-Za-z0-9_-]{43}$/u, 'is not a visit token'),
});
export type VisitHeaders = z.infer<typeof VisitHeadersSchema>;

/** A document as people other than its owner see it: never its note, tags, reminder or folder. */
export const VisibleDocumentSchema = z.object({
  id: UuidSchema,
  title: z.string(),
  pageCount: z.number().int().nonnegative(),
  sizeBytes: z.number().int().nonnegative(),
  hasSearchablePdf: z.boolean(),
  hasPreview: z.boolean(),
});
export type VisibleDocument = z.infer<typeof VisibleDocumentSchema>;

/** What a visitor sees of a link. */
export const OpenedLinkSchema = z.object({
  sharedBy: z.string(),
  expiresAt: IsoDateTimeSchema,
  documents: z.array(VisibleDocumentSchema),
});
export type OpenedLink = z.infer<typeof OpenedLinkSchema>;

/** `…/:id/documents/:documentId`, for links and for shared folders. */
export const SharedDocumentParamSchema = z.object({ id: UuidSchema, documentId: UuidSchema });
export type SharedDocumentParam = z.infer<typeof SharedDocumentParamSchema>;

// ── Shared folders: documents several members see (§5.6) ────────────────────

export const MAX_SHARED_FOLDERS_PER_USER = 50;
export const MAX_SHARED_FOLDER_MEMBERS = 50;
export const MAX_SHARED_FOLDER_DOCUMENTS = 500;
export const MAX_OPEN_INVITATIONS = 20;
export const INVITATION_DAYS = 7;
export const MAX_SHARED_FOLDER_NAME_LENGTH = 80;
/** Documents put into a folder with one request. */
export const MAX_DOCUMENTS_PER_ADDITION = 100;

export const SharedFolderNameSchema = z.string().trim().min(1).max(MAX_SHARED_FOLDER_NAME_LENGTH);

/** What the caller is in this folder. */
export const SharedFolderAccessSchema = z.enum(['OWNER', 'CONTRIBUTOR', 'VIEWER']);
export type SharedFolderAccess = z.infer<typeof SharedFolderAccessSchema>;

export const SharedFolderSchema = z.object({
  id: UuidSchema,
  name: z.string(),
  access: SharedFolderAccessSchema,
  ownerName: z.string(),
  /** Everybody in it, the owner included. */
  peopleCount: z.number().int().positive(),
  documentCount: z.number().int().nonnegative(),
  createdAt: IsoDateTimeSchema,
});
export type SharedFolder = z.infer<typeof SharedFolderSchema>;

export const SharedFolderListSchema = z.array(SharedFolderSchema);

export const SharedFolderMemberSchema = z.object({
  /** Names the membership, not the account. */
  id: UuidSchema,
  name: z.string(),
  /** Only the folder's owner sees addresses; null for everyone else. */
  email: z.string().nullable(),
  role: SharedFolderRoleSchema,
  isYou: z.boolean(),
  joinedAt: IsoDateTimeSchema,
});
export type SharedFolderMember = z.infer<typeof SharedFolderMemberSchema>;

export const SharedFolderInvitationSchema = z.object({
  id: UuidSchema,
  role: SharedFolderRoleSchema,
  expiresAt: IsoDateTimeSchema,
  createdAt: IsoDateTimeSchema,
});
export type SharedFolderInvitation = z.infer<typeof SharedFolderInvitationSchema>;

/** `GET /shared-folders/:id/people`. The owner is in `ownerName`, not in `members`. */
export const SharedFolderPeopleSchema = z.object({
  ownerName: z.string(),
  members: z.array(SharedFolderMemberSchema),
  /** Not used yet. Empty for everyone but the owner. */
  invitations: z.array(SharedFolderInvitationSchema),
});
export type SharedFolderPeople = z.infer<typeof SharedFolderPeopleSchema>;

export const SharedFolderNameRequestSchema = z.object({ name: SharedFolderNameSchema });
export type SharedFolderNameRequest = z.infer<typeof SharedFolderNameRequestSchema>;

export const CreateInvitationRequestSchema = z.object({ role: SharedFolderRoleSchema });
export type CreateInvitationRequest = z.infer<typeof CreateInvitationRequestSchema>;

/** The only answer with the address: it is not stored and cannot be shown again. */
export const CreatedInvitationSchema = SharedFolderInvitationSchema.extend({ url: z.string() });
export type CreatedInvitation = z.infer<typeof CreatedInvitationSchema>;

export const InvitationSecretRequestSchema = z.object({ secret: ShareSecretSchema });
export type InvitationSecretRequest = z.infer<typeof InvitationSecretRequestSchema>;

/** What someone sees of an invitation before they accept it. */
export const InvitationPreviewSchema = z.object({
  folderName: z.string(),
  ownerName: z.string(),
  role: SharedFolderRoleSchema,
  /** The caller is in this folder already; accepting changes nothing and does not use it up. */
  alreadyIn: z.boolean(),
  expiresAt: IsoDateTimeSchema,
});
export type InvitationPreview = z.infer<typeof InvitationPreviewSchema>;

export const FolderDocumentSchema = VisibleDocumentSchema.extend({
  /** Whose document it is. */
  sharedBy: z.string(),
  isYours: z.boolean(),
  capturedAt: IsoDateTimeSchema,
  addedAt: IsoDateTimeSchema,
  /** SHA-256 of the PDF: tells a phone or browser that a document has changed. */
  contentSha256: z.string(),
});
export type FolderDocument = z.infer<typeof FolderDocumentSchema>;

export const FolderDocumentListSchema = z.array(FolderDocumentSchema);

export const AddFolderDocumentsRequestSchema = z.object({
  documentIds: z.array(UuidSchema).min(1).max(MAX_DOCUMENTS_PER_ADDITION),
});
export type AddFolderDocumentsRequest = z.infer<typeof AddFolderDocumentsRequestSchema>;

/** `…/:id/members/:memberId` */
export const FolderMemberParamSchema = z.object({ id: UuidSchema, memberId: UuidSchema });
export type FolderMemberParam = z.infer<typeof FolderMemberParamSchema>;

/** `…/:id/invitations/:invitationId` */
export const FolderInvitationParamSchema = z.object({ id: UuidSchema, invitationId: UuidSchema });
export type FolderInvitationParam = z.infer<typeof FolderInvitationParamSchema>;
