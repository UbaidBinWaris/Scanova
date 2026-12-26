import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure } from '../api/client';
import type { RequestInfo } from '../request';
import { requestInfo } from '../request';
import type { SessionPayload } from '../session/payload';
import { readSession, writeSession } from '../session/server';
import { signUp } from './auth';

const auth = vi.hoisted(() => ({ webRegister: vi.fn(), logout: vi.fn() }));
const me = vi.hoisted(() => ({ createRecoveryCode: vi.fn() }));
vi.mock('../api/instance', () => ({ getApi: () => ({ auth, me }) }));
vi.mock('../logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('../request', () => ({ requestInfo: vi.fn() }));
vi.mock('../session/server', () => ({
  readSession: vi.fn(),
  writeSession: vi.fn(),
  clearSession: vi.fn(),
  requireSession: vi.fn(),
}));

const INFO: RequestInfo = {
  surface: 'site',
  origin: 'https://scanova.example.org',
  secure: true,
  clientIp: '203.0.113.7',
  userAgent: null,
};
const INPUT = {
  name: 'Ayesha Khan',
  email: 'ayesha@example.com',
  password: 'a long new password',
  confirmPassword: 'a long new password',
};
const AT = '2026-12-26T09:00:00.000Z';
const TOKENS = {
  accessToken: 'a.b.c',
  accessTokenExpiresAt: AT,
  refreshToken: 'r'.repeat(43),
  refreshTokenExpiresAt: AT,
  user: { id: 'u1', userType: 'MEMBER', mustChangePassword: false },
};
const CODE = 'AAAA-BBBB-CCCC-DDDD-EEEE';

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(requestInfo).mockResolvedValue(INFO);
  vi.mocked(readSession).mockResolvedValue(null);
  auth.webRegister.mockResolvedValue({ ok: true, status: 201, data: TOKENS, nextCursor: null });
  me.createRecoveryCode.mockResolvedValue({
    ok: true,
    status: 200,
    data: { code: CODE, createdAt: AT },
    nextCursor: null,
  });
});

describe('signing up in the browser', () => {
  it('creates the account, signs in and hands the first recovery code to the page', async () => {
    expect(await signUp(INPUT)).toEqual({ ok: true, data: { recoveryCode: CODE } });
    expect(auth.webRegister).toHaveBeenCalledWith(
      { clientIp: INFO.clientIp },
      {
        name: INPUT.name,
        email: INPUT.email,
        password: INPUT.password,
        device: { name: expect.any(String) as string },
      },
    );
    expect(me.createRecoveryCode).toHaveBeenCalledWith(
      { accessToken: 'a.b.c', clientIp: INFO.clientIp },
      INPUT.password,
    );
    const [payload] = vi.mocked(writeSession).mock.calls[0] ?? [];
    expect(payload).toMatchObject({ surface: 'site', userId: 'u1', accessToken: 'a.b.c' });
    expect(JSON.stringify(payload)).not.toContain(CODE);
  });

  it('keeps the new account when only the recovery code could not be made', async () => {
    me.createRecoveryCode.mockResolvedValue(failure(503, 'NETWORK_ERROR', 'Not reachable.'));
    expect(await signUp(INPUT)).toEqual({ ok: true, data: { recoveryCode: null } });
    expect(writeSession).toHaveBeenCalledOnce();
  });

  it('puts "already registered" on the e-mail field and passes other refusals on', async () => {
    auth.webRegister.mockResolvedValue(failure(409, 'ID_CONFLICT', 'x'));
    expect(await signUp(INPUT)).toMatchObject({
      ok: false,
      fieldErrors: { email: expect.stringContaining('already exists') as string },
    });
    auth.webRegister.mockResolvedValue(
      failure(403, 'FORBIDDEN', 'Sign-up is closed on this server.'),
    );
    expect(await signUp(INPUT)).toMatchObject({ message: 'Sign-up is closed on this server.' });
    auth.webRegister.mockResolvedValue(
      failure(429, 'RATE_LIMITED', 'x', { retryAfterSeconds: 1800 }),
    );
    expect(await signUp(INPUT)).toMatchObject({
      message: 'Too many attempts. Try again in 30 minutes.',
    });
    expect(writeSession).not.toHaveBeenCalled();
    expect(me.createRecoveryCode).not.toHaveBeenCalled();
  });

  it('ends a session this browser already had', async () => {
    vi.mocked(readSession).mockResolvedValue({ refreshToken: 'old' } as SessionPayload);
    await signUp(INPUT);
    expect(auth.logout).toHaveBeenCalledWith({ clientIp: INFO.clientIp }, 'old');
  });

  it('does not exist on the admin console, and asks the API nothing for a bad form', async () => {
    vi.mocked(requestInfo).mockResolvedValue({ ...INFO, surface: 'admin' });
    expect(await signUp(INPUT)).toMatchObject({ ok: false, code: 'NOT_FOUND' });
    vi.mocked(requestInfo).mockResolvedValue(INFO);
    expect(await signUp({ ...INPUT, confirmPassword: 'other' })).toMatchObject({
      ok: false,
      fieldErrors: { confirmPassword: 'The passwords do not match.' },
    });
    expect(auth.webRegister).not.toHaveBeenCalled();
  });
});
