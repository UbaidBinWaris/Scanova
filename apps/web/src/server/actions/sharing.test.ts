import { redirect } from 'next/navigation';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure } from '../api/client';
import { requireSession, type SignedInRequest } from '../session/server';
import { acceptInvitation, addToSharedFolder, createLink, inviteToFolder } from './sharing';

const api = vi.hoisted(() => ({
  links: { create: vi.fn() },
  sharedFolders: { invite: vi.fn(), addDocuments: vi.fn() },
  invitations: { accept: vi.fn() },
}));
vi.mock('../api/instance', () => ({ getApi: () => api }));
vi.mock('../logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('../session/server', () => ({ requireSession: vi.fn() }));
vi.mock('next/navigation', () => ({
  notFound: vi.fn(),
  redirect: vi.fn((path: string) => {
    throw new Error(`redirect ${path}`);
  }),
}));

const CONTEXT = { accessToken: 'a.b.c', clientIp: '203.0.113.7' };
const FOLDER = '6f1d7c1e-2f3a-4b5c-8d9e-0a1b2c3d4e5f';
const DOCUMENT = '0b9d6a52-6d4b-4b0f-9d55-0f6f7a8b9c0d';
const answer = (data: unknown): unknown => ({ ok: true, status: 200, data, nextCursor: null });

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(requireSession).mockResolvedValue({ context: CONTEXT } as SignedInRequest);
});

describe('sharing from the website', () => {
  it('makes a link for the signed-in member and hands back its address', async () => {
    api.links.create.mockResolvedValue(answer({ url: 'https://…' }));
    const request = { documentIds: [DOCUMENT], days: 7 };
    expect(await createLink(request)).toEqual({ ok: true, data: { url: 'https://…' } });
    expect(requireSession).toHaveBeenCalledWith('site');
    expect(api.links.create).toHaveBeenCalledWith(CONTEXT, request);
  });

  it('sends the folder in the path and only the rest in the body', async () => {
    api.sharedFolders.invite.mockResolvedValue(answer({}));
    api.sharedFolders.addDocuments.mockResolvedValue(answer({ success: true }));
    await inviteToFolder({ id: FOLDER, role: 'VIEWER' });
    await addToSharedFolder({ id: FOLDER, documentIds: [DOCUMENT] });
    expect(api.sharedFolders.invite).toHaveBeenCalledWith(CONTEXT, FOLDER, { role: 'VIEWER' });
    expect(api.sharedFolders.addDocuments).toHaveBeenCalledWith(CONTEXT, FOLDER, [DOCUMENT]);
  });

  it('asks the API nothing with input that cannot be right', async () => {
    expect(await createLink({ documentIds: [], days: 7 })).toMatchObject({ ok: false });
    expect(await inviteToFolder({ id: FOLDER, role: 'OWNER' })).toMatchObject({ ok: false });
    expect(await acceptInvitation({ id: FOLDER, secret: 'short' })).toMatchObject({ ok: false });
    expect(requireSession).not.toHaveBeenCalled();
    expect(api.links.create).not.toHaveBeenCalled();
    expect(api.sharedFolders.invite).not.toHaveBeenCalled();
    expect(api.invitations.accept).not.toHaveBeenCalled();
  });

  it('tells a used invitation from a session that is over', async () => {
    const input = { id: FOLDER, secret: 's'.repeat(22) };
    api.invitations.accept.mockResolvedValue(failure(404, 'NOT_FOUND', 'Not found.'));
    expect(await acceptInvitation(input)).toMatchObject({ ok: false, code: 'NOT_FOUND' });
    expect(redirect).not.toHaveBeenCalled();
    api.invitations.accept.mockResolvedValue(failure(401, 'SESSION_REVOKED', 'x'));
    await expect(acceptInvitation(input)).rejects.toThrow('redirect /app/session/expired');
  });
});
