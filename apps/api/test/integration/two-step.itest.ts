import { NestFactory } from '@nestjs/core';
import type { Tokens, User } from '@scanova/contracts/auth';
import type { BackupCodes, TwoStepSetup, TwoStepStatus } from '@scanova/contracts/two-step';
import { authenticatorCode, authenticatorStep, encodeBase32 } from '@scanova/crypto/two-step';
import { AppLogger } from '@scanova/config/logger';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { AppModule } from '../../src/app.module.js';
import { runCli } from '../../src/cli/run.js';
import {
  DEVICE,
  SERVICE_HEADER,
  closeAllApps,
  closeInspectors,
  createAdmin,
  createMember,
  mainDb,
  startApp,
  testConfig,
  type ApiResponse,
  type TestApp,
  type TestUser,
} from './harness.js';

const TWO_STEP = '/internal/admin/v1/two-step';
const STEP_MS = 30_000;

let api: TestApp;
/** How far the application's clock is ahead: every code works once, so tests move on in steps. */
let aheadMs = 0;

beforeAll(async () => {
  api = await startApp();
});

afterAll(async () => {
  await closeAllApps();
  await closeInspectors();
});

function decodeBase32(text: string): Buffer {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'; // gitleaks:allow -- not a secret (test fixture, alphabet or config pass-through)
  const bits = [...text].map((c) => alphabet.indexOf(c).toString(2).padStart(5, '0')).join('');
  return Buffer.from((bits.match(/.{8}/gu) ?? []).map((byte) => Number.parseInt(byte, 2)));
}

/** The code the authenticator app shows, `steps` half minutes from now. */
function codeFor(setup: TwoStepSetup, steps = 0): string {
  const step = authenticatorStep(new Date(Date.now() + aheadMs)) + steps;
  return authenticatorCode(decodeBase32(setup.key), step);
}

/** Moves on far enough for the next code. */
function nextStep(): void {
  api.advance(STEP_MS);
  aheadMs += STEP_MS;
}

/** Past the limit on checking an account's password, which is per minute. */
function nextMinute(): void {
  nextStep();
  nextStep();
}

function wrongCode(setup: TwoStepSetup): string {
  const valid = new Set([-2, -1, 0, 1, 2].map((steps) => codeFor(setup, steps)));
  return ['000000', '111111', '222222', '333333', '444444', '555555'].find(
    (code) => !valid.has(code),
  )!;
}

function signIn(
  user: Pick<TestUser, 'email' | 'password'>,
  code?: string,
  app: TestApp = api,
): Promise<ApiResponse<Tokens>> {
  return app.client.withHeaders(SERVICE_HEADER).post<Tokens>('/internal/web/v1/auth/login', {
    email: user.email,
    password: user.password,
    ...(code === undefined ? {} : { code }),
  });
}

async function turnOn(admin: TestUser): Promise<{ setup: TwoStepSetup; codes: string[] }> {
  const started = await admin.client.post<TwoStepSetup>(`${TWO_STEP}/start`, {
    currentPassword: admin.password,
  });
  expect(started.status).toBe(200);
  const setup = started.body!.data;
  const confirmed = await admin.client.post<BackupCodes>(`${TWO_STEP}/confirm`, {
    code: codeFor(setup),
  });
  expect(confirmed.status).toBe(200);
  nextStep();
  return { setup, codes: confirmed.body!.data.codes };
}

async function status(admin: TestUser): Promise<TwoStepStatus> {
  return (await admin.client.get<TwoStepStatus>(TWO_STEP)).body!.data;
}

async function events(admin: TestUser, action: string): Promise<number> {
  return mainDb().auditEvent.count({ where: { actor: { publicId: admin.id }, action } });
}

