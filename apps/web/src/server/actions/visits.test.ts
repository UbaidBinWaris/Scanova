import type { LinkVisit } from '@scanova/contracts/sharing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure } from '../api/client';
import type { RequestInfo } from '../request';
import { requestInfo } from '../request';
import { openLink } from './visits';

const visits = vi.hoisted(() => ({ open: vi.fn() }));
const jar = vi.hoisted(() => ({ set: vi.fn() }));
vi.mock('../api/instance', () => ({ getApi: () => ({ visits }) }));
vi.mock('../logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('../request', () => ({ requestInfo: vi.fn() }));
vi.mock('next/headers', () => ({ cookies: () => Promise.resolve(jar) }));

const INFO: RequestInfo = {
  surface: 'site',
  origin: 'https://scanova.example.org',
  secure: true,
  clientIp: '203.0.113.7',
  userAgent: null,
};
const ID = '6f1d7c1e-2f3a-4b5c-8d9e-0a1b2c3d4e5f';
const INPUT = { id: ID, secret: 's'.repeat(22), password: 'blue-tree' };
const VISIT: LinkVisit = { token: 'v'.repeat(43), expiresAt: '2026-12-27T14:00:00.000Z' };

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(requestInfo).mockResolvedValue(INFO);
  visits.open.mockResolvedValue({ ok: true, status: 200, data: VISIT, nextCursor: null });
});

describe('opening a link', () => {
  it('keeps the visit in a cookie for this link alone, out of reach of scripts', async () => {
    expect(await openLink(INPUT)).toEqual({ ok: true, data: null });
    expect(visits.open).toHaveBeenCalledWith({ clientIp: INFO.clientIp }, ID, {
      secret: INPUT.secret,
      password: INPUT.password,
    });
    expect(jar.set).toHaveBeenCalledExactlyOnceWith('__Secure-scanova-link', VISIT.token, {
      httpOnly: true,
      secure: true,
      sameSite: 'strict',
      path: `/s/${ID}`,
      expires: new Date(VISIT.expiresAt),
    });
  });

  it('sets no cookie when the API says no, and passes its reason on', async () => {
    visits.open.mockResolvedValue(
      failure(401, 'LINK_PASSWORD_WRONG', 'This is not the right password.'),
    );
    expect(await openLink(INPUT)).toEqual({
      ok: false,
      code: 'LINK_PASSWORD_WRONG',
      message: 'This is not the right password.',
    });
    expect(jar.set).not.toHaveBeenCalled();
  });

  it('does not ask the API about an address that is not complete', async () => {
    expect(await openLink({ ...INPUT, secret: 'short' })).toMatchObject({
      ok: false,
      code: 'VALIDATION_FAILED',
    });
    expect(visits.open).not.toHaveBeenCalled();
  });

  it('is not there on the admin console’s address', async () => {
    vi.mocked(requestInfo).mockResolvedValue({ ...INFO, surface: 'admin' });
    expect(await openLink(INPUT)).toMatchObject({ ok: false, code: 'NOT_FOUND' });
    expect(visits.open).not.toHaveBeenCalled();
  });
});
