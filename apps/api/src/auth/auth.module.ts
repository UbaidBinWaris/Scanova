import { Global, Module } from '@nestjs/common';
import { APP_GUARD } from '@nestjs/core';
import { UsersModule } from '../users/users.module.js';
import { AuthController } from './auth.controller.js';
import { AuthGuard } from './auth.guard.js';
import { AuthService } from './auth.service.js';
import { LoginRateLimiter } from './login-rate-limiter.js';
import { RecoveryService } from './recovery.service.js';
import { SessionService } from './session.service.js';
import { TokenService } from './token.service.js';
import { TwoStepService } from './two-step.service.js';

@Global()
@Module({
  imports: [UsersModule],
  controllers: [AuthController],
  providers: [
    AuthService,
    RecoveryService,
    SessionService,
    TokenService,
    TwoStepService,
    LoginRateLimiter,
    // Global: every route is authenticated unless it is marked @Public().
    { provide: APP_GUARD, useClass: AuthGuard },
  ],
  exports: [
    AuthService,
    RecoveryService,
    SessionService,
    TokenService,
    TwoStepService,
    LoginRateLimiter,
    UsersModule,
  ],
})
export class AuthModule {}
