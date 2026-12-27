import { NextRequest } from 'next/server';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure } from '@/server/api/client';
import type { RequestInfo } from '@/server/request';
import { requestInfo } from '@/server/request';
import { GET } from './route';

const visits = vi.hoisted(() => ({ view: vi.fn(), file: vi.fn() }));
const jar = vi.hoisted(() => ({ get: vi.fn() }));
vi.mock('@/server/api/instance', () => ({ getApi: () => ({ visits }) }));
vi.mock('@/server/logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('@/server/request', () => ({ requestInfo: vi.fn() }));
vi.mock('next/headers', () => ({ cookies: () => Promise.resolve(jar) }));

const LINK = '6f1d7c1e-2f3a-4b5c-8d9e-0a1b2c3d4e5f';
const DOCUMENT = '0b9d6a52-6d4b-4b0f-9d55-0f6f7a8b9c0d';
const TOKEN = 'v'.repeat(43);
const CONTEXT = { visitToken: TOKEN, clientIp: '203.0.113.7' };
const INFO = { surface: 'site', secure: true, clientIp: '203.0.113.7' } as RequestInfo;

const get = (search = '', documentId = DOCUMENT): Promise<Response> =>
  GET(
    new NextRequest(`https://scanova.example.org/s/${LINK}/documents/${documentId}/file${search}`),
    { params: Promise.resolve({ id: LINK, documentId }) },
  );

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(requestInfo).mockResolvedValue(INFO);
  jar.get.mockImplementation((name: string) =>
    name === '__Secure-scanova-link' ? { value: TOKEN } : undefined,
  );
  visits.file.mockResolvedValue(new Response('%PDF'));
  visits.view.mockResolvedValue({
    ok: true,
    status: 200,
    data: { documents: [{ id: DOCUMENT, title: 'Lease' }] },
    nextCursor: null,
  });
});

describe('a file of a link', () => {
  it('is shown to whoever opened the link, and never cached', async () => {
    const response = await get();
    expect(response.status).toBe(200);
    expect(await response.text()).toBe('%PDF');
    expect(response.headers.get('content-type')).toBe('application/pdf');
    expect(response.headers.get('cache-control')).toBe('private, no-store');
    expect(response.headers.get('content-disposition')).toMatch(/^inline;/u);
    expect(visits.file).toHaveBeenCalledWith(
      CONTEXT,
      LINK,
      DOCUMENT,
      'original',
      expect.any(AbortSignal),
    );
    expect(visits.view).not.toHaveBeenCalled();
  });

  it('is saved under the name of the document', async () => {
    const response = await get('?download=1&variant=searchable');
    expect(response.headers.get('content-disposition')).toContain('Lease (searchable).pdf');
    expect(visits.file).toHaveBeenCalledWith(
      CONTEXT,
      LINK,
      DOCUMENT,
      'searchable',
      expect.any(AbortSignal),
    );
  });

  it.each([undefined, { value: '' }, { value: 'made up' }])(
    'does not exist for a browser with the cookie %o',
    async (cookie) => {
      jar.get.mockReturnValue(cookie);
      expect((await get()).status).toBe(404);
      expect(visits.file).not.toHaveBeenCalled();
    },
  );

  it('does not exist when the document is not in the link, the link is over, or on another host', async () => {
    expect((await get('?download=1', LINK)).status).toBe(404);
    expect((await get('', 'x')).status).toBe(404);
    expect((await get('?variant=pages')).status).toBe(404);
    expect(visits.file).not.toHaveBeenCalled();
    visits.file.mockResolvedValue(failure(404, 'NOT_FOUND', 'Not found.'));
    expect((await get()).status).toBe(404);
    vi.mocked(requestInfo).mockResolvedValue({ ...INFO, surface: 'admin' });
    visits.file.mockClear();
    expect((await get()).status).toBe(404);
    expect(visits.file).not.toHaveBeenCalled();
  });
});
