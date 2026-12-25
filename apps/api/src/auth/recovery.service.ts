import { Inject, Injectable } from '@nestjs/common';
import type { Recovered } from '@scanova/contracts/auth';
import type { ClientType } from '@scanova/contracts/enums';
import type { RecoveryCode } from '@scanova/contracts/me';
import { constantTimeEqual } from '@scanova/crypto/constant-time';
import {
  generateRecoveryCode,
  hashRecoveryCode,
  normalizeRecoveryCode,
} from '@scanova/crypto/recovery-code';
import type { DatabaseClient, User } from '@scanova/database/client';
import { AuditService } from '../audit/audit.service.js';
import { AppError } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import { CLOCK, DATABASE, type Clock } from '../platform/tokens.js';
import { UsersService } from '../users/users.service.js';
import { AuthService } from './auth.service.js';
import { LoginRateLimiter } from './login-rate-limiter.js';
import { PasswordService } from './password.service.js';
import { SessionService, type DeviceInfo } from './session.service.js';

export interface RecoverInput {
  readonly email: string;
  readonly recoveryCode: string;
  readonly newPassword: string;
  readonly client: ClientType;
  readonly device: DeviceInfo;
  readonly ip: string;
}

/** Compared with when there is no account or no code, so every refusal does the same work. */
const NO_HASH = Buffer.alloc(32);

/**
 * Recovery codes (§5.5): the way back in for a member who forgot the password. The server
 * sends no e-mail, so the member keeps the code on paper. One code per account, used once;
 * using it hands out the next one. Administrators have none: the operator CLI resets them.
 */
@Injectable()
export class RecoveryService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(CLOCK) private readonly clock: Clock,
    private readonly users: UsersService,
    private readonly passwords: PasswordService,
    private readonly sessions: SessionService,
    private readonly auth: AuthService,
    private readonly rateLimiter: LoginRateLimiter,
    private readonly audit: AuditService,
  ) {}

  /** Makes a code and ends the one before. Asks for the password, like changing it does. */
  public async createCode(
    auth: AuthContext,
    currentPassword: string,
    ip: string,
  ): Promise<RecoveryCode> {
    this.rateLimiter.hitPasswordChange(auth.userId);
    const user = await this.users.getByPublicId(auth.userPublicId);
    if (user.userType !== 'MEMBER') {
      throw new AppError('FORBIDDEN', {
        message: 'Administrators have no recovery code: reset the password on the server itself.',
      });
    }
    if (!(await this.passwords.verify(user.passwordHash, currentPassword))) {
      throw new AppError('INVALID_CREDENTIALS', { message: 'The password is incorrect.' });
    }
    const { code, columns } = this.newCode(user);
    await this.database.user.update({ where: { id: user.id }, data: columns });
    await this.audit.record('RECOVERY_CODE_CREATED', user.id, { ip });
    return { code, createdAt: columns.recoveryCodeCreatedAt.toISOString() };
  }

  /**
   * Sets a new password with a recovery code, signs every device out and this one in. An
   * unknown e-mail, an account without a code and a wrong code all get the same answer.
   */
  public async recover(input: RecoverInput): Promise<Recovered> {
    this.rateLimiter.hit(input.ip, input.email);
    const user = await this.users.findByEmail(input.email);
    if (user === null || !this.matches(user, input.recoveryCode)) {
      await this.audit.record('RECOVERY_FAILED', user?.id ?? null, {
        ip: input.ip,
        client: input.client,
      });
      throw refused();
    }
    // From here on the caller has proven the code, so account state may be revealed.
    if (user.status !== 'ACTIVE') {
      await this.audit.record('LOGIN_REFUSED_DISABLED', user.id, {
        ip: input.ip,
        client: input.client,
      });
      throw new AppError('ACCOUNT_DISABLED');
    }
    const passwordHash = await this.passwords.hash(input.newPassword);
    const next = this.newCode(user);
    const changed = await this.database.user.updateMany({
      // Conditional on the code that was presented: of two uses at the same time, one wins.
      where: { id: user.id, recoveryCodeHash: user.recoveryCodeHash, deletedAt: null },
      data: { passwordHash, mustChangePassword: false, ...next.columns },
    });
    if (changed.count !== 1) {
      throw refused();
    }
    const sessionsRevoked = await this.sessions.revokeAll(user.id);
    const recovered = await this.users.getByPublicId(user.publicId);
    const { session, refresh } = await this.sessions.create(
      recovered,
      input.client === 'web' ? 'WEB' : 'MOBILE',
      input.device,
    );
    this.rateLimiter.reset(input.ip, input.email);
    await this.audit.record('PASSWORD_RECOVERED', user.id, {
      ip: input.ip,
      client: input.client,
      sessionId: session.publicId,
      sessionsRevoked,
    });
    return {
      tokens: await this.auth.issue(recovered, session, refresh),
      recoveryCode: next.code,
    };
  }

  private matches(user: User, typed: string): boolean {
    const code = normalizeRecoveryCode(typed);
    const presented = hashRecoveryCode(user.publicId, code ?? '');
    const equal = constantTimeEqual(presented, user.recoveryCodeHash ?? NO_HASH);
    return equal && code !== null && user.recoveryCodeHash !== null && user.userType === 'MEMBER';
  }

  private newCode(user: User): {
    code: string;
    columns: { recoveryCodeHash: Buffer<ArrayBuffer>; recoveryCodeCreatedAt: Date };
  } {
    const code = generateRecoveryCode();
    const normalized = normalizeRecoveryCode(code);
    if (normalized === null) {
      throw new Error('A generated recovery code must be valid.');
    }
    return {
      code,
      columns: {
        recoveryCodeHash: hashRecoveryCode(user.publicId, normalized),
        recoveryCodeCreatedAt: this.clock(),
      },
    };
  }
}

function refused(): AppError {
  return new AppError('INVALID_CREDENTIALS', {
    message: 'The e-mail address or the recovery code is incorrect.',
  });
}