describe('turning two-step sign-in on', () => {
  it('takes the password and a first code, and hands out backup codes', async () => {
    const admin = await createAdmin(api);
    expect(await status(admin)).toEqual({ since: null, backupCodesLeft: 0 });

    const refused = await admin.client.post(`${TWO_STEP}/start`, { currentPassword: 'not it' });
    expect([refused.status, refused.body?.error?.code]).toEqual([401, 'INVALID_CREDENTIALS']);

    const elsewhere = (await signIn(admin)).body!.data;
    const started = await admin.client.post<TwoStepSetup>(`${TWO_STEP}/start`, {
      currentPassword: admin.password,
    });
    const setup = started.body!.data;
    expect(setup.key).toMatch(/^[A-Z2-7]{32}$/u);
    expect(setup.uri).toContain(`secret=${setup.key}`);
    expect(setup.uri).toContain(encodeURIComponent(admin.email));

    // Nothing has changed yet: an app that never got the key must not lock anybody out.
    expect((await signIn(admin)).status).toBe(200);
    const wrong = await admin.client.post(`${TWO_STEP}/confirm`, { code: wrongCode(setup) });
    expect([wrong.status, wrong.body?.error?.code]).toEqual([403, 'TWO_STEP_WRONG']);
    expect((await status(admin)).since).toBeNull();

    const confirmed = await admin.client.post<BackupCodes>(`${TWO_STEP}/confirm`, {
      code: codeFor(setup),
    });
    expect(confirmed.body!.data.codes).toHaveLength(10);
    const now = await status(admin);
    expect(now.backupCodesLeft).toBe(10);
    expect((await admin.client.get<User>('/api/v1/me')).body!.data.twoStepSince).toBe(now.since);
    expect(await events(admin, 'TWO_STEP_ON')).toBe(1);

    // Sessions that were opened with the password alone have ended; this one goes on.
    const other = await api.client.as(elsewhere).get('/api/v1/me');
    expect(other.body?.error?.code).toBe('SESSION_REVOKED');

    // The database has neither the key nor a code in the clear.
    const row = await mainDb().user.findUniqueOrThrow({ where: { publicId: admin.id } });
    const key = decodeBase32(setup.key);
    expect(encodeBase32(key)).toBe(setup.key);
    expect(Buffer.from(row.twoStepKeyEnc!).includes(key)).toBe(false);
    expect(row.twoStepBackupHashes.map((hash) => hash.length)).toEqual(Array(10).fill(32));
    expect(api.logs.join('\n')).not.toContain(setup.key);
  });

  it('needs a start before the confirmation, and refuses a second start', async () => {
    const admin = await createAdmin(api);
    const early = await admin.client.post(`${TWO_STEP}/confirm`, { code: '123456' });
    expect([early.status, early.body?.error?.code]).toEqual([400, 'VALIDATION_FAILED']);
    await turnOn(admin);
    const again = await admin.client.post(`${TWO_STEP}/start`, { currentPassword: admin.password });
    expect([again.status, again.body?.error?.code]).toEqual([400, 'VALIDATION_FAILED']);
  });

  it('is for administrators on the web only', async () => {
    const member = await createMember(api);
    const refused = await member.client.withHeaders(SERVICE_HEADER).get(TWO_STEP);
    expect(refused.status).toBe(403);
    const admin = await createAdmin(api);
    const outside = await api.client.as(admin.tokens).get(TWO_STEP);
    expect(outside.status).toBe(401);
  });
});

