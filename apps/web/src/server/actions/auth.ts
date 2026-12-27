'use server';

import type { UserType } from '@scanova/contracts/enums';
import { redirect } from 'next/navigation';
import type { ActionResult } from '@/lib/action-result';
import { PATHS, safeReturnPath, userTypeFits } from '@/lib/surface';
import { describeBrowser } from '@/lib/user-agent';
import { ChangePasswordSchema, RecoverSchema, SignInSchema, SignUpSchema } from '@/lib/validation';
import { getWebConfig } from '../config';
import { getApi } from '../api/instance';
import { getLogger } from '../logger';
import { requestInfo } from '../request';
import { payloadFromTokens } from '../session/payload';
import { clearSession, readSession, requireSession, writeSession } from '../session/server';
import { fromApiFailure, invalid } from './support';

/**
 * Sign-in for members and admins, on the same form. The password goes from
 * this server to the internal web login (service token); the browser only ever
 * receives the encrypted session cookie. Each host accepts its own user type:
 * an admin is sent to the admin console, a member to the member portal, and
 * the session that was just opened is closed again.
 */
export async function signIn(input: unknown): Promise<ActionResult<never>> {
  const parsed = SignInSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const info = await requestInfo();
  const api = getApi();
  const deviceName =
    info.surface === 'admin'
      ? `Admin console · ${describeBrowser(info.userAgent)}`
      : describeBrowser(info.userAgent);
  const result = await api.auth.webLogin(
    { clientIp: info.clientIp },
    {
      email: parsed.data.email,
      password: parsed.data.password,
      ...(parsed.data.code === undefined ? {} : { code: parsed.data.code }),
      device: { name: deviceName.slice(0, 100) },
    },
  );
  if (!result.ok) {
    // Only administrators have a second step: no use asking for a code on the member host.
    return result.code === 'TWO_STEP_REQUIRED' && info.surface === 'site'
      ? wrongConsole('ADMIN')
      : fromApiFailure(result, info.surface, 'sign-in');
  }
  const tokens = result.data;
  if (!userTypeFits(tokens.user.userType, info.surface)) {
    await api.auth.logout({ clientIp: info.clientIp }, tokens.refreshToken);
    return wrongConsole(tokens.user.userType);
  }
  const previous = await readSession(info);
  if (previous !== null) {
    // Signing in again replaces the session in this browser; the old one ends too.
    await api.auth.logout({ clientIp: info.clientIp }, previous.refreshToken);
  }
  await writeSession(payloadFromTokens(tokens, info.surface, Date.now()), info);
  const paths = PATHS[info.surface];
  redirect(
    tokens.user.mustChangePassword
      ? paths.password
      : (safeReturnPath(parsed.data.next, info.surface) ?? paths.home),
  );
}

function wrongConsole(userType: UserType): ActionResult<never> {
  const config = getWebConfig();
  return {
    ok: false,
    code: 'WRONG_CONSOLE',
    message:
      userType === 'ADMIN'
        ? config.adminOrigin === null
          ? 'Administrators sign in on the admin console, which this server does not offer on the web.'
          : `Administrators sign in on the admin console at ${config.adminOrigin}.`
        : `This console is for administrators. Sign in to your documents at ${config.siteOrigin}${PATHS.site.signIn}.`,
  };
}

/**
 * "Forgot your password?" (members): a recovery code sets a new password and signs in here;
 * the API signs out every other device. Answers with the next code, which exists nowhere
 * else, so this does not redirect: the page shows the code first.
 */
