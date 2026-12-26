import { redirect } from 'next/navigation';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure } from '../api/client';
import type { RequestInfo } from '../request';
import { clearSession, requireSession, type SignedInRequest } from '../session/server';
import { deleteAccount } from './account';

const me = vi.hoisted(() => ({ deleteAccount: vi.fn() }));
vi.mock('../api/instance', () => ({ getApi: () => ({ me }) }));
vi.mock('../logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('../request', () => ({ requestInfo: vi.fn() }));
vi.mock('../session/server', () => ({
  readSession: vi.fn(),
  writeSession: vi.fn(),
  clearSession: vi.fn(),
  requireSession: vi.fn(),
}));
vi.mock('next/navigation', () => ({
  notFound: vi.fn(),
  // Like the real one, it never returns.
  redirect: vi.fn((path: string) => {
    throw new Error(`redirect ${path}`);
  }),
}));

const INFO = { surface: 'site', clientIp: '203.0.113.7' } as RequestInfo;
const CONTEXT = { accessToken: 'a.b.c', clientIp: '203.0.113.7' };
const INPUT = { currentPassword: 'my password', understood: true };

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(requireSession).mockResolvedValue({ info: INFO, context: CONTEXT } as SignedInRequest);
  me.deleteAccount.mockResolvedValue({
    ok: true,
    status: 200,
    data: { success: true },
    nextCursor: null,
  });
});

describe('deleting the own account', () => {
  it('deletes, forgets the session here and says so on the sign-in page', async () => {
    await expect(deleteAccount(INPUT)).rejects.toThrow('redirect /app/sign-in?deleted=1');
    expect(requireSession).toHaveBeenCalledWith('site');
    expect(me.deleteAccount).toHaveBeenCalledWith(CONTEXT, INPUT.currentPassword);
    expect(clearSession).toHaveBeenCalledWith(INFO);
  });

  it('stays signed in when the password is wrong', async () => {
    me.deleteAccount.mockResolvedValue(failure(401, 'INVALID_CREDENTIALS', 'x'));
    expect(await deleteAccount(INPUT)).toMatchObject({
      ok: false,
      fieldErrors: { currentPassword: 'The password is incorrect.' },
    });
    expect(clearSession).not.toHaveBeenCalled();
    expect(redirect).not.toHaveBeenCalled();
  });

  it('sends the API nothing without the tick', async () => {
    expect(await deleteAccount({ ...INPUT, understood: false })).toMatchObject({ ok: false });
    expect(me.deleteAccount).not.toHaveBeenCalled();
  });
});