describe('signing in with two steps', () => {
  it('asks for the code only after the right password', async () => {
    const admin = await createAdmin(api);
    const { setup } = await turnOn(admin);

    const asked = await signIn(admin);
    expect([asked.status, asked.body?.error?.code]).toEqual([403, 'TWO_STEP_REQUIRED']);
    expect(await events(admin, 'TWO_STEP_ASKED')).toBe(1);

    const guess = { email: admin.email, password: 'a wrong password' };
    for (const code of [undefined, codeFor(setup)]) {
      const refused = await signIn(guess, code);
      expect([refused.status, refused.body?.error?.code]).toEqual([401, 'INVALID_CREDENTIALS']);
    }

    const code = codeFor(setup);
    const signedIn = await signIn(admin, ` ${code.slice(0, 3)} ${code.slice(3)} `);
    expect(signedIn.status).toBe(200);
    expect(signedIn.body!.data.user.id).toBe(admin.id);
  });

  it('accepts no code twice, nor one from before it', async () => {
    const admin = await createAdmin(api);
    const { setup } = await turnOn(admin);
    nextStep();
    const earlier = codeFor(setup, -1);
    const current = codeFor(setup);
    expect((await signIn(admin, current)).status).toBe(200);
    for (const used of [current, earlier]) {
      const refused = await signIn(admin, used);
      expect([refused.status, refused.body?.error?.code]).toEqual([403, 'TWO_STEP_WRONG']);
    }
    nextStep();
    const code = codeFor(setup);
    const both = await Promise.all([signIn(admin, code), signIn(admin, code)]);
    expect(both.map((response) => response.status).sort()).toEqual([200, 403]);
  });

  it('accepts each backup code once', async () => {
    const admin = await createAdmin(api);
    const { codes } = await turnOn(admin);
    const typed = codes[3]!.toLowerCase().replaceAll('-', ' ');
    const both = await Promise.all([signIn(admin, typed), signIn(admin, typed)]);
    expect(both.map((response) => response.status).sort()).toEqual([200, 403]);
    expect((await signIn(admin, codes[3])).status).toBe(403);
    // Two different codes at the same moment are both used up.
    const pair = await Promise.all([signIn(admin, codes[4]), signIn(admin, codes[5])]);
    expect(pair.map((response) => response.status)).toEqual([200, 200]);
    expect((await signIn(admin, codes[4])).status).toBe(403);
    const left = both.find((response) => response.status === 200)!.body!.data;
    const now = await api.client.withHeaders(SERVICE_HEADER).as(left).get<TwoStepStatus>(TWO_STEP);
    expect(now.body!.data.backupCodesLeft).toBe(7);
    expect(await events(admin, 'TWO_STEP_BACKUP_CODE_USED')).toBe(3);
  });

  it('does not reveal a backup code of someone else, and stays closed on the phone', async () => {
    const admin = await createAdmin(api);
    const { setup } = await turnOn(admin);
    const other = await turnOn(await createAdmin(api));
    expect((await signIn(admin, other.codes[0])).status).toBe(403);
    const mobile = await api.client.post('/api/v1/auth/login', {
      email: admin.email,
      password: admin.password,
      code: codeFor(setup),
      client: 'mobile',
      device: DEVICE,
    });
    expect([mobile.status, mobile.body?.error?.code]).toEqual([401, 'INVALID_CREDENTIALS']);
  });

  it('allows five tries in a quarter of an hour, wherever they come from', async () => {
    const admin = await createAdmin(api);
    const { setup } = await turnOn(admin);
    const app = await startApp({ auth: { ...api.config.auth, loginMaxAttemptsPerMinute: 100 } });
    app.advance(aheadMs);
    const from = (address: string, code: string): Promise<ApiResponse<Tokens>> =>
      app.client
        .withHeaders({ ...SERVICE_HEADER, 'x-forwarded-for': address })
        .post<Tokens>('/internal/web/v1/auth/login', {
          email: admin.email,
          password: admin.password,
          code,
        });
    for (let attempt = 1; attempt <= 5; attempt += 1) {
      expect((await from(`203.0.113.${attempt}`, wrongCode(setup))).status).toBe(403);
    }
    const blocked = await from('203.0.113.77', codeFor(setup));
    expect([blocked.status, blocked.body?.error?.code]).toEqual([429, 'RATE_LIMITED']);
    expect(Number(blocked.headers.get('retry-after'))).toBeGreaterThan(600);
    expect(await events(admin, 'TWO_STEP_FAILED')).toBe(5);

    app.advance(15 * 60_000);
    const later = authenticatorCode(
      decodeBase32(setup.key),
      authenticatorStep(new Date(Date.now() + aheadMs + 15 * 60_000)),
    );
    expect((await from('203.0.113.77', later)).status).toBe(200);
  });
});

