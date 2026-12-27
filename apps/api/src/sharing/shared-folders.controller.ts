import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  Param,
  Patch,
  Post,
  Query,
  Req,
  Res,
  UseGuards,
  type StreamableFile,
} from '@nestjs/common';
import { IdParamSchema, type IdParam, type Success } from '@scanova/contracts/common';
import { FileVariantQuerySchema, type FileVariantQuery } from '@scanova/contracts/documents';
import {
  AddFolderDocumentsRequestSchema,
  CreateInvitationRequestSchema,
  FolderInvitationParamSchema,
  FolderMemberParamSchema,
  SharedDocumentParamSchema,
  SharedFolderNameRequestSchema,
  type AddFolderDocumentsRequest,
  type CreateInvitationRequest,
  type CreatedInvitation,
  type FolderDocument,
  type FolderInvitationParam,
  type FolderMemberParam,
  type SharedDocumentParam,
  type SharedFolder,
  type SharedFolderNameRequest,
  type SharedFolderPeople,
} from '@scanova/contracts/sharing';
import type { FastifyReply, FastifyRequest } from 'fastify';
import type { AuthContext } from '../common/auth-context.js';
import { CurrentAuth } from '../common/decorators.js';
import { sendPdf, sendPreview } from '../common/send-file.js';
import { body, params, query } from '../common/zod.pipe.js';
import { FolderDocumentsService } from './folder-documents.service.js';
import { FolderPeopleService } from './folder-people.service.js';
import { FoldersService } from './folders.service.js';
import { SharingGuard } from './sharing.guard.js';

const DONE: Success = { success: true };

@Controller('api/v1/shared-folders')
@UseGuards(SharingGuard)
export class SharedFoldersController {
  public constructor(
    private readonly folders: FoldersService,
    private readonly people: FolderPeopleService,
    private readonly documents: FolderDocumentsService,
  ) {}

  @Get()
  public list(@CurrentAuth() auth: AuthContext): Promise<SharedFolder[]> {
    return this.folders.list(auth);
  }

  @Post()
  public create(
    @CurrentAuth() auth: AuthContext,
    @Body(body(SharedFolderNameRequestSchema)) request: SharedFolderNameRequest,
    @Req() http: FastifyRequest,
  ): Promise<SharedFolder> {
    return this.folders.create(auth, request.name, http.ip);
  }

  @Get(':id')
  public get(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
  ): Promise<SharedFolder> {
    return this.folders.get(auth, path.id);
  }

  @Patch(':id')
  public rename(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Body(body(SharedFolderNameRequestSchema)) request: SharedFolderNameRequest,
  ): Promise<SharedFolder> {
    return this.folders.rename(auth, path.id, request.name);
  }

  @Delete(':id')
  public async delete(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Req() http: FastifyRequest,
  ): Promise<Success> {
    await this.folders.delete(auth, path.id, http.ip);
    return DONE;
  }

  @Get(':id/people')
  public listPeople(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
  ): Promise<SharedFolderPeople> {
    return this.people.list(auth, path.id);
  }

  @Post(':id/leave')
  @HttpCode(200)
  public async leave(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Req() http: FastifyRequest,
  ): Promise<Success> {
    await this.people.leave(auth, path.id, http.ip);
    return DONE;
  }

  @Delete(':id/members/:memberId')
  public async removeMember(
    @CurrentAuth() auth: AuthContext,
    @Param(params(FolderMemberParamSchema)) path: FolderMemberParam,
    @Req() http: FastifyRequest,
  ): Promise<Success> {
    await this.people.remove(auth, path.id, path.memberId, http.ip);
    return DONE;
  }

  @Post(':id/invitations')
  public invite(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Body(body(CreateInvitationRequestSchema)) request: CreateInvitationRequest,
    @Req() http: FastifyRequest,
  ): Promise<CreatedInvitation> {
    return this.people.invite(auth, path.id, request.role, http.ip);
  }

  @Delete(':id/invitations/:invitationId')
  public async withdrawInvitation(
    @CurrentAuth() auth: AuthContext,
    @Param(params(FolderInvitationParamSchema)) path: FolderInvitationParam,
  ): Promise<Success> {
    await this.people.withdraw(auth, path.id, path.invitationId);
    return DONE;
  }

  @Get(':id/documents')
  public listDocuments(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
  ): Promise<FolderDocument[]> {
    return this.documents.list(auth, path.id);
  }

  /** Idempotent, hence 200: documents that are in the folder already stay there. */
  @Post(':id/documents')
  @HttpCode(200)
  public async addDocuments(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Body(body(AddFolderDocumentsRequestSchema)) request: AddFolderDocumentsRequest,
  ): Promise<Success> {
    await this.documents.add(auth, path.id, request.documentIds);
    return DONE;
  }

  @Delete(':id/documents/:documentId')
  public async removeDocument(
    @CurrentAuth() auth: AuthContext,
    @Param(params(SharedDocumentParamSchema)) path: SharedDocumentParam,
  ): Promise<Success> {
    await this.documents.remove(auth, path.id, path.documentId);
    return DONE;
  }

  /** PDF bytes, not enveloped. */
  @Get(':id/documents/:documentId/file')
  public async download(
    @CurrentAuth() auth: AuthContext,
    @Param(params(SharedDocumentParamSchema)) path: SharedDocumentParam,
    @Query(query(FileVariantQuerySchema)) request: FileVariantQuery,
    @Res({ passthrough: true }) reply: FastifyReply,
  ): Promise<StreamableFile> {
    const variant = request.variant === 'searchable' ? 'SEARCHABLE' : 'ORIGINAL';
    return sendPdf(reply, await this.documents.openFile(auth, path.id, path.documentId, variant));
  }

  /** A small JPEG of the first page. Not enveloped. */
  @Get(':id/documents/:documentId/preview')
  public async preview(
    @CurrentAuth() auth: AuthContext,
    @Param(params(SharedDocumentParamSchema)) path: SharedDocumentParam,
    @Res({ passthrough: true }) reply: FastifyReply,
  ): Promise<StreamableFile> {
    return sendPreview(reply, await this.documents.openPreview(auth, path.id, path.documentId));
  }
}
