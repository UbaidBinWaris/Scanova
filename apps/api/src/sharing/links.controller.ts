import { Body, Controller, Delete, Get, Param, Post, Req, UseGuards } from '@nestjs/common';
import { IdParamSchema, type IdParam, type Success } from '@scanova/contracts/common';
import {
  CreateLinkRequestSchema,
  type CreateLinkRequest,
  type ShareLink,
} from '@scanova/contracts/sharing';
import type { FastifyRequest } from 'fastify';
import type { AuthContext } from '../common/auth-context.js';
import { CurrentAuth } from '../common/decorators.js';
import { body, params } from '../common/zod.pipe.js';
import { LinksService } from './links.service.js';
import { SharingGuard } from './sharing.guard.js';

@Controller('api/v1/links')
@UseGuards(SharingGuard)
export class LinksController {
  public constructor(private readonly links: LinksService) {}

  @Get()
  public list(@CurrentAuth() auth: AuthContext): Promise<ShareLink[]> {
    return this.links.list(auth);
  }

  @Post()
  public create(
    @CurrentAuth() auth: AuthContext,
    @Body(body(CreateLinkRequestSchema)) request: CreateLinkRequest,
    @Req() http: FastifyRequest,
  ): Promise<ShareLink> {
    return this.links.create(auth, request, http.ip);
  }

  @Delete(':id')
  public async end(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Req() http: FastifyRequest,
  ): Promise<Success> {
    await this.links.end(auth, path.id, http.ip);
    return { success: true };
  }
}
