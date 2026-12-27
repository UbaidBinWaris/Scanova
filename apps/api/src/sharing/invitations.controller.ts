import { Body, Controller, HttpCode, Param, Post, Req, UseGuards } from '@nestjs/common';
import { IdParamSchema, type IdParam } from '@scanova/contracts/common';
import {
  InvitationSecretRequestSchema,
  type InvitationPreview,
  type InvitationSecretRequest,
  type SharedFolder,
} from '@scanova/contracts/sharing';
import type { FastifyRequest } from 'fastify';
import type { AuthContext } from '../common/auth-context.js';
import { CurrentAuth } from '../common/decorators.js';
import { body, params } from '../common/zod.pipe.js';
import { FolderPeopleService } from './folder-people.service.js';
import { SharingGuard } from './sharing.guard.js';

/** For the person who got an invitation. The secret travels in the body, never in an address. */
@Controller('api/v1/invitations')
@UseGuards(SharingGuard)
export class InvitationsController {
  public constructor(private readonly people: FolderPeopleService) {}

  @Post(':id/look')
  @HttpCode(200)
  public look(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Body(body(InvitationSecretRequestSchema)) request: InvitationSecretRequest,
  ): Promise<InvitationPreview> {
    return this.people.look(auth, path.id, request.secret);
  }

  @Post(':id/accept')
  @HttpCode(200)
  public accept(
    @CurrentAuth() auth: AuthContext,
    @Param(params(IdParamSchema)) path: IdParam,
    @Body(body(InvitationSecretRequestSchema)) request: InvitationSecretRequest,
    @Req() http: FastifyRequest,
  ): Promise<SharedFolder> {
    return this.people.accept(auth, path.id, request.secret, http.ip);
  }
}