export async function recover(input: unknown): Promise<ActionResult<{ recoveryCode: string }>> {
  const parsed = RecoverSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const info = await requestInfo();
  if (info.surface !== 'site') {
    return { ok: false, code: 'NOT_FOUND', message: 'Not found.' };
  }
  const api = getApi();
  const result = await api.auth.webRecover(
    { clientIp: info.clientIp },
    {
      email: parsed.data.email,
      recoveryCode: parsed.data.recoveryCode,
      newPassword: parsed.data.newPassword,
      device: { name: describeBrowser(info.userAgent).slice(0, 100) },
    },
  );
  if (!result.ok) {
    if (result.code === 'INVALID_CREDENTIALS') {
      return {
        ok: false,
        code: result.code,
        message:
          'This e-mail address and recovery code do not belong together. Check both and try again.',
      };
    }
    return fromApiFailure(result, info.surface, 'recover');
  }
  const previous = await readSession(info);
  if (previous !== null) {
    await api.auth.logout({ clientIp: info.clientIp }, previous.refreshToken);
  }
  await writeSession(payloadFromTokens(result.data.tokens, info.surface, Date.now()), info);
  return { ok: true, data: { recoveryCode: result.data.recoveryCode } };
}

/**
 * Creates an account and signs in here, with a first recovery code. The code exists nowhere
 * else, so this does not redirect: the page shows it first. Without one (making it failed)
 * the account is ready all the same, and the code can be made in the account settings.
 */
export async function signUp(
  input: unknown,
): Promise<ActionResult<{ recoveryCode: string | null }>> {
  const parsed = SignUpSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const info = await requestInfo();
  if (info.surface !== 'site') {
    return { ok: false, code: 'NOT_FOUND', message: 'Not found.' };
  }
  const { name, email, password } = parsed.data;
  const api = getApi();
  const result = await api.auth.webRegister(
    { clientIp: info.clientIp },
    { name, email, password, device: { name: describeBrowser(info.userAgent).slice(0, 100) } },
  );
  if (!result.ok) {
    if (result.code === 'ID_CONFLICT') {
      return {
        ok: false,
        code: result.code,
        message: 'An account with this e-mail address already exists.',
        fieldErrors: {
          email: 'An account with this address already exists. Sign in, or use another address.',
        },
      };
    }
    return fromApiFailure(result, info.surface, 'sign-up');
  }
  const previous = await readSession(info);
  if (previous !== null) {
    await api.auth.logout({ clientIp: info.clientIp }, previous.refreshToken);
  }
  await writeSession(payloadFromTokens(result.data, info.surface, Date.now()), info);
  const code = await api.me.createRecoveryCode(
    { accessToken: result.data.accessToken, clientIp: info.clientIp },
    password,
  );
  if (!code.ok) {
    getLogger().event('warn', 'sign_up.no_recovery_code', { code: code.code, status: code.status });
  }
  return { ok: true, data: { recoveryCode: code.ok ? code.data.code : null } };
}

/** Ends the session at the API (revokes it) and removes the cookie. */
export async function signOut(): Promise<void> {
  const info = await requestInfo();
  const session = await readSession(info);
  if (session !== null) {
    await getApi().auth.logout({ clientIp: info.clientIp }, session.refreshToken);
  }
  await clearSession(info);
  redirect(PATHS[info.surface].signIn);
}

/**
 * Changes the password (also the forced change after a temporary one). The API
 * signs out every other session and answers with new tokens for this one.
 */
export async function changePassword(input: unknown): Promise<ActionResult<null>> {
  const parsed = ChangePasswordSchema.safeParse(input);
  if (!parsed.success) {
    return invalid(parsed.error);
  }
  const surface = (await requestInfo()).surface;
  const { info, session, context } = await requireSession(surface, { allowPasswordChange: true });
  const result = await getApi().me.changePassword(context, {
    currentPassword: parsed.data.currentPassword,
    newPassword: parsed.data.newPassword,
  });
  if (!result.ok) {
    if (result.code === 'INVALID_CREDENTIALS') {
      return {
        ok: false,
        code: result.code,
        message: 'The current password is incorrect.',
        fieldErrors: { currentPassword: 'The current password is incorrect.' },
      };
    }
    return fromApiFailure(result, surface, 'change-password');
  }
  await writeSession(payloadFromTokens(result.data, surface, session.issuedAt), info);
  return { ok: true, data: null };
}
