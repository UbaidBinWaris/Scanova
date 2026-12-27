import { Inject, Injectable, type CanActivate, type ExecutionContext } from '@nestjs/common';
import type { ApiConfig } from '@scanova/config/sections';
import type { FastifyRequest } from 'fastify';
import { AppError } from '../common/app-error.js';
import { API_CONFIG } from '../platform/tokens.js';

/** Sharing is for members, on a server that has a portal for links to lead to. */
@Injectable()
export class SharingGuard implements CanActivate {
  public constructor(@Inject(API_CONFIG) private readonly config: ApiConfig) {}

  public canActivate(context: ExecutionContext): boolean {
    if (!this.config.features.sharing) {
      throw new AppError('FORBIDDEN', { message: 'Sharing is not available on this server.' });
    }
    // The global auth guard has run before this one.
    if (context.switchToHttp().getRequest<FastifyRequest>().auth?.userType !== 'MEMBER') {
      throw new AppError('FORBIDDEN', { message: 'Administrators cannot share documents.' });
    }
    return true;
  }
}
