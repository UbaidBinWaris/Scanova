import { Controller, Get, Req, Res, StreamableFile } from '@nestjs/common';
import type { FastifyReply, FastifyRequest } from 'fastify';
import type { AuthContext } from '../common/auth-context.js';
import { CurrentAuth } from '../common/decorators.js';
import { ExportService } from './export.service.js';

/** Everything the signed-in user keeps here, to take along. */
@Controller('api/v1/me/export')
export class ExportController {
  public constructor(private readonly exports: ExportService) {}

  /** ZIP bytes, not enveloped, and without a length: the archive is made while it is sent. */
  @Get()
  public async download(
    @CurrentAuth() auth: AuthContext,
    @Req() http: FastifyRequest,
    @Res({ passthrough: true }) reply: FastifyReply,
  ): Promise<StreamableFile> {
    const archive = await this.exports.open(auth, http.ip);
    void reply.header('cache-control', 'private, no-store');
    return new StreamableFile(archive, { type: 'application/zip' });
  }
}
