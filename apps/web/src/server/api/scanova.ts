import {
  AdminCreateUserResponseSchema,
  AdminResetPasswordResponseSchema,
  AuditEventListSchema,
  KeyStatusSchema,
  RotationRunListSchema,
  RotationRunSchema,
  ServerStatusSchema,
  UserListSchema,
  type AdminCreateUserRequest,
  type AdminCreateUserResponse,
  type AdminResetPasswordResponse,
  type AdminUpdateUserRequest,
  type AuditEvent,
  type CreateRotationRequest,
  type KeyStatus,
  type RotationRun,
  type ServerStatus,
} from '@scanova/contracts/admin';
import {
  RecoveredSchema,
  TokensSchema,
  UserSchema,
  type Recovered,
  type Tokens,
  type User,
  type WebLoginRequest,
  type WebRecoverRequest,
  type WebRegisterRequest,
} from '@scanova/contracts/auth';
import { SuccessSchema, type Success } from '@scanova/contracts/common';
import {
  DocumentListSchema,
  DocumentPagesSchema,
  DocumentSchema,
  DocumentTextSchema,
  PrivateDocumentsSchema,
  type CreateDocumentRequest,
  type Document,
  type DocumentPages,
  type DocumentText,
  type PrivateDocuments,
  type UpdateDocumentRequest,
} from '@scanova/contracts/documents';
import {
  RecoveryCodeSchema,
  SessionListSchema,
  type RecoveryCode,
  type Session,
} from '@scanova/contracts/me';
import {
  CreatedInvitationSchema,
  FolderDocumentListSchema,
  InvitationPreviewSchema,
  LinkVisitSchema,
  OpenedLinkSchema,
  SharedFolderListSchema,
  SharedFolderPeopleSchema,
  SharedFolderSchema,
  ShareLinkListSchema,
  ShareLinkSchema,
  type CreatedInvitation,
  type CreateInvitationRequest,
  type CreateLinkRequest,
  type FolderDocument,
  type InvitationPreview,
  type LinkVisit,
  type OpenedLink,
  type OpenLinkRequest,
  type SharedFolder,
  type SharedFolderPeople,
  type ShareLink,
} from '@scanova/contracts/sharing';
import { ServerInfoSchema, type ServerInfo } from '@scanova/contracts/system';
import {
  BackupCodesSchema,
  TwoStepSetupSchema,
  TwoStepStatusSchema,
  type BackupCodes,
  type ChangeTwoStepRequest,
  type TwoStepSetup,
  type TwoStepStatus,
} from '@scanova/contracts/two-step';
import type { ApiClient, ApiFailure, ApiResult, CallContext, FileUpload } from './client';

const CLIENT = '/api/v1';
const WEB = '/internal/web/v1';
const ADMIN = '/internal/admin/v1';

export interface PageOptions {
  readonly limit?: number;
  readonly cursor?: string | undefined;
}

export interface AuditFilter extends PageOptions {
  readonly action?: string | undefined;
  readonly actorId?: string | undefined;
}

