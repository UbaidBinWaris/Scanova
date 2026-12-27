import { NextRequest } from 'next/server';
import { unstable_doesMiddlewareMatch as doesProxyMatch } from 'next/experimental/testing/server';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure, type CallContext, type FileUpload } from '@/server/api/client';
import type * as RouteModule from '@/server/route';
import { errorJson, sessionForRoute } from '@/server/route';
import { config } from '@/proxy';
import { PUT } from './route';

const ID = '6f1d7c1e-2f3a-4b5c-8d9e-0a1b2c3d4e5f';
const ORIGIN = 'https://scanova.example.org';
const CONTEXT: CallContext = { accessToken: 'a.b.c', clientIp: '203.0.113.7' };

const upload = vi.hoisted(() => vi.fn());
vi.mock('@/server/api/instance', () => ({ getApi: () => ({ documents: { upload } }) }));
vi.mock('@/server/logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('@/server/route', async (original) => ({
  ...(await original<typeof RouteModule>()),
  sessionForRoute: vi.fn(),
}));

const HEADERS = {
  origin: ORIGIN,
  'content-type': 'application/pdf',
  'content-length': '8',
  'x-content-sha256': 'A'.repeat(64),
};

function put(headers: Record<string, string> = {}, id = ID): Promise<Response> {
  const request = new NextRequest(`${ORIGIN}/app/api/uploads/${id}`, {
    method: 'PUT',
    headers: { ...HEADERS, ...headers },
    body: '%PDF-1.7',
  });
  return PUT(request, { params: Promise.resolve({ id }) });
}

beforeEach(() => {
  upload.mockReset();
  upload.mockResolvedValue({ ok: true, status: 200, data: { id: ID }, nextCursor: null });
  vi.mocked(sessionForRoute).mockResolvedValue({
    info: { origin: ORIGIN },
    context: CONTEXT,
  } as Awaited<ReturnType<typeof sessionForRoute>>);
});

describe('PUT /app/api/uploads/:id', () => {
  it('passes the file on for the signed-in person, unread', async () => {
    const response = await put();
    expect(response.status).toBe(200);
    const [context, id, file] = upload.mock.calls[0] as [CallContext, string, FileUpload];
    expect(context).toEqual(CONTEXT);
    expect(id).toBe(ID);
    expect(file).toMatchObject({
      contentType: 'application/pdf',
      sizeBytes: 8,
      sha256Hex: 'a'.repeat(64),
    });
    expect(await new Response(file.body).text()).toBe('%PDF-1.7');
  });

  it('says of a rearranged document what it was made from, and refuses half of that', async () => {
    const madeFrom = { 'x-base-sha256': 'B'.repeat(64), 'x-page-changes': '3:3,1-2@90' };
    expect((await put(madeFrom)).status).toBe(200);
    const [, , file] = upload.mock.calls[0] as [CallContext, string, FileUpload];
    expect(file.madeFrom).toEqual({ sha256Hex: 'b'.repeat(64), changes: '3:3,1-2@90' });
    expect((await put({ 'x-page-changes': '3:3' })).status).toBe(400);
    expect((await put({ ...madeFrom, 'x-page-changes': '3:4' })).status).toBe(400);
    expect(upload).toHaveBeenCalledTimes(1);
  });

  it('refuses another site, a missing session and anything that is not a PDF with its checksum', async () => {
    expect((await put({ origin: 'https://evil.example' })).status).toBe(403);
    expect((await put({ 'sec-fetch-site': 'cross-site' })).status).toBe(403);
    expect((await put({ 'x-content-sha256': 'no' })).status).toBe(400);
    expect((await put({}, 'not-an-id')).status).toBe(400);
    expect((await put({ 'content-type': 'text/html' })).status).toBe(415);
    vi.mocked(sessionForRoute).mockResolvedValue(errorJson(401, 'UNAUTHENTICATED', 'Sign in.'));
    expect((await put()).status).toBe(401);
    expect(upload).not.toHaveBeenCalled();
  });

  it('says when a busy server can be asked again, and carries the security headers', async () => {
    upload.mockResolvedValue(failure(429, 'RATE_LIMITED', 'Busy.', { retryAfterSeconds: 10 }));
    const response = await put();
    expect(response.status).toBe(429);
    expect(response.headers.get('retry-after')).toBe('10');
    expect(response.headers.get('x-content-type-options')).toBe('nosniff');
    expect(response.headers.get('content-security-policy')).toContain("default-src 'none'");
    expect(response.headers.get('cache-control')).toBe('private, no-store');
  });

  it('is the only route of the portal that the proxy leaves out', () => {
    const seen = (url: string): boolean => doesProxyMatch({ config, url, nextConfig: {} });
    expect(seen(`/app/api/uploads/${ID}`)).toBe(false);
    expect(seen(`/app/api/uploads/${ID}/more`)).toBe(true);
    expect(seen('/app/api/uploads/x')).toBe(true);
    expect(seen('/app/api/documents')).toBe(true);
    expect(seen('/app')).toBe(true);
    expect(seen('/admin/users')).toBe(true);
  });
});
