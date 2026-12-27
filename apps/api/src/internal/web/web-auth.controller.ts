import { Body, Controller, HttpCode, Post, Req } from '@nestjs/common';
import {
  WebLoginRequestSchema,
  WebRecoverRequestSchema,
  WebRegisterRequestSchema,
  type Recovered,
  type Tokens,
  type WebLoginRequest,
  type WebRecoverRequest,
  type WebRegisterRequest,
} from '@scanova/contracts/auth';
import type { FastifyRequest } from 'fastify';
import { AuthService } from '../../auth/auth.service.js';
import { RecoveryService } from '../../auth/recovery.service.js';
import type { DeviceInfo } from '../../auth/session.service.js';
import { Internal, Public } from '../../common/decorators.js';
import { body } from '../../common/zod.pipe.js';

/**
 * Web sign-in for members and admins, and sign-up for members (§7.4). This is the only place that issues
 * `cli: "web"` tokens, and it is only reachable with the web service token: the
 * edge never proxies `/internal/*`.
 */
@Controller('internal/web/v1/auth')
@Internal()
@Public()
export class WebAuthController {
  public constructor(
    private readonly auth: AuthService,
    private readonly recovery: RecoveryService,
  ) {}

  @Post('login')
  @HttpCode(200)
  public login(
    @Body(body(WebLoginRequestSchema)) request: WebLoginRequest,
    @Req() http: FastifyRequest,
  ): Promise<Tokens> {
    return this.auth.login({
      email: request.email,
      password: request.password,
      code: request.code,
      client: 'web',
      device: browser(request.device?.name),
      // The web app forwards the browser's address; behind it, this is the browser's IP.
      ip: http.ip,
    });
  }

  /** Open sign-up in the browser: the same rules and limits as on the phone. */
  @Post('register')
  @HttpCode(201)
  public register(
    @Body(body(WebRegisterRequestSchema)) request: WebRegisterRequest,
    @Req() http: FastifyRequest,
  ): Promise<Tokens> {
    return this.auth.register({
      email: request.email,
      name: request.name,
      password: request.password,
      client: 'web',
      device: browser(request.device?.name),
      ip: http.ip,
    });
  }

  /** A member who forgot the password sets a new one with their recovery code (§5.5). */
  @Post('recover')
  @HttpCode(200)
  public recover(
    @Body(body(WebRecoverRequestSchema)) request: WebRecoverRequest,
    @Req() http: FastifyRequest,
  ): Promise<Recovered> {
    return this.recovery.recover({
      email: request.email,
      recoveryCode: request.recoveryCode,
      newPassword: request.newPassword,
      client: 'web',
      device: browser(request.device?.name),
      ip: http.ip,
    });
  }
}

function browser(name: string | undefined): DeviceInfo {
  return { name: name ?? 'Web browser', model: 'Browser', platform: 'web', appVersion: null };
}
