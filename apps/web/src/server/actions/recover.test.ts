import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure } from '../api/client';
import type { RequestInfo } from '../request';
import { requestInfo } from '../request';
import type { SessionPayload } from '../session/payload';
import { readSession, writeSession } from '../session/server';
import { recover } from './auth';

const api = vi.hoisted(() => ({ webRecover: vi.fn(), logout: vi.fn() }));
vi.mock('../api/instance', () => ({ getApi: () => ({ auth: api }) }));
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
  email: 'ayesha@example.com',
  recoveryCode: '7KQ2-M9XD-0R4T-HB6V-ZC3P',
  newPassword: 'a long new password',
  confirmPassword: 'a long new password',
};
const AT = '2026-12-26T09:00:00.000Z';
const RECOVERED = {
  recoveryCode: 'AAAA-BBBB-CCCC-DDDD-EEEE',
  tokens: {
    accessToken: 'a.b.c',
    accessTokenExpiresAt: AT,
    refreshToken: 'r'.repeat(43),
    refreshTokenExpiresAt: AT,
    user: { id: 'u1', userType: 'MEMBER', mustChangePassword: false },
  },
};

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(requestInfo).mockResolvedValue(INFO);
  vi.mocked(readSession).mockResolvedValue(null);
  api.webRecover.mockResolvedValue({ ok: true, status: 200, data: RECOVERED, nextCursor: null });
});

describe('recovering an account', () => {
  it('signs in and hands the next code to the page instead of redirecting away from it', async () => {
    expect(await recover(INPUT)).toEqual({
      ok: true,
      data: { recoveryCode: RECOVERED.recoveryCode },
    });
    expect(api.webRecover).toHaveBeenCalledWith(
      { clientIp: INFO.clientIp },
      expect.objectContaining({
        email: INPUT.email,
        recoveryCode: INPUT.recoveryCode,
        newPassword: INPUT.newPassword,
      }),
    );
    // Only the session goes into the cookie, never the code.
    const [payload] = vi.mocked(writeSession).mock.calls[0] ?? [];
    expect(payload).toMatchObject({ surface: 'site', userId: 'u1', accessToken: 'a.b.c' });
    expect(JSON.stringify(payload)).not.toContain(RECOVERED.recoveryCode);
  });

  it('ends a session this browser already had', async () => {
    vi.mocked(readSession).mockResolvedValue({ refreshToken: 'old' } as SessionPayload);
    await recover(INPUT);
    expect(api.logout).toHaveBeenCalledWith({ clientIp: INFO.clientIp }, 'old');
  });

  it('explains a refused code and leaves the browser as it was', async () => {
    api.webRecover.mockResolvedValue(failure(401, 'INVALID_CREDENTIALS', 'refused'));
    const result = await recover(INPUT);
    expect(result).toMatchObject({ ok: false, code: 'INVALID_CREDENTIALS' });
    expect(result.ok ? '' : result.message).toContain('do not belong together');
    expect(writeSession).not.toHaveBeenCalled();
  });

  it('does not exist on the admin console, and checks the form again on the server', async () => {
    expect(await recover({ ...INPUT, recoveryCode: 'short' })).toMatchObject({
      ok: false,
      code: 'VALIDATION_FAILED',
    });
    vi.mocked(requestInfo).mockResolvedValue({ ...INFO, surface: 'admin' });
    expect(await recover(INPUT)).toMatchObject({ ok: false, code: 'NOT_FOUND' });
    expect(api.webRecover).not.toHaveBeenCalled();
  });
});
