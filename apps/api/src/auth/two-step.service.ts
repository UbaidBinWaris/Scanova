import { Inject, Injectable } from '@nestjs/common';
import type { BackupCodes, TwoStepSetup, TwoStepStatus } from '@scanova/contracts/two-step';
import { FIELDS } from '@scanova/crypto/bindings';
import { decryptField, decryptFieldToString, encryptField } from '@scanova/crypto/field';
import {
  authenticatorUri,
  encodeBase32,
  generateAuthenticatorKey,
  generateBackupCodes,
  hashBackupCode,
  matchAuthenticatorCode,
  normalizeAuthenticatorCode,
  normalizeBackupCode,
} from '@scanova/crypto/two-step';
import { zeroize } from '@scanova/crypto/zeroize';
import type { DatabaseClient, User } from '@scanova/database/client';
import type { Keyring } from '@scanova/keyring/keyring';
import { AuditService } from '../audit/audit.service.js';
import { AppError } from '../common/app-error.js';
import type { AuthContext } from '../common/auth-context.js';
import { CLOCK, DATABASE, KEYRING, type Clock } from '../platform/tokens.js';
import { UsersService } from '../users/users.service.js';
import { LoginRateLimiter } from './login-rate-limiter.js';
import { PasswordService } from './password.service.js';
import { SessionService } from './session.service.js';

/** The name an authenticator app shows above the code. */
const ISSUER = 'Scanova';

/** How the second step was taken. */
export type TwoStepProof = 'APP' | 'BACKUP_CODE';

/** The columns of an account without two-step sign-in. */
export const TWO_STEP_OFF = {
  twoStepKeyEnc: null,
  twoStepSince: null,
  twoStepLastStep: null,
  twoStepBackupHashes: [],
};

/**
 * Two-step sign-in for administrators (§5.5): after the password, a code from an
 * authenticator app or one of ten backup codes. Members do not have it: they sign in on the
 * phone, and what an administrator can do weighs more than one member's documents.
 */
@Injectable()
export class TwoStepService {
  public constructor(
    @Inject(DATABASE) private readonly database: DatabaseClient,
    @Inject(KEYRING) private readonly keyring: Keyring,
    @Inject(CLOCK) private readonly clock: Clock,
    private readonly users: UsersService,
    private readonly passwords: PasswordService,
    private readonly sessions: SessionService,
    private readonly rateLimiter: LoginRateLimiter,
    private readonly audit: AuditService,
  ) {}

  /**
   * The second step of signing in, for a caller who has proven the password. Null when the
   * account has none. Throws `TWO_STEP_REQUIRED` without a code, `TWO_STEP_WRONG` with a wrong one.
   */
  public async check(
    user: User,
    typed: string | undefined,
    ip: string,
  ): Promise<TwoStepProof | null> {
    if (user.twoStepSince === null) {
      return null;
    }
    if (typed === undefined) {
      // Also recorded: someone who has the password and no code stops here.
      await this.audit.record('TWO_STEP_ASKED', user.id, { ip });
      throw new AppError('TWO_STEP_REQUIRED');
    }
    return this.use(user, typed, ip);
  }

  public async status(auth: AuthContext): Promise<TwoStepStatus> {
    const user = await this.users.getByPublicId(auth.userPublicId);
    return {
      since: user.twoStepSince?.toISOString() ?? null,
      backupCodesLeft: user.twoStepSince === null ? 0 : user.twoStepBackupHashes.length,
    };
  }

  /** Makes a key for the authenticator app. Nothing changes until `confirm` proves the app has it. */
  public async start(auth: AuthContext, currentPassword: string): Promise<TwoStepSetup> {
    const user = await this.withPassword(auth, currentPassword);
    if (user.twoStepSince !== null) {
      throw alreadyOn();
    }
    const authenticatorKey = generateAuthenticatorKey();
    try {
      const { sealed, email } = await this.keyring.useProfileKey(user.publicId, (key) => ({
        sealed: encryptField(key, FIELDS.userTwoStepKey(user.publicId), authenticatorKey),
        email: decryptFieldToString(key, FIELDS.userEmail(user.publicId), user.emailEnc),
      }));
      const started = await this.database.user.updateMany({
        where: { id: user.id, twoStepSince: null },
        data: { ...TWO_STEP_OFF, twoStepKeyEnc: sealed },
      });
      if (started.count !== 1) {
        throw alreadyOn();
      }
      return {
        key: encodeBase32(authenticatorKey),
        uri: authenticatorUri(authenticatorKey, ISSUER, email),
      };
    } finally {
      zeroize(authenticatorKey);
    }
  }

  /**
   * Turns it on with a first code from the app, and hands out the backup codes. Every other
   * session ends: it was opened with the password alone.
   */
  public async confirm(auth: AuthContext, typed: string, ip: string): Promise<BackupCodes> {
    const user = await this.users.getByPublicId(auth.userPublicId);
    if (user.twoStepSince !== null) {
      throw alreadyOn();
    }
    if (user.twoStepKeyEnc === null) {
      throw new AppError('VALIDATION_FAILED', { message: 'Start again with your password.' });
    }
    this.rateLimiter.hitTwoStep(user.id);
    const code = normalizeAuthenticatorCode(typed);
    const step = code === null ? null : await this.matchApp(user, user.twoStepKeyEnc, code);
    if (step === null) {
      throw new AppError('TWO_STEP_WRONG');
    }
    const { codes, hashes } = newBackupCodes(user);
    const turnedOn = await this.database.user.updateMany({
      // Conditional on the key that the code was checked with.
      where: { id: user.id, twoStepSince: null, twoStepKeyEnc: user.twoStepKeyEnc },
      data: { twoStepSince: this.clock(), twoStepLastStep: step, twoStepBackupHashes: hashes },
    });
    if (turnedOn.count !== 1) {
      throw new AppError('TWO_STEP_WRONG');
    }
    this.rateLimiter.resetTwoStep(user.id);
    const sessionsRevoked = await this.sessions.revokeAll(user.id, auth.sessionId);
    await this.audit.record('TWO_STEP_ON', user.id, { ip, sessionsRevoked });
    return { codes };
  }

