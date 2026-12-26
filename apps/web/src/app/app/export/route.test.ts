import { NextRequest } from 'next/server';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure, type ApiErrorCode } from '@/server/api/client';
import type * as RouteHelpers from '@/server/route';
import { errorJson, sessionForRoute } from '@/server/route';
import type { SignedInRequest } from '@/server/session/server';
import { GET } from './route';

const me = vi.hoisted(() => ({ export: vi.fn() }));
vi.mock('@/server/api/instance', () => ({ getApi: () => ({ me }) }));
vi.mock('@/server/logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('@/server/route', async (original) => ({
  ...(await original<typeof RouteHelpers>()),
  sessionForRoute: vi.fn(),
}));

const ORIGIN = 'https://scanova.example.org';
const CONTEXT = { accessToken: 'a.b.c', clientIp: null };
const get = (): Promise<Response> => GET(new NextRequest(`${ORIGIN}/app/export`));

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(sessionForRoute).mockResolvedValue({
    info: { origin: ORIGIN },
    context: CONTEXT,
  } as SignedInRequest);
});

describe('downloading everything', () => {
  it('passes the ZIP on as a private download with a date in its name', async () => {
    me.export.mockResolvedValue(new Response('PK', { headers: { 'x-internal': 'no' } }));
    const response = await get();
    expect(response.status).toBe(200);
    expect(await response.text()).toBe('PK');
    expect(response.headers.get('content-type')).toBe('application/zip');
    expect(response.headers.get('cache-control')).toBe('private, no-store');
    expect(response.headers.get('content-disposition')).toMatch(
      /^attachment; filename="Scanova \d{4}-\d{2}-\d{2}\.zip"/u,
    );
    expect(response.headers.get('x-internal')).toBeNull();
    expect(me.export).toHaveBeenCalledWith(CONTEXT, expect.any(AbortSignal));
  });

  it.each<[number, ApiErrorCode, string]>([
    [429, 'RATE_LIMITED', '/app/account?export=busy'],
    [503, 'NETWORK_ERROR', '/app/account?export=failed'],
    [401, 'SESSION_REVOKED', '/app/session/expired'],
  ])('answers %i %s with a page that says so', async (status, code, path) => {
    me.export.mockResolvedValue(failure(status, code, 'x'));
    const response = await get();
    expect(response.status).toBe(303);
    expect(response.headers.get('location')).toBe(`${ORIGIN}${path}`);
  });

  it('asks the API nothing without a session', async () => {
    vi.mocked(sessionForRoute).mockResolvedValue(errorJson(401, 'UNAUTHENTICATED', 'x'));
    expect((await get()).status).toBe(401);
    expect(me.export).not.toHaveBeenCalled();
  });
});
