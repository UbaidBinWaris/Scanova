import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import {
  AdminCreateUserRequestSchema,
  AdminCreateUserResponseSchema,
  AdminResetPasswordResponseSchema,
  AdminUpdateUserRequestSchema,
  AuditEventListSchema,
  AuditEventQuerySchema,
  CreateRotationRequestSchema,
  KeyStatusSchema,
  RotationRunListSchema,
  RotationRunSchema,
  ServerStatusSchema,
  UserListSchema,
} from '@scanova/contracts/admin';
import {
  AiRuntimeQuerySchema,
  AiRuntimeStatusSchema,
  SetAiRuntimeRequestSchema,
} from '@scanova/contracts/ai-runtime';
import {
  LoginRequestSchema,
  RecoverRequestSchema,
  RecoveredSchema,
  RegisterRequestSchema,
  LogoutRequestSchema,
  RefreshRequestSchema,
  TokensSchema,
  UserSchema,
  WebLoginRequestSchema,
  WebRecoverRequestSchema,
  WebRegisterRequestSchema,
} from '@scanova/contracts/auth';
import { PageQuerySchema, SuccessSchema } from '@scanova/contracts/common';
import {
  CreateDocumentRequestSchema,
  DocumentListSchema,
  DocumentPageSchema,
  DocumentPagesSchema,
  DocumentSchema,
  DocumentTextSchema,
  FileVariantQuerySchema,
  ListDocumentsQuerySchema,
  PrivateDocumentsSchema,
  ReplacePagesRequestSchema,
  UpdateDocumentRequestSchema,
} from '@scanova/contracts/documents';
import { ERROR_DEFINITIONS, type ErrorCode } from '@scanova/contracts/errors';
import {
  ChangePasswordRequestSchema,
  CreateRecoveryCodeRequestSchema,
  DeleteAccountRequestSchema,
  RecoveryCodeSchema,
  SessionListSchema,
  UpdateMeRequestSchema,
} from '@scanova/contracts/me';
import {
  AddFolderDocumentsRequestSchema,
  CreateInvitationRequestSchema,
  CreateLinkRequestSchema,
  CreatedInvitationSchema,
  FolderDocumentListSchema,
  InvitationPreviewSchema,
  InvitationSecretRequestSchema,
  LinkVisitSchema,
  OpenLinkRequestSchema,
  OpenedLinkSchema,
  ShareLinkListSchema,
  ShareLinkSchema,
  SharedFolderListSchema,
  SharedFolderNameRequestSchema,
  SharedFolderPeopleSchema,
  SharedFolderSchema,
  VisitHeadersSchema,
} from '@scanova/contracts/sharing';
import { MAX_PAGE_CHANGES_LENGTH } from '@scanova/contracts/page-changes';
import { HealthSchema, ReadinessSchema, ServerInfoSchema } from '@scanova/contracts/system';
import {
  BackupCodesSchema,
  ChangeTwoStepRequestSchema,
  ConfirmTwoStepRequestSchema,
  StartTwoStepRequestSchema,
  TwoStepSetupSchema,
  TwoStepStatusSchema,
} from '@scanova/contracts/two-step';
import { z } from 'zod';
import { SERVER_VERSION } from './version.js';

type Auth = 'none' | 'user' | 'service' | 'admin';

/** Answers that are the bytes themselves. */
const RAW_RESPONSES = {
  'application/pdf': 'PDF bytes',
  'image/jpeg': 'JPEG bytes',
  'application/zip': 'ZIP bytes, sent while the archive is made (no Content-Length)',
} as const;

interface Operation {
  readonly method: 'get' | 'post' | 'patch' | 'put' | 'delete';
  readonly path: string;
  readonly summary: string;
  readonly tag: string;
  readonly auth: Auth;
  readonly body?: z.ZodType;
  readonly query?: z.ZodType;
  /** Headers the route needs besides the ones for signing in and uploading. */
  readonly headers?: z.ZodType;
  /** Schema of `data` in the envelope. Omitted for the file download. */
  readonly data?: z.ZodType;
  readonly status?: number;
  readonly paginated?: boolean;
  readonly errors: readonly ErrorCode[];
  /** Media type of a raw, streamed request body (uploads). */
  readonly rawBody?: 'application/pdf' | 'image/jpeg';
  /** Media type of a raw, not enveloped success body (downloads). */
  readonly rawResponse?: keyof typeof RAW_RESPONSES;
}