  /** New backup codes; the ones before stop working. */
  public async replaceBackupCodes(
    auth: AuthContext,
    currentPassword: string,
    typed: string,
    ip: string,
  ): Promise<BackupCodes> {
    const user = await this.withBoth(auth, currentPassword, typed, ip);
    const { codes, hashes } = newBackupCodes(user);
    await this.database.user.updateMany({
      where: { id: user.id, twoStepSince: { not: null } },
      data: { twoStepBackupHashes: hashes },
    });
    await this.audit.record('TWO_STEP_BACKUP_CODES_CREATED', user.id, { ip });
    return { codes };
  }

  public async turnOff(
    auth: AuthContext,
    currentPassword: string,
    typed: string,
    ip: string,
  ): Promise<void> {
    const user = await this.withBoth(auth, currentPassword, typed, ip);
    await this.database.user.update({ where: { id: user.id }, data: TWO_STEP_OFF });
    await this.audit.record('TWO_STEP_OFF', user.id, { ip });
  }

  private async withPassword(auth: AuthContext, currentPassword: string): Promise<User> {
    this.rateLimiter.hitPasswordChange(auth.userId);
    const user = await this.users.getByPublicId(auth.userPublicId);
    if (!(await this.passwords.verify(user.passwordHash, currentPassword))) {
      throw new AppError('INVALID_CREDENTIALS', { message: 'The password is incorrect.' });
    }
    return user;
  }

  /** For changing two-step sign-in while it is on: the password and a code. */
  private async withBoth(
    auth: AuthContext,
    currentPassword: string,
    typed: string,
    ip: string,
  ): Promise<User> {
    const user = await this.withPassword(auth, currentPassword);
    if (user.twoStepSince === null) {
      throw new AppError('VALIDATION_FAILED', { message: 'Two-step sign-in is not on.' });
    }
    await this.use(user, typed, ip);
    return user;
  }

  /** Uses a code up. The limit is per account: a guesser may come from many addresses. */
  private async use(user: User, typed: string, ip: string): Promise<TwoStepProof> {
    this.rateLimiter.hitTwoStep(user.id);
    const code = normalizeAuthenticatorCode(typed);
    const proof =
      code === null ? await this.useBackupCode(user, typed, ip) : await this.useApp(user, code);
    if (proof === null) {
      await this.audit.record('TWO_STEP_FAILED', user.id, { ip });
      throw new AppError('TWO_STEP_WRONG');
    }
    this.rateLimiter.resetTwoStep(user.id);
    return proof;
  }

  private async useApp(user: User, code: string): Promise<TwoStepProof | null> {
    if (user.twoStepKeyEnc === null) {
      return null;
    }
    const step = await this.matchApp(user, user.twoStepKeyEnc, code);
    if (step === null) {
      return null;
    }
    const used = await this.database.user.updateMany({
      // A code works once: whoever looked over the shoulder comes too late.
      where: {
        id: user.id,
        twoStepKeyEnc: user.twoStepKeyEnc,
        OR: [{ twoStepLastStep: null }, { twoStepLastStep: { lt: step } }],
      },
      data: { twoStepLastStep: step },
    });
    return used.count === 1 ? 'APP' : null;
  }

  private async useBackupCode(user: User, typed: string, ip: string): Promise<TwoStepProof | null> {
    const code = normalizeBackupCode(typed);
    if (code === null) {
      return null;
    }
    const hash = hashBackupCode(user.publicId, code);
    // One statement finds the code and takes it away: of two uses at the same time, one wins,
    // and two different codes do not bring each other back.
    const used = await this.database.$queryRaw<{ left: number }[]>`
      UPDATE users
      SET two_step_backup_hashes = array_remove(two_step_backup_hashes, ${hash}), updated_at = now()
      WHERE id = ${user.id} AND ${hash} = ANY(two_step_backup_hashes)
      RETURNING cardinality(two_step_backup_hashes) AS left`;
    const left = used[0]?.left;
    if (left === undefined) {
      return null;
    }
    await this.audit.record('TWO_STEP_BACKUP_CODE_USED', user.id, { ip, left });
    return 'BACKUP_CODE';
  }

  private matchApp(user: User, sealed: Uint8Array, code: string): Promise<number | null> {
    return this.keyring.useProfileKey(user.publicId, (key) => {
      const authenticatorKey = decryptField(key, FIELDS.userTwoStepKey(user.publicId), sealed);
      try {
        return matchAuthenticatorCode(authenticatorKey, code, this.clock());
      } finally {
        zeroize(authenticatorKey);
      }
    });
  }
}

function newBackupCodes(user: User): { codes: string[]; hashes: Buffer<ArrayBuffer>[] } {
  const codes = generateBackupCodes();
  const hashes = codes.map((code) => {
    const normalized = normalizeBackupCode(code);
    if (normalized === null) {
      throw new Error('A generated backup code must be valid.');
    }
    return hashBackupCode(user.publicId, normalized);
  });
  return { codes, hashes };
}

function alreadyOn(): AppError {
  return new AppError('VALIDATION_FAILED', {
    message: 'Two-step sign-in is already on. Turn it off first to use another authenticator app.',
  });
}
