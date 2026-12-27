import { beforeEach, describe, expect, it, vi } from 'vitest';
import { failure } from '../api/client';
import type { RequestInfo } from '../request';
import { requestInfo } from '../request';
import { requireSession, writeSession } from '../session/server';
import { signIn } from './auth';
import { confirmTwoStep, replaceBackupCodes, startTwoStep, turnOffTwoStep } from './two-step';

const api = vi.hoisted(() => ({
  auth: { webLogin: vi.fn(), logout: vi.fn() },
  admin: {
    startTwoStep: vi.fn(),
    confirmTwoStep: vi.fn(),
    replaceBackupCodes: vi.fn(),
    turnOffTwoStep: vi.fn(),
  },
}));
vi.mock('../api/instance', () => ({ getApi: () => api }));
vi.mock('../logger', () => ({ getLogger: () => ({ event: vi.fn() }) }));
vi.mock('../request', () => ({ requestInfo: vi.fn() }));
vi.mock('../config', () => ({
  getWebConfig: () => ({
    siteOrigin: 'https://scanova.example.org',
    adminOrigin: 'https://admin.example.org',
  }),
}));
vi.mock('../session/server', () => ({
  readSession: vi.fn().mockResolvedValue(null),
  writeSession: vi.fn(),
  clearSession: vi.fn(),
  requireSession: vi.fn(),
}));

const INFO: RequestInfo = {
  surface: 'admin',
  origin: 'https://admin.example.org',
  secure: true,
  clientIp: '203.0.113.7',
  userAgent: null,
};
const PERSON = { email: 'admin@example.com', password: 'a long password' };
const CHANGE = { currentPassword: PERSON.password, code: '123456' };
const CONTEXT = { accessToken: 'a.b.c', clientIp: INFO.clientIp };

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(requestInfo).mockResolvedValue(INFO);
  vi.mocked(requireSession).mockResolvedValue({
    context: CONTEXT,
  } as unknown as Awaited<ReturnType<typeof requireSession>>);
});

describe('signing in with a second step', () => {
  it('lets the form ask for a code, and sends it with the password', async () => {
    api.auth.webLogin.mockResolvedValue(failure(403, 'TWO_STEP_REQUIRED', 'Enter the code.'));
    expect(await signIn(PERSON)).toMatchObject({ ok: false, code: 'TWO_STEP_REQUIRED' });
    expect(api.auth.webLogin.mock.calls[0]?.[1]).not.toHaveProperty('code');

    api.auth.webLogin.mockResolvedValue(failure(403, 'TWO_STEP_WRONG', 'This code is not right.'));
    expect(await signIn({ ...PERSON, code: '123 456' })).toMatchObject({
      ok: false,
      code: 'TWO_STEP_WRONG',
      message: 'This code is not right.',
    });
    expect(api.auth.webLogin.mock.calls[1]?.[1]).toMatchObject({ code: '123 456' });
    expect(writeSession).not.toHaveBeenCalled();
  });

  it('sends an administrator on the member host to the console instead of asking there', async () => {
    vi.mocked(requestInfo).mockResolvedValue({ ...INFO, surface: 'site' });
    api.auth.webLogin.mockResolvedValue(failure(403, 'TWO_STEP_REQUIRED', 'Enter the code.'));
    const result = await signIn(PERSON);
    expect(result).toMatchObject({ ok: false, code: 'WRONG_CONSOLE' });
    expect(result.ok ? '' : result.message).toContain('https://admin.example.org');
  });
});

describe('setting up a second step', () => {
  it('is only for the admin console', async () => {
    const answer = { ok: true, status: 200, data: { codes: ['A'] }, nextCursor: null };
    api.admin.startTwoStep.mockResolvedValue(answer);
    api.admin.confirmTwoStep.mockResolvedValue(answer);
    api.admin.replaceBackupCodes.mockResolvedValue(answer);
    api.admin.turnOffTwoStep.mockResolvedValue(answer);
    await startTwoStep({ currentPassword: PERSON.password });
    await confirmTwoStep({ code: '123456' });
    await replaceBackupCodes(CHANGE);
    expect(await turnOffTwoStep(CHANGE)).toEqual({ ok: true, data: null });
    expect(vi.mocked(requireSession).mock.calls).toEqual([
      ['admin'],
      ['admin'],
      ['admin'],
      ['admin'],
    ]);
    expect(api.admin.startTwoStep).toHaveBeenCalledWith(CONTEXT, PERSON.password);
    expect(api.admin.confirmTwoStep).toHaveBeenCalledWith(CONTEXT, '123456');
  });

  it('puts the reason at the field that was wrong', async () => {
    api.admin.turnOffTwoStep.mockResolvedValue(failure(401, 'INVALID_CREDENTIALS', 'refused'));
    expect(await turnOffTwoStep(CHANGE)).toMatchObject({
      fieldErrors: { currentPassword: 'The password is incorrect.' },
    });
    api.admin.turnOffTwoStep.mockResolvedValue(failure(403, 'TWO_STEP_WRONG', 'Not right.'));
    expect(await turnOffTwoStep(CHANGE)).toMatchObject({ fieldErrors: { code: 'Not right.' } });
  });

  it('checks the form again before it asks the server', async () => {
    expect(await confirmTwoStep({ code: '' })).toMatchObject({ code: 'VALIDATION_FAILED' });
    expect(await turnOffTwoStep({ code: '123456' })).toMatchObject({ code: 'VALIDATION_FAILED' });
    expect(requireSession).not.toHaveBeenCalled();
  });
});
