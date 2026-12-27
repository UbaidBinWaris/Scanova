import {
  Body,
  Controller,
  Get,
  HttpCode,
  Param,
  Post,
  Query,
  Req,
  Res,
  type StreamableFile,
} from '@nestjs/common';
import { IdParamSchema, type IdParam } from '@scanova/contracts/common';
import { FileVariantQuerySchema, type FileVariantQuery } from '@scanova/contracts/documents';
import {
  OpenLinkRequestSchema,
  SharedDocumentParamSchema,
  VISIT_HEADER,
  VisitHeadersSchema,
  type LinkVisit,
  type OpenLinkRequest,
  type OpenedLink,
  type SharedDocumentParam,
  type VisitHeaders,
} from '@scanova/contracts/sharing';
import type { FastifyReply, FastifyRequest } from 'fastify';
import { Internal, Public, ValidatedHeaders } from '../../common/decorators.js';
import { sendPdf, sendPreview } from '../../common/send-file.js';
import { body, params, query } from '../../common/zod.pipe.js';
import { LinkVisitsService } from '../../sharing/link-visits.service.js';

/**
 * Links as visitors open them (§5.6, §7.4): no account, but only through the web app, which
 * proves itself with the service token. The public API answers nobody without an account.
 */
@Controller('internal/web/v1/links')
@Internal()
@Public()
export class WebLinksController {
  public constructor(private readonly visits: LinkVisitsService) {}

  @Post(':id/open')
  @HttpCode(200)
  public open(
    @Param(params(IdParamSchema)) path: IdParam,
    @Body(body(OpenLinkRequestSchema)) request: OpenLinkRequest,
    @Req() http: FastifyRequest,
  ): Promise<LinkVisit> {
    // The web app forwards the browser's address; behind it, this is the browser's IP.
    return this.visits.open(path.id, request, http.ip);
  }

  @Get(':id')
  public view(
    @Param(params(IdParamSchema)) path: IdParam,
    @ValidatedHeaders(VisitHeadersSchema) visit: VisitHeaders,
  ): Promise<OpenedLink> {
    return this.visits.view(path.id, visit[VISIT_HEADER]);
  }

  /** PDF bytes, not enveloped. */
  @Get(':id/documents/:documentId/file')
  public async download(
    @Param(params(SharedDocumentParamSchema)) path: SharedDocumentParam,
    @ValidatedHeaders(VisitHeadersSchema) visit: VisitHeaders,
    @Query(query(FileVariantQuerySchema)) request: FileVariantQuery,
    @Res({ passthrough: true }) reply: FastifyReply,
  ): Promise<StreamableFile> {
    const variant = request.variant === 'searchable' ? 'SEARCHABLE' : 'ORIGINAL';
    return sendPdf(
      reply,
      await this.visits.openFile(path.id, visit[VISIT_HEADER], path.documentId, variant),
    );
  }

  /** A small JPEG of the first page. Not enveloped. */
  @Get(':id/documents/:documentId/preview')
  public async preview(
    @Param(params(SharedDocumentParamSchema)) path: SharedDocumentParam,
    @ValidatedHeaders(VisitHeadersSchema) visit: VisitHeaders,
    @Res({ passthrough: true }) reply: FastifyReply,
  ): Promise<StreamableFile> {
    return sendPreview(
      reply,
      await this.visits.openPreview(path.id, visit[VISIT_HEADER], path.documentId),
    );
  }
}