const CLIENT = '/api/v1';

/** The two optional headers of `PUT …/file`, which belong together (`PdfUploadHeadersSchema`). */
const PageChangeHeadersSchema = z.object({
  'X-Base-SHA256': z
    .string()
    .regex(/^[0-9a-fA-F]{64}$/u)
    .describe('SHA-256 of the stored PDF that the new one was made from.')
    .optional(),
  'X-Page-Changes': z
    .string()
    .max(MAX_PAGE_CHANGES_LENGTH)
    .describe(
      'How: the old number of pages, then the old pages in their new order, turned ones with their clockwise degrees, e.g. `6:1-3,6,4@90`. Pages not named are deleted with their originals.',
    )
    .optional(),
});
const ADMIN = '/internal/admin/v1';
const ALWAYS: readonly ErrorCode[] = ['INTERNAL_ERROR', 'SERVICE_UNAVAILABLE'];
const AUTHENTICATED: readonly ErrorCode[] = [
  'UNAUTHENTICATED',
  'SESSION_REVOKED',
  'ACCOUNT_DISABLED',
  'PASSWORD_CHANGE_REQUIRED',
];

/** Every route of the API contract (§7.3, §7.4), described with the same Zod schemas the server validates with. */
export const OPERATIONS: readonly Operation[] = [
  {
    method: 'get',
    path: `${CLIENT}/health`,
    tag: 'system',
    auth: 'none',
    summary: 'Liveness',
    data: HealthSchema,
    errors: [],
  },
  {
    method: 'get',
    path: `${CLIENT}/health/ready`,
    tag: 'system',
    auth: 'none',
    summary: 'Readiness of database, storage and vault',
    data: ReadinessSchema,
    errors: [],
  },
  {
    method: 'get',
    path: `${CLIENT}/server-info`,
    tag: 'system',
    auth: 'none',
    summary: 'Server name, API version and features',
    data: ServerInfoSchema,
    errors: [],
  },
  {
    method: 'post',
    path: `${CLIENT}/auth/login`,
    tag: 'auth',
    auth: 'none',
    summary: 'Sign in on the phone',
    body: LoginRequestSchema,
    data: TokensSchema,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS', 'ACCOUNT_DISABLED', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: `${CLIENT}/auth/register`,
    tag: 'auth',
    auth: 'none',
    summary: 'Create an account from the phone (open sign-up, when enabled)',
    body: RegisterRequestSchema,
    data: TokensSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'ID_CONFLICT', 'FORBIDDEN', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: `${CLIENT}/auth/recover`,
    tag: 'auth',
    auth: 'none',
    summary: 'Forgotten password: set a new one with the recovery code (single use) and sign in',
    body: RecoverRequestSchema,
    data: RecoveredSchema,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS', 'ACCOUNT_DISABLED', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: `${CLIENT}/auth/refresh`,
    tag: 'auth',
    auth: 'none',
    summary: 'Exchange a refresh token (single use)',
    body: RefreshRequestSchema,
    data: TokensSchema,
    errors: ['VALIDATION_FAILED', 'INVALID_REFRESH_TOKEN', 'SESSION_REVOKED', 'ACCOUNT_DISABLED'],
  },
  {
    method: 'post',
    path: `${CLIENT}/auth/logout`,
    tag: 'auth',
    auth: 'none',
    summary: 'Sign out (idempotent)',
    body: LogoutRequestSchema,
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED'],
  },
  {
    method: 'get',
    path: `${CLIENT}/me`,
    tag: 'me',
    auth: 'user',
    summary: 'Own account (also with a temporary password)',
    data: UserSchema,
    errors: [],
  },
  {
    method: 'patch',
    path: `${CLIENT}/me`,
    tag: 'me',
    auth: 'user',
    summary: 'Change own name',
    body: UpdateMeRequestSchema,
    data: UserSchema,
    errors: ['VALIDATION_FAILED'],
  },
  {
    method: 'post',
    path: `${CLIENT}/me/password`,
    tag: 'me',
    auth: 'user',
    summary: 'Change password; other sessions are revoked',
    body: ChangePasswordRequestSchema,
    data: TokensSchema,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS'],
  },
  {
    method: 'post',
    path: `${CLIENT}/me/recovery-code`,
    tag: 'me',
    auth: 'user',
    summary: 'Make a recovery code (shown once); the one before stops working. Members only',
    body: CreateRecoveryCodeRequestSchema,
    data: RecoveryCodeSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS', 'FORBIDDEN', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: `${CLIENT}/me/delete`,
    tag: 'me',
    auth: 'user',
    summary: 'Delete the own account and everything in it, for good. Members only',
    body: DeleteAccountRequestSchema,
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS', 'FORBIDDEN', 'RATE_LIMITED'],
  },
  {
    method: 'get',
    path: `${CLIENT}/me/export`,
    tag: 'me',
    auth: 'user',
    summary:
      'The whole library as one ZIP: PDFs in their folders and a list as CSV (not enveloped)',
    rawResponse: 'application/zip',
    errors: ['RATE_LIMITED'],
  },
  {
    method: 'get',
    path: `${CLIENT}/ai/runtime`,
    tag: 'ai',
    auth: 'user',
    summary: 'Status of a server AI switch: ?group=text (default) or image (owners only)',
    query: AiRuntimeQuerySchema,
    data: AiRuntimeStatusSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN'],
  },
  {
    method: 'put',
    path: `${CLIENT}/ai/runtime`,
    tag: 'ai',
    auth: 'user',
    summary: "Load or unload a switch's models (?group=, owners only); answers at once",
    query: AiRuntimeQuerySchema,
    body: SetAiRuntimeRequestSchema,
    data: AiRuntimeStatusSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_ENOUGH_MEMORY'],
  },
  {
    method: 'post',
    path: `${CLIENT}/ai/runtime/heartbeat`,
    tag: 'ai',
    auth: 'user',
    summary: "An open app checks in: keeps a switch's models loaded for another 15 minutes",
    query: AiRuntimeQuerySchema,
    data: AiRuntimeStatusSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN'],
  },
  {
    method: 'post',
    path: `${CLIENT}/ai/images/enhance`,
    tag: 'ai',
    auth: 'user',
    summary:
      'Clean one flattened page with the page clean-up model (JPEG in, JPEG out, not enveloped; owners only, while it is on)',
    rawBody: 'image/jpeg',
    rawResponse: 'image/jpeg',
    errors: [
      'VALIDATION_FAILED',
      'FORBIDDEN',
      'AI_NOT_READY',
      'FILE_TOO_LARGE',
      'UNSUPPORTED_MEDIA_TYPE',
      'RATE_LIMITED',
      'SERVICE_UNAVAILABLE',
    ],
  },
  {
    method: 'get',
    path: `${CLIENT}/me/sessions`,
    tag: 'me',
    auth: 'user',
    summary: 'Own sessions',
    data: SessionListSchema,
    errors: [],
  },
  {
    method: 'delete',
    path: `${CLIENT}/me/sessions/{id}`,
    tag: 'me',
    auth: 'user',
    summary: 'Revoke one of the own sessions',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents`,
    tag: 'documents',
    auth: 'user',
    summary: 'List, search and sync documents',
    query: ListDocumentsQuerySchema,
    data: DocumentListSchema,
    paginated: true,
    errors: ['VALIDATION_FAILED'],
  },
  {
    method: 'post',
    path: `${CLIENT}/documents`,
    tag: 'documents',
    auth: 'user',
    summary: 'Create a document (201; 200 if this user already created the id)',
    body: CreateDocumentRequestSchema,
    data: DocumentSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'ID_CONFLICT'],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents/private`,
    tag: 'documents',
    auth: 'user',
    summary: 'How many documents are in the private folder (all a browser learns about them)',
    data: PrivateDocumentsSchema,
    errors: [],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents/{id}`,
    tag: 'documents',
    auth: 'user',
    summary: 'One document',
    data: DocumentSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'patch',
    path: `${CLIENT}/documents/{id}`,
    tag: 'documents',
    auth: 'user',
    summary: 'Change title or tags',
    body: UpdateDocumentRequestSchema,
    data: DocumentSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'delete',
    path: `${CLIENT}/documents/{id}`,
    tag: 'documents',
    auth: 'user',
    summary: 'Soft delete',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'put',
    path: `${CLIENT}/documents/{id}/file`,
    tag: 'documents',
    auth: 'user',
    summary:
      'Upload the PDF (streamed; headers Content-Length and X-Content-SHA256). With X-Base-SHA256 and X-Page-Changes it is the stored PDF with its pages rearranged, and the page list follows',
    headers: PageChangeHeadersSchema,
    rawBody: 'application/pdf',
    data: DocumentSchema,
    errors: [
      'VALIDATION_FAILED',
      'NOT_FOUND',
      'DOCUMENT_CHANGED',
      'FILE_TOO_LARGE',
      'QUOTA_EXCEEDED',
      'UNSUPPORTED_MEDIA_TYPE',
      'CHECKSUM_MISMATCH',
      'RATE_LIMITED',
    ],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents/{id}/file`,
    tag: 'documents',
    auth: 'user',
    summary: 'Download the PDF (not enveloped)',
    query: FileVariantQuerySchema,
    rawResponse: 'application/pdf',
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents/{id}/preview`,
    tag: 'documents',
    auth: 'user',
    summary: 'A small JPEG of the first page (not enveloped); NOT_FOUND while there is none',
    rawResponse: 'image/jpeg',
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents/{id}/text`,
    tag: 'documents',
    auth: 'user',
    summary: 'OCR text',
    data: DocumentTextSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents/{id}/pages`,
    tag: 'documents',
    auth: 'user',
    summary: 'Page list: order, size, edit recipe and original of each page',
    data: DocumentPagesSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'put',
    path: `${CLIENT}/documents/{id}/pages`,
    tag: 'documents',
    auth: 'user',
    summary: 'Replace the page list (pages left out are deleted with their originals; idempotent)',
    body: ReplacePagesRequestSchema,
    data: DocumentPagesSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND', 'FILE_TOO_LARGE'],
  },
  {
    method: 'put',
    path: `${CLIENT}/documents/{id}/pages/{pageId}/original`,
    tag: 'documents',
    auth: 'user',
    summary:
      "Upload a page's original photo (streamed JPEG; headers Content-Length and X-Content-SHA256)",
    rawBody: 'image/jpeg',
    data: DocumentPageSchema,
    errors: [
      'VALIDATION_FAILED',
      'NOT_FOUND',
      'FILE_TOO_LARGE',
      'QUOTA_EXCEEDED',
      'UNSUPPORTED_MEDIA_TYPE',
      'CHECKSUM_MISMATCH',
      'RATE_LIMITED',
    ],
  },
  {
    method: 'get',
    path: `${CLIENT}/documents/{id}/pages/{pageId}/original`,
    tag: 'documents',
    auth: 'user',
    summary: "Download a page's original photo (not enveloped)",
    rawResponse: 'image/jpeg',
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/links`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Own links that are not over, newest first. Members only',
    data: ShareLinkListSchema,
    errors: ['FORBIDDEN'],
  },
  {
    method: 'post',
    path: `${CLIENT}/links`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Make a link that shows some of the own documents to whoever has it',
    body: CreateLinkRequestSchema,
    data: ShareLinkSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND', 'LIMIT_REACHED', 'RATE_LIMITED'],
  },
  {
    method: 'delete',
    path: `${CLIENT}/links/{id}`,
    tag: 'sharing',
    auth: 'user',
    summary: 'End a link at once',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/shared-folders`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Shared folders the caller owns or is in',
    data: SharedFolderListSchema,
    errors: ['FORBIDDEN'],
  },
  {
    method: 'post',
    path: `${CLIENT}/shared-folders`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Create a shared folder',
    body: SharedFolderNameRequestSchema,
    data: SharedFolderSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'LIMIT_REACHED'],
  },
  {
    method: 'get',
    path: `${CLIENT}/shared-folders/{id}`,
    tag: 'sharing',
    auth: 'user',
    summary: 'One shared folder',
    data: SharedFolderSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'patch',
    path: `${CLIENT}/shared-folders/{id}`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Rename it (its owner)',
    body: SharedFolderNameRequestSchema,
    data: SharedFolderSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'delete',
    path: `${CLIENT}/shared-folders/{id}`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Delete it (its owner); every document stays with its owner',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/shared-folders/{id}/people`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Who is in it; addresses and open invitations for its owner only',
    data: SharedFolderPeopleSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${CLIENT}/shared-folders/{id}/leave`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Leave it, with the own documents',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'delete',
    path: `${CLIENT}/shared-folders/{id}/members/{memberId}`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Remove someone, with their documents (its owner)',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${CLIENT}/shared-folders/{id}/invitations`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Invite one person (its owner); the address is shown once',
    body: CreateInvitationRequestSchema,
    data: CreatedInvitationSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND', 'LIMIT_REACHED'],
  },
  {
    method: 'delete',
    path: `${CLIENT}/shared-folders/{id}/invitations/{invitationId}`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Withdraw an invitation (its owner)',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/shared-folders/{id}/documents`,
    tag: 'sharing',
    auth: 'user',
    summary: 'The documents in it, added last first',
    data: FolderDocumentListSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${CLIENT}/shared-folders/{id}/documents`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Put own documents in (its owner, and members who may add; idempotent)',
    body: AddFolderDocumentsRequestSchema,
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND', 'LIMIT_REACHED'],
  },
  {
    method: 'delete',
    path: `${CLIENT}/shared-folders/{id}/documents/{documentId}`,
    tag: 'sharing',
    auth: 'user',
    summary: "Take a document out (the document's owner or the folder's)",
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/shared-folders/{id}/documents/{documentId}/file`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Download the PDF (not enveloped)',
    query: FileVariantQuerySchema,
    rawResponse: 'application/pdf',
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${CLIENT}/shared-folders/{id}/documents/{documentId}/preview`,
    tag: 'sharing',
    auth: 'user',
    summary: 'A small JPEG of the first page (not enveloped)',
    rawResponse: 'image/jpeg',
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${CLIENT}/invitations/{id}/look`,
    tag: 'sharing',
    auth: 'user',
    summary: 'What an invitation is for; does not use it up',
    body: InvitationSecretRequestSchema,
    data: InvitationPreviewSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${CLIENT}/invitations/{id}/accept`,
    tag: 'sharing',
    auth: 'user',
    summary: 'Join the folder; uses the invitation up',
    body: InvitationSecretRequestSchema,
    data: SharedFolderSchema,
    errors: ['VALIDATION_FAILED', 'FORBIDDEN', 'NOT_FOUND', 'LIMIT_REACHED'],
  },
  {
    method: 'post',
    path: '/internal/web/v1/auth/login',
    tag: 'internal-web',
    auth: 'service',
    summary: 'Web sign-in for members and admins (cli = web); with two-step sign-in in two calls',
    body: WebLoginRequestSchema,
    data: TokensSchema,
    errors: [
      'VALIDATION_FAILED',
      'UNAUTHENTICATED',
      'INVALID_CREDENTIALS',
      'ACCOUNT_DISABLED',
      'TWO_STEP_REQUIRED',
      'TWO_STEP_WRONG',
      'RATE_LIMITED',
    ],
  },
  {
    method: 'post',
    path: '/internal/web/v1/auth/register',
    tag: 'internal-web',
    auth: 'service',
    summary: 'Create an account in the browser (open sign-up, when enabled)',
    body: WebRegisterRequestSchema,
    data: TokensSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'ID_CONFLICT', 'FORBIDDEN', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: '/internal/web/v1/auth/recover',
    tag: 'internal-web',
    auth: 'service',
    summary: 'Forgotten password on the web: set a new one with the recovery code (cli = web)',
    body: WebRecoverRequestSchema,
    data: RecoveredSchema,
    errors: [
      'VALIDATION_FAILED',
      'UNAUTHENTICATED',
      'INVALID_CREDENTIALS',
      'ACCOUNT_DISABLED',
      'RATE_LIMITED',
    ],
  },
  {
    method: 'post',
    path: '/internal/web/v1/links/{id}/open',
    tag: 'internal-web',
    auth: 'service',
    summary: "Open a link for a visitor's browser: its secret, and password if any, for a visit",
    body: OpenLinkRequestSchema,
    data: LinkVisitSchema,
    errors: [
      'VALIDATION_FAILED',
      'UNAUTHENTICATED',
      'LINK_PASSWORD_REQUIRED',
      'LINK_PASSWORD_WRONG',
      'NOT_FOUND',
      'RATE_LIMITED',
    ],
  },
  {
    method: 'get',
    path: '/internal/web/v1/links/{id}',
    tag: 'internal-web',
    auth: 'service',
    summary: 'What an opened link shows',
    headers: VisitHeadersSchema,
    data: OpenedLinkSchema,
    errors: ['VALIDATION_FAILED', 'UNAUTHENTICATED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: '/internal/web/v1/links/{id}/documents/{documentId}/file',
    tag: 'internal-web',
    auth: 'service',
    summary: 'Download a PDF through an opened link (not enveloped)',
    query: FileVariantQuerySchema,
    headers: VisitHeadersSchema,
    rawResponse: 'application/pdf',
    errors: ['VALIDATION_FAILED', 'UNAUTHENTICATED', 'NOT_FOUND', 'RATE_LIMITED'],
  },
  {
    method: 'get',
    path: '/internal/web/v1/links/{id}/documents/{documentId}/preview',
    tag: 'internal-web',
    auth: 'service',
    summary: 'A small JPEG of a first page through an opened link (not enveloped)',
    headers: VisitHeadersSchema,
    rawResponse: 'image/jpeg',
    errors: ['VALIDATION_FAILED', 'UNAUTHENTICATED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${ADMIN}/users`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'List users',
    query: PageQuerySchema,
    data: UserListSchema,
    paginated: true,
    errors: ['VALIDATION_FAILED'],
  },
  {
    method: 'post',
    path: `${ADMIN}/users`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Create a user with a temporary password (shown once)',
    body: AdminCreateUserRequestSchema,
    data: AdminCreateUserResponseSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'ID_CONFLICT'],
  },
  {
    method: 'patch',
    path: `${ADMIN}/users/{id}`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Change name, status or user type',
    body: AdminUpdateUserRequestSchema,
    data: UserSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${ADMIN}/users/{id}/reset-password`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Temporary password; revokes sessions and rotates the user key',
    data: AdminResetPasswordResponseSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${ADMIN}/users/{id}/reset-two-step`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: "Turn another administrator's two-step sign-in off",
    data: UserSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'post',
    path: `${ADMIN}/users/{id}/revoke-sessions`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Revoke every session of a user',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'delete',
    path: `${ADMIN}/users/{id}`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Crypto-shred and purge a user',
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${ADMIN}/two-step`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Own two-step sign-in: since when, and how many backup codes are left',
    data: TwoStepStatusSchema,
    errors: [],
  },
  {
    method: 'post',
    path: `${ADMIN}/two-step/start`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'A key for the authenticator app (shown once); not on until it is confirmed',
    body: StartTwoStepRequestSchema,
    data: TwoStepSetupSchema,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: `${ADMIN}/two-step/confirm`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Turn it on with a first code; answers with the backup codes (shown once)',
    body: ConfirmTwoStepRequestSchema,
    data: BackupCodesSchema,
    errors: ['VALIDATION_FAILED', 'TWO_STEP_WRONG', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: `${ADMIN}/two-step/backup-codes`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'New backup codes (shown once); the ones before stop working',
    body: ChangeTwoStepRequestSchema,
    data: BackupCodesSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS', 'TWO_STEP_WRONG', 'RATE_LIMITED'],
  },
  {
    method: 'post',
    path: `${ADMIN}/two-step/turn-off`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Turn it off, with the password and a code',
    body: ChangeTwoStepRequestSchema,
    data: SuccessSchema,
    errors: ['VALIDATION_FAILED', 'INVALID_CREDENTIALS', 'TWO_STEP_WRONG', 'RATE_LIMITED'],
  },
  {
    method: 'get',
    path: `${ADMIN}/keys`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Key versions, ages and rows pending re-wrap',
    data: KeyStatusSchema,
    errors: [],
  },
  {
    method: 'post',
    path: `${ADMIN}/keys/rotations`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Request a key rotation',
    body: CreateRotationRequestSchema,
    data: RotationRunSchema,
    status: 201,
    errors: ['VALIDATION_FAILED', 'NOT_FOUND'],
  },
  {
    method: 'get',
    path: `${ADMIN}/keys/rotations`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Rotation history and progress',
    query: PageQuerySchema,
    data: RotationRunListSchema,
    paginated: true,
    errors: ['VALIDATION_FAILED'],
  },
  {
    method: 'get',
    path: `${ADMIN}/server`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'When the last backup and the last second copy worked, and the free disk space',
    data: ServerStatusSchema,
    errors: [],
  },
  {
    method: 'get',
    path: `${ADMIN}/audit-events`,
    tag: 'internal-admin',
    auth: 'admin',
    summary: 'Audit log (newest first; filter by action and/or actor)',
    query: AuditEventQuerySchema,
    data: AuditEventListSchema,
    paginated: true,
    errors: ['VALIDATION_FAILED'],
  },
];

type Json = Record<string, unknown>;

function jsonSchema(schema: z.ZodType): Json {
  // The request side of each schema: what goes over the wire, before server-side normalisation.
  const { $schema: _dialect, ...rest } = z.toJSONSchema(schema, {
    io: 'input',
    unrepresentable: 'any',
  }) as Json;
  return rest;
}

function envelope(data: Json, paginated: boolean): Json {
  return {
    type: 'object',
    required: ['data', 'error', 'meta'],
    properties: {
      data,
      error: { type: 'null' },
      meta: {
        type: 'object',
        required: ['nextCursor'],
        properties: {
          nextCursor: paginated ? { type: ['string', 'null'] } : { type: 'null' },
        },
      },
    },
  };
}

function errorResponses(codes: readonly ErrorCode[]): Json {
  const byStatus = new Map<number, ErrorCode[]>();
  for (const code of codes) {
    const status = ERROR_DEFINITIONS[code].status;
    byStatus.set(status, [...(byStatus.get(status) ?? []), code]);
  }
  const responses: Json = {};
  for (const [status, statusCodes] of [...byStatus].sort(([a], [b]) => a - b)) {
    responses[String(status)] = {
      description: statusCodes.join(' | '),
      content: {
        'application/json': {
          schema: {
            allOf: [
              { $ref: '#/components/schemas/ErrorEnvelope' },
              { properties: { error: { properties: { code: { enum: statusCodes } } } } },
            ],
          },
        },
      },
    };
  }
  return responses;
}

function parametersOf(operation: Operation): Json[] {
  const parameters: Json[] = [];
  for (const match of operation.path.matchAll(/\{(\w+)\}/gu)) {
    parameters.push({
      name: match[1],
      in: 'path',
      required: true,
      schema: { type: 'string', format: 'uuid' },
    });
  }
  for (const [place, source] of [
    ['query', operation.query],
    ['header', operation.headers],
  ] as const) {
    if (source === undefined) {
      continue;
    }
    const schema = jsonSchema(source) as {
      properties?: Record<string, Json>;
      required?: string[];
    };
    for (const [name, property] of Object.entries(schema.properties ?? {})) {
      parameters.push({
        name,
        in: place,
        required: schema.required?.includes(name) ?? false,
        schema: property,
      });
    }
  }
  if (operation.rawBody !== undefined) {
    parameters.push({
      name: 'X-Content-SHA256',
      in: 'header',
      required: true,
      description: 'SHA-256 of the body, 64 hex characters.',
      schema: { type: 'string', pattern: '^[0-9a-fA-F]{64}$' },
    });
  }
  return parameters;
}

/** Builds the OpenAPI 3.1 document for the API. Pure: the same input always gives the same document. */
export function buildOpenApiDocument(): Json {
  const paths: Record<string, Json> = {};
  for (const operation of OPERATIONS) {
    const errors = [
      ...operation.errors,
      ...(operation.auth === 'user' || operation.auth === 'admin' ? AUTHENTICATED : []),
      ...(operation.auth === 'admin' ? (['FORBIDDEN'] as const) : []),
      ...(operation.path === `${CLIENT}/health` ? [] : ALWAYS),
    ];
    const success: Json =
      operation.rawResponse !== undefined
        ? {
            description: RAW_RESPONSES[operation.rawResponse],
            content: {
              [operation.rawResponse]: { schema: { type: 'string', format: 'binary' } },
            },
          }
        : {
            description: 'Success',
            content: {
              'application/json': {
                schema: envelope(
                  operation.data === undefined ? {} : jsonSchema(operation.data),
                  operation.paginated === true,
                ),
              },
            },
          };
    const requestBody: Json | undefined =
      operation.rawBody !== undefined
        ? {
            required: true,
            content: { [operation.rawBody]: { schema: { type: 'string', format: 'binary' } } },
          }
        : operation.body === undefined
          ? undefined
          : {
              required: true,
              content: { 'application/json': { schema: jsonSchema(operation.body) } },
            };
    const security: Json[] =
      operation.auth === 'none'
        ? []
        : operation.auth === 'user'
          ? [{ accessToken: [] }]
          : operation.auth === 'service'
            ? [{ serviceToken: [] }]
            : [{ accessToken: [], serviceToken: [] }];
    const parameters = parametersOf(operation);
    paths[operation.path] = {
      ...paths[operation.path],
      [operation.method]: {
        operationId: `${operation.method}${operation.path.replace(/[^A-Za-z0-9]+/gu, '_')}`.replace(
          /_$/u,
          '',
        ),
        summary: operation.summary,
        tags: [operation.tag],
        security,
        ...(parameters.length === 0 ? {} : { parameters }),
        ...(requestBody === undefined ? {} : { requestBody }),
        responses: {
          [String(operation.status ?? 200)]: success,
          ...errorResponses([...new Set(errors)]),
        },
      },
    };
  }
  return {
    openapi: '3.1.0',
    info: {
      title: 'Scanova API',
      version: SERVER_VERSION,
      description:
        'Generated from the Zod schemas in @scanova/contracts. Every JSON answer is the envelope ' +
        '{ data, error, meta }. Timestamps are UTC in the form YYYY-MM-DDTHH:mm:ss.sssZ. ' +
        '/internal/* is reachable from the web app only and is never proxied by the edge.',
    },
    servers: [{ url: '/', description: 'The API origin (behind the edge proxy for /api/v1)' }],
    tags: [
      { name: 'system' },
      { name: 'auth' },
      { name: 'me' },
      { name: 'documents' },
      { name: 'ai', description: 'The server AI switch. Owners only (operator CLI owner:grant).' },
      { name: 'internal-web', description: 'Requires X-Scanova-Service-Token.' },
      {
        name: 'internal-admin',
        description: 'Requires the service token and an access token with typ=ADMIN, cli=web.',
      },
    ],
    paths,
    components: {
      securitySchemes: {
        accessToken: { type: 'http', scheme: 'bearer', bearerFormat: 'JWT (EdDSA)' },
        serviceToken: { type: 'apiKey', in: 'header', name: 'X-Scanova-Service-Token' },
      },
      schemas: {
        ErrorEnvelope: {
          type: 'object',
          required: ['data', 'error'],
          properties: {
            data: { type: 'null' },
            error: {
              type: 'object',
              required: ['code', 'message'],
              properties: {
                code: { type: 'string', enum: Object.keys(ERROR_DEFINITIONS) },
                message: { type: 'string' },
                details: {},
              },
            },
            meta: { type: 'object', properties: { nextCursor: { type: 'null' } } },
          },
        },
      },
    },
  };
}

/** `node dist/openapi.js <output file>` writes the document; without an argument it prints it. */
function main(): void {
  const document = `${JSON.stringify(buildOpenApiDocument(), null, 2)}\n`;
  const target = process.argv[2];
  if (target === undefined) {
    process.stdout.write(document);
    return;
  }
  const path = resolve(target);
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, document);
  process.stdout.write(`Wrote ${path}\n`);
}

if (process.argv[1] !== undefined && import.meta.filename === resolve(process.argv[1])) {
  main();
}