describe('changing two-step sign-in', () => {
  it('takes the password and a code', async () => {
    const admin = await createAdmin(api);
    const { setup, codes } = await turnOn(admin);
    const change = (path: string, password: string, code: string): Promise<ApiResponse<unknown>> =>
      admin.client.post(`${TWO_STEP}/${path}`, { currentPassword: password, code });

    for (const path of ['turn-off', 'backup-codes']) {
      nextMinute();
      const password = await change(path, 'not it', codeFor(setup));
      expect([password.status, password.body?.error?.code]).toEqual([401, 'INVALID_CREDENTIALS']);
      const code = await change(path, admin.password, wrongCode(setup));
      expect([code.status, code.body?.error?.code]).toEqual([403, 'TWO_STEP_WRONG']);
    }

    nextMinute();
    const replaced = await change('backup-codes', admin.password, codeFor(setup));
    expect(replaced.status).toBe(201);
    const fresh = (replaced.body!.data as BackupCodes).codes;
    expect((await signIn(admin, codes[0])).status).toBe(403);
    expect((await signIn(admin, fresh[0])).status).toBe(200);
  });

  it('turns it off, and on again with another key', async () => {
    const admin = await createAdmin(api);
    const { setup } = await turnOn(admin);
    const off = await admin.client.post(`${TWO_STEP}/turn-off`, {
      currentPassword: admin.password,
      code: codeFor(setup),
    });
    expect(off.status).toBe(200);
    expect(await status(admin)).toEqual({ since: null, backupCodesLeft: 0 });
    expect((await signIn(admin)).status).toBe(200);
    nextStep();
    const again = await turnOn(admin);
    expect(again.setup.key).not.toBe(setup.key);
    expect((await signIn(admin, codeFor(again.setup))).status).toBe(200);
  });
});

describe('an administrator who lost the phone', () => {
  it('is let in again by another administrator, not by an open console of their own', async () => {
    const admin = await createAdmin(api);
    await turnOn(admin);
    const reset = `/internal/admin/v1/users/${admin.id}/reset-two-step`;
    const own = await admin.client.post(reset);
    expect([own.status, own.body?.error?.code]).toEqual([403, 'FORBIDDEN']);

    const colleague = await createAdmin(api);
    const helped = await colleague.client.post<User>(reset);
    expect([helped.status, helped.body!.data.twoStepSince]).toEqual([200, null]);
    expect(await events(colleague, 'TWO_STEP_RESET')).toBe(1);
    expect((await signIn(admin)).status).toBe(200);
  });

  it('is let in again from the command line', async () => {
    const admin = await createAdmin(api);
    await turnOn(admin);
    const out: string[] = [];
    const cli = (...argv: string[]): Promise<number> =>
      runCli(argv, { out: (line) => out.push(line), err: (line) => out.push(line) }, () => {
        const logger = new AppLogger('fatal', 'cli', () => undefined);
        return NestFactory.createApplicationContext(AppModule.register(testConfig(), { logger }), {
          logger,
        });
      });
    expect(await cli('user:reset-password', '--id', admin.id)).toBe(0);
    expect(out.join('\n')).toContain('user:reset-two-step');
    const password = /Temporary password[^:]*: (\S+)/u.exec(out.join('\n'))![1]!;
    expect((await signIn({ email: admin.email, password })).body?.error?.code).toBe(
      'TWO_STEP_REQUIRED',
    );
    expect(await cli('user:reset-two-step', '--email', admin.email)).toBe(0);
    expect(out.at(-1)).toBe(`Two-step sign-in is off for ${admin.id}`);
    expect((await signIn({ email: admin.email, password })).status).toBe(200);
  });

  it('has none left after becoming a member', async () => {
    const admin = await createAdmin(api);
    await turnOn(admin);
    const colleague = await createAdmin(api);
    const changed = await colleague.client.patch<User>(`/internal/admin/v1/users/${admin.id}`, {
      userType: 'MEMBER',
    });
    expect(changed.body!.data).toMatchObject({ userType: 'MEMBER', twoStepSince: null });
    const row = await mainDb().user.findUniqueOrThrow({ where: { publicId: admin.id } });
    expect([row.twoStepKeyEnc, row.twoStepBackupHashes]).toEqual([null, []]);
    expect((await signIn(admin)).status).toBe(200);
  });
});