/** Every API operation the web app uses, typed by the contract schemas (§7). */
// The return type is the object below; spelling it out would repeat every signature.
// eslint-disable-next-line @typescript-eslint/explicit-function-return-type, @typescript-eslint/explicit-module-boundary-types
export function scanovaApi(client: ApiClient) {
  return {
    /** What this server offers, e.g. whether sign-up is open. Needs no session. */
    serverInfo(context: CallContext): Promise<ApiResult<ServerInfo>> {
      return client.request(context, {
        path: `${CLIENT}/server-info`,
        schema: ServerInfoSchema,
      });
    },

    auth: {
      /** `cli: "web"` tokens; only the web app can call this (service token). */
      webLogin(context: CallContext, body: WebLoginRequest): Promise<ApiResult<Tokens>> {
        return client.request(context, {
          method: 'POST',
          path: `${WEB}/auth/login`,
          body,
          schema: TokensSchema,
        });
      },
      /** Open sign-up; FORBIDDEN while it is closed. Only the web app can call this route. */
      webRegister(context: CallContext, body: WebRegisterRequest): Promise<ApiResult<Tokens>> {
        return client.request(context, {
          method: 'POST',
          path: `${WEB}/auth/register`,
          body,
          schema: TokensSchema,
        });
      },
      /** Sets a new password with a recovery code; only the web app can call this route. */
      webRecover(context: CallContext, body: WebRecoverRequest): Promise<ApiResult<Recovered>> {
        return client.request(context, {
          method: 'POST',
          path: `${WEB}/auth/recover`,
          body,
          schema: RecoveredSchema,
        });
      },
      refresh(context: CallContext, refreshToken: string): Promise<ApiResult<Tokens>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/auth/refresh`,
          body: { refreshToken },
          schema: TokensSchema,
        });
      },
      logout(context: CallContext, refreshToken: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/auth/logout`,
          body: { refreshToken },
          schema: SuccessSchema,
        });
      },
    },

    me: {
      get(context: CallContext): Promise<ApiResult<User>> {
        return client.request(context, { path: `${CLIENT}/me`, schema: UserSchema });
      },
      updateName(context: CallContext, name: string): Promise<ApiResult<User>> {
        return client.request(context, {
          method: 'PATCH',
          path: `${CLIENT}/me`,
          body: { name },
          schema: UserSchema,
        });
      },
      changePassword(
        context: CallContext,
        body: { currentPassword: string; newPassword: string },
      ): Promise<ApiResult<Tokens>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/me/password`,
          body,
          schema: TokensSchema,
        });
      },
      /** A new recovery code, sent only here; the one before stops working. */
      createRecoveryCode(
        context: CallContext,
        currentPassword: string,
      ): Promise<ApiResult<RecoveryCode>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/me/recovery-code`,
          body: { currentPassword },
          schema: RecoveryCodeSchema,
        });
      },
      sessions(context: CallContext): Promise<ApiResult<Session[]>> {
        return client.request(context, {
          path: `${CLIENT}/me/sessions`,
          schema: SessionListSchema,
        });
      },
      revokeSession(context: CallContext, sessionId: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${CLIENT}/me/sessions/${sessionId}`,
          schema: SuccessSchema,
        });
      },
      /** Every document as one ZIP, made while it is sent. How long that takes is not limited. */
      export(context: CallContext, signal?: AbortSignal): Promise<Response | ApiFailure> {
        return client.stream(context, `${CLIENT}/me/export`, {
          ...(signal === undefined ? {} : { signal }),
        });
      },
      /** Deletes the account and everything in it. There is no way back. */
      deleteAccount(context: CallContext, currentPassword: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/me/delete`,
          body: { currentPassword },
          schema: SuccessSchema,
        });
      },
    },

    documents: {
      list(
        context: CallContext,
        options: PageOptions & { q?: string | undefined; trashed?: boolean | undefined },
      ): Promise<ApiResult<Document[]>> {
        return client.request(context, {
          path: `${CLIENT}/documents`,
          query: {
            limit: options.limit,
            cursor: options.cursor,
            q: options.q,
            trashed: options.trashed === true ? 'true' : undefined,
          },
          schema: DocumentListSchema,
        });
      },
      get(context: CallContext, id: string): Promise<ApiResult<Document>> {
        return client.request(context, {
          path: `${CLIENT}/documents/${id}`,
          schema: DocumentSchema,
        });
      },
      /** Documents only the app shows. A browser learns how many there are, and nothing else. */
      countPrivate(context: CallContext): Promise<ApiResult<PrivateDocuments>> {
        return client.request(context, {
          path: `${CLIENT}/documents/private`,
          schema: PrivateDocumentsSchema,
        });
      },
      /** Announces a document; it shows up in lists once its file has arrived. */
      create(context: CallContext, body: CreateDocumentRequest): Promise<ApiResult<Document>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/documents`,
          body,
          schema: DocumentSchema,
        });
      },
      upload(context: CallContext, id: string, file: FileUpload): Promise<ApiResult<Document>> {
        return client.upload(context, `${CLIENT}/documents/${id}/file`, file, DocumentSchema);
      },
      update(
        context: CallContext,
        id: string,
        body: UpdateDocumentRequest,
      ): Promise<ApiResult<Document>> {
        return client.request(context, {
          method: 'PATCH',
          path: `${CLIENT}/documents/${id}`,
          body,
          schema: DocumentSchema,
        });
      },
      remove(context: CallContext, id: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${CLIENT}/documents/${id}`,
          schema: SuccessSchema,
        });
      },
      text(context: CallContext, id: string): Promise<ApiResult<DocumentText>> {
        return client.request(context, {
          path: `${CLIENT}/documents/${id}/text`,
          schema: DocumentTextSchema,
        });
      },
      pages(context: CallContext, id: string): Promise<ApiResult<DocumentPages>> {
        return client.request(context, {
          path: `${CLIENT}/documents/${id}/pages`,
          schema: DocumentPagesSchema,
        });
      },
      file(
        context: CallContext,
        id: string,
        variant: 'original' | 'searchable',
        signal?: AbortSignal,
      ): Promise<Response | ApiFailure> {
        return client.stream(context, `${CLIENT}/documents/${id}/file`, {
          query: { variant },
          ...(signal === undefined ? {} : { signal }),
        });
      },
      /** The small picture of the first page; NOT_FOUND while there is none. */
      preview(
        context: CallContext,
        id: string,
        signal?: AbortSignal,
      ): Promise<Response | ApiFailure> {
        return client.stream(context, `${CLIENT}/documents/${id}/preview`, {
          ...(signal === undefined ? {} : { signal }),
        });
      },
      pageOriginal(
        context: CallContext,
        id: string,
        pageId: string,
        signal?: AbortSignal,
      ): Promise<Response | ApiFailure> {
        return client.stream(context, `${CLIENT}/documents/${id}/pages/${pageId}/original`, {
          ...(signal === undefined ? {} : { signal }),
        });
      },
    },

    links: {
      /** The caller's links that still work, or have stopped because of wrong passwords. */
      list(context: CallContext): Promise<ApiResult<ShareLink[]>> {
        return client.request(context, { path: `${CLIENT}/links`, schema: ShareLinkListSchema });
      },
      create(context: CallContext, body: CreateLinkRequest): Promise<ApiResult<ShareLink>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/links`,
          body,
          schema: ShareLinkSchema,
        });
      },
      end(context: CallContext, id: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${CLIENT}/links/${id}`,
          schema: SuccessSchema,
        });
      },
    },

    /** A link from the other side: for a visitor without an account. Only the web app can call these. */
    visits: {
      open(context: CallContext, id: string, body: OpenLinkRequest): Promise<ApiResult<LinkVisit>> {
        return client.request(context, {
          method: 'POST',
          path: `${WEB}/links/${id}/open`,
          body,
          schema: LinkVisitSchema,
        });
      },
      /** `context` carries the visit's token, here and below. */
      view(context: CallContext, id: string): Promise<ApiResult<OpenedLink>> {
        return client.request(context, { path: `${WEB}/links/${id}`, schema: OpenedLinkSchema });
      },
      file(
        context: CallContext,
        id: string,
        documentId: string,
        variant: 'original' | 'searchable',
        signal?: AbortSignal,
      ): Promise<Response | ApiFailure> {
        return client.stream(context, `${WEB}/links/${id}/documents/${documentId}/file`, {
          query: { variant },
          ...(signal === undefined ? {} : { signal }),
        });
      },
      preview(
        context: CallContext,
        id: string,
        documentId: string,
        signal?: AbortSignal,
      ): Promise<Response | ApiFailure> {
        return client.stream(context, `${WEB}/links/${id}/documents/${documentId}/preview`, {
          ...(signal === undefined ? {} : { signal }),
        });
      },
    },

    sharedFolders: {
      list(context: CallContext): Promise<ApiResult<SharedFolder[]>> {
        return client.request(context, {
          path: `${CLIENT}/shared-folders`,
          schema: SharedFolderListSchema,
        });
      },
      get(context: CallContext, id: string): Promise<ApiResult<SharedFolder>> {
        return client.request(context, {
          path: `${CLIENT}/shared-folders/${id}`,
          schema: SharedFolderSchema,
        });
      },
      create(context: CallContext, name: string): Promise<ApiResult<SharedFolder>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/shared-folders`,
          body: { name },
          schema: SharedFolderSchema,
        });
      },
      rename(context: CallContext, id: string, name: string): Promise<ApiResult<SharedFolder>> {
        return client.request(context, {
          method: 'PATCH',
          path: `${CLIENT}/shared-folders/${id}`,
          body: { name },
          schema: SharedFolderSchema,
        });
      },
      remove(context: CallContext, id: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${CLIENT}/shared-folders/${id}`,
          schema: SuccessSchema,
        });
      },
      people(context: CallContext, id: string): Promise<ApiResult<SharedFolderPeople>> {
        return client.request(context, {
          path: `${CLIENT}/shared-folders/${id}/people`,
          schema: SharedFolderPeopleSchema,
        });
      },
      leave(context: CallContext, id: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/shared-folders/${id}/leave`,
          schema: SuccessSchema,
        });
      },
      removeMember(
        context: CallContext,
        id: string,
        memberId: string,
      ): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${CLIENT}/shared-folders/${id}/members/${memberId}`,
          schema: SuccessSchema,
        });
      },
      /** The answer holds the invitation's address, which cannot be shown again. */
      invite(
        context: CallContext,
        id: string,
        body: CreateInvitationRequest,
      ): Promise<ApiResult<CreatedInvitation>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/shared-folders/${id}/invitations`,
          body,
          schema: CreatedInvitationSchema,
        });
      },
      withdrawInvitation(
        context: CallContext,
        id: string,
        invitationId: string,
      ): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${CLIENT}/shared-folders/${id}/invitations/${invitationId}`,
          schema: SuccessSchema,
        });
      },
      documents(context: CallContext, id: string): Promise<ApiResult<FolderDocument[]>> {
        return client.request(context, {
          path: `${CLIENT}/shared-folders/${id}/documents`,
          schema: FolderDocumentListSchema,
        });
      },
      addDocuments(
        context: CallContext,
        id: string,
        documentIds: string[],
      ): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/shared-folders/${id}/documents`,
          body: { documentIds },
          schema: SuccessSchema,
        });
      },
      removeDocument(
        context: CallContext,
        id: string,
        documentId: string,
      ): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${CLIENT}/shared-folders/${id}/documents/${documentId}`,
          schema: SuccessSchema,
        });
      },
      file(
        context: CallContext,
        id: string,
        documentId: string,
        variant: 'original' | 'searchable',
        signal?: AbortSignal,
      ): Promise<Response | ApiFailure> {
        return client.stream(
          context,
          `${CLIENT}/shared-folders/${id}/documents/${documentId}/file`,
          { query: { variant }, ...(signal === undefined ? {} : { signal }) },
        );
      },
      preview(
        context: CallContext,
        id: string,
        documentId: string,
        signal?: AbortSignal,
      ): Promise<Response | ApiFailure> {
        return client.stream(
          context,
          `${CLIENT}/shared-folders/${id}/documents/${documentId}/preview`,
          { ...(signal === undefined ? {} : { signal }) },
        );
      },
    },

    invitations: {
      /** Which folder an invitation is for. Does not use it up. */
      look(
        context: CallContext,
        id: string,
        secret: string,
      ): Promise<ApiResult<InvitationPreview>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/invitations/${id}/look`,
          body: { secret },
          schema: InvitationPreviewSchema,
        });
      },
      accept(context: CallContext, id: string, secret: string): Promise<ApiResult<SharedFolder>> {
        return client.request(context, {
          method: 'POST',
          path: `${CLIENT}/invitations/${id}/accept`,
          body: { secret },
          schema: SharedFolderSchema,
        });
      },
    },

    admin: {
      users(context: CallContext, options: PageOptions): Promise<ApiResult<User[]>> {
        return client.request(context, {
          path: `${ADMIN}/users`,
          query: { limit: options.limit, cursor: options.cursor },
          schema: UserListSchema,
        });
      },
      createUser(
        context: CallContext,
        body: AdminCreateUserRequest,
      ): Promise<ApiResult<AdminCreateUserResponse>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/users`,
          body,
          schema: AdminCreateUserResponseSchema,
        });
      },
      updateUser(
        context: CallContext,
        id: string,
        body: AdminUpdateUserRequest,
      ): Promise<ApiResult<User>> {
        return client.request(context, {
          method: 'PATCH',
          path: `${ADMIN}/users/${id}`,
          body,
          schema: UserSchema,
        });
      },
      resetPassword(
        context: CallContext,
        id: string,
      ): Promise<ApiResult<AdminResetPasswordResponse>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/users/${id}/reset-password`,
          schema: AdminResetPasswordResponseSchema,
        });
      },
      revokeSessions(context: CallContext, id: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/users/${id}/revoke-sessions`,
          schema: SuccessSchema,
        });
      },
      deleteUser(context: CallContext, id: string): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'DELETE',
          path: `${ADMIN}/users/${id}`,
          schema: SuccessSchema,
        });
      },
      /** Turns another administrator's two-step sign-in off, when the phone is lost. */
      resetTwoStep(context: CallContext, id: string): Promise<ApiResult<User>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/users/${id}/reset-two-step`,
          schema: UserSchema,
        });
      },
      /** The signed-in administrator's own two-step sign-in. */
      twoStep(context: CallContext): Promise<ApiResult<TwoStepStatus>> {
        return client.request(context, { path: `${ADMIN}/two-step`, schema: TwoStepStatusSchema });
      },
      startTwoStep(
        context: CallContext,
        currentPassword: string,
      ): Promise<ApiResult<TwoStepSetup>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/two-step/start`,
          body: { currentPassword },
          schema: TwoStepSetupSchema,
        });
      },
      confirmTwoStep(context: CallContext, code: string): Promise<ApiResult<BackupCodes>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/two-step/confirm`,
          body: { code },
          schema: BackupCodesSchema,
        });
      },
      replaceBackupCodes(
        context: CallContext,
        body: ChangeTwoStepRequest,
      ): Promise<ApiResult<BackupCodes>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/two-step/backup-codes`,
          body,
          schema: BackupCodesSchema,
        });
      },
      turnOffTwoStep(
        context: CallContext,
        body: ChangeTwoStepRequest,
      ): Promise<ApiResult<Success>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/two-step/turn-off`,
          body,
          schema: SuccessSchema,
        });
      },
      /** When the last backups worked, and the free disk space. */
      server(context: CallContext): Promise<ApiResult<ServerStatus>> {
        return client.request(context, { path: `${ADMIN}/server`, schema: ServerStatusSchema });
      },
      keys(context: CallContext): Promise<ApiResult<KeyStatus>> {
        return client.request(context, { path: `${ADMIN}/keys`, schema: KeyStatusSchema });
      },
      requestRotation(
        context: CallContext,
        body: CreateRotationRequest,
      ): Promise<ApiResult<RotationRun>> {
        return client.request(context, {
          method: 'POST',
          path: `${ADMIN}/keys/rotations`,
          body,
          schema: RotationRunSchema,
        });
      },
      rotations(context: CallContext, options: PageOptions): Promise<ApiResult<RotationRun[]>> {
        return client.request(context, {
          path: `${ADMIN}/keys/rotations`,
          query: { limit: options.limit, cursor: options.cursor },
          schema: RotationRunListSchema,
        });
      },
      auditEvents(context: CallContext, filter: AuditFilter): Promise<ApiResult<AuditEvent[]>> {
        return client.request(context, {
          path: `${ADMIN}/audit-events`,
          query: {
            limit: filter.limit,
            cursor: filter.cursor,
            action: filter.action,
            actorId: filter.actorId,
          },
          schema: AuditEventListSchema,
        });
      },
    },
  };
}

export type ScanovaApi = ReturnType<typeof scanovaApi>;
