import { randomUUID } from 'node:crypto';
import {
  MAX_LINK_PASSWORD_ATTEMPTS,
  MAX_OPEN_INVITATIONS,
  VISIT_HEADER,
  type CreatedInvitation,
  type FolderDocument,
  type InvitationPreview,
  type LinkVisit,
  type OpenedLink,
  type ShareLink,
  type SharedFolder,
  type SharedFolderPeople,
} from '@scanova/contracts/sharing';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { CLI_ACTOR } from '../../src/internal/admin/actor.js';
import { AdminUsersService } from '../../src/internal/admin/admin-users.service.js';
import {
  PORTAL,
  SERVICE_HEADER,
  closeAllApps,
  closeInspectors,
  createAdmin,
  createDocument,
  createMember,
  jpeg,
  mainDb,
  pdf,
  sha256,
  startApp,
  storePreview,
  type ApiClient,
  type ApiResponse,
  type TestApp,
  type TestUser,
} from './harness.js';

const LINKS = '/api/v1/links';
const FOLDERS = '/api/v1/shared-folders';
const HOUR_MS = 60 * 60_000;
const DAY_MS = 24 * HOUR_MS;

let api: TestApp;

beforeAll(async () => {
  api = await startApp();
});

afterAll(async () => {
  await closeAllApps();
  await closeInspectors();
});

function data<Data>(response: ApiResponse<Data>, status: number = 200): Data {
  expect(response.status, response.raw.toString('utf8').slice(0, 300)).toBe(status);
  return response.body!.data;
}

function refusal(response: ApiResponse): [number, string | undefined] {
  return [response.status, response.body?.error?.code];
}

const NOT_FOUND = [404, 'NOT_FOUND'];

/** What stands after the `/`, and after the `#`. */
function addressParts(url: string, path: string): { id: string; secret: string } {
  const match = new RegExp(`^${PORTAL}${path}/([0-9a-f-]{36})#([A-Za-z0-9_-]{22})$`, 'u').exec(url);
  expect(match, url).not.toBeNull();
  return { id: match![1]!, secret: match![2]! };
}

// ── links ───────────────────────────────────────────────────────────────────

/** A browser of someone without an account, as the web app speaks for it. */
class Visitor {
  private readonly web: ApiClient;
  private token = '';

  public constructor(
    testApp: TestApp,
    private readonly id: string,
    ip: string = `203.0.113.${Math.floor(Math.random() * 250)}`,
  ) {
    this.web = testApp.client.withHeaders({ ...SERVICE_HEADER, 'x-forwarded-for': ip });
  }

  public async open(secret: string, password?: string): Promise<ApiResponse<LinkVisit>> {
    const opened = await this.web.post<LinkVisit>(`/internal/web/v1/links/${this.id}/open`, {
      secret,
      ...(password === undefined ? {} : { password }),
    });
    if (opened.status === 200) {
      this.token = opened.body!.data.token;
    }
    return opened;
  }

  public view(): Promise<ApiResponse<OpenedLink>> {
    return this.get<OpenedLink>('');
  }

  public file(documentId: string): Promise<ApiResponse> {
    return this.get(`/documents/${documentId}/file`);
  }

  public preview(documentId: string): Promise<ApiResponse> {
    return this.get(`/documents/${documentId}/preview`);
  }

  private get<Data>(rest: string): Promise<ApiResponse<Data>> {
    return this.web
      .withHeaders({ [VISIT_HEADER]: this.token })
      .get<Data>(`/internal/web/v1/links/${this.id}${rest}`);
  }
}

async function makeLink(
  member: TestUser,
  documentIds: readonly string[],
  options: { days?: number; password?: string } = {},
): Promise<{ link: ShareLink; id: string; secret: string }> {
  const link = data(
    await member.client.post<ShareLink>(LINKS, { days: 7, documentIds, ...options }),
    201,
  );
  return { link, ...addressParts(link.url, '/s') };
}

describe('links', () => {
  it('show documents to someone without an account, in the order they were picked', async () => {
    const member = await createMember(api);
    const lease = await createDocument(member, { title: 'Lease', tags: ['secret tag'] });
    const receipt = await createDocument(member, { title: 'Receipt' });
    await member.client.patch(`/api/v1/documents/${lease.id}`, { note: 'secret note' });

    const { link, id, secret } = await makeLink(member, [receipt.id, lease.id, receipt.id]);
    expect(link).toMatchObject({
      id,
      documents: [
        { id: receipt.id, title: 'Receipt' },
        { id: lease.id, title: 'Lease' },
      ],
      hasPassword: false,
      stopped: false,
      openCount: 0,
      lastOpenedAt: null,
    });
    expect(Date.parse(link.expiresAt) - Date.parse(link.createdAt)).toBe(7 * DAY_MS);

    const visitor = new Visitor(api, id);
    const visit = data(await visitor.open(secret));
    expect(Date.parse(visit.expiresAt) - Date.now()).toBeLessThanOrEqual(12 * HOUR_MS);
    const seen = await visitor.view();
    expect(data(seen)).toEqual({
      sharedBy: 'Test MEMBER',
      expiresAt: link.expiresAt,
      documents: [
        {
          id: receipt.id,
          title: 'Receipt',
          pageCount: 1,
          sizeBytes: receipt.file!.length,
          hasSearchablePdf: false,
          hasPreview: false,
        },
        expect.objectContaining({ id: lease.id, title: 'Lease' }),
      ],
    });
    expect(seen.raw.toString('utf8')).not.toContain('secret');

    const file = await visitor.file(lease.id);
    expect(file.status).toBe(200);
    expect(file.headers.get('content-type')).toBe('application/pdf');
    expect(file.headers.get('cache-control')).toBe('private, no-store');
    expect(file.raw.equals(lease.file!)).toBe(true);

    // The owner sees that it was opened, and can copy the same address again.
    const [listed] = data(await member.client.get<ShareLink[]>(LINKS));
    expect(listed).toMatchObject({ id, url: link.url, openCount: 1 });
    expect(listed!.lastOpenedAt).not.toBeNull();
  });

  it('give away nothing but what was shared', async () => {
    const member = await createMember(api);
    const shared = await createDocument(member, { title: 'Shared' });
    const other = await createDocument(member, { title: 'Private' });
    const { id, secret } = await makeLink(member, [shared.id]);
    const { id: otherLink, secret: otherSecret } = await makeLink(member, [other.id]);

    const visitor = new Visitor(api, id);
    // Nothing without a visit, and one answer for whatever is wrong with an address.
    expect((await visitor.view()).status).toBe(400);
    expect(refusal(await visitor.open('A'.repeat(22)))).toEqual(NOT_FOUND);
    expect(refusal(await visitor.open(otherSecret))).toEqual(NOT_FOUND);
    expect(refusal(await new Visitor(api, randomUUID()).open(secret))).toEqual(NOT_FOUND);

    const visit = data(await visitor.open(secret));
    expect(refusal(await visitor.file(other.id))).toEqual(NOT_FOUND);
    // The visit of one link is worth nothing on another.
    const foreign = await api.client
      .withHeaders({ ...SERVICE_HEADER, [VISIT_HEADER]: visit.token })
      .get(`/internal/web/v1/links/${otherLink}`);
    expect(refusal(foreign)).toEqual(NOT_FOUND);
    // Only the web app may ask at all.
    expect((await api.client.post(`/internal/web/v1/links/${id}/open`, { secret })).status).toBe(
      401,
    );
  });

  it('are over for everyone at once: ended, trashed, disabled or out of time', async () => {
    const member = await createMember(api);
    const first = await createDocument(member, { title: 'First' });
    const second = await createDocument(member, { title: 'Second' });
    const { id, secret } = await makeLink(member, [first.id, second.id]);
    const visitor = new Visitor(api, id);
    data(await visitor.open(secret));

    // One document goes to the trash: it is gone from the open page, the other one stays.
    await member.client.patch(`/api/v1/documents/${first.id}`, { trashed: true });
    expect(data(await visitor.view()).documents.map(({ id: shown }) => shown)).toEqual([second.id]);
    expect(refusal(await visitor.file(first.id))).toEqual(NOT_FOUND);
    // With nothing left there is no link; restored, it is back.
    await member.client.patch(`/api/v1/documents/${second.id}`, { trashed: true });
    expect(refusal(await visitor.view())).toEqual(NOT_FOUND);
    await member.client.patch(`/api/v1/documents/${second.id}`, { trashed: false });
    data(await visitor.view());

    // The owner's account is disabled, and enabled again.
    const owner = { publicId: member.id };
    await mainDb().user.update({ where: owner, data: { status: 'DISABLED' } });
    expect(refusal(await visitor.view())).toEqual(NOT_FOUND);
    expect(refusal(await visitor.file(second.id))).toEqual(NOT_FOUND);
    expect(refusal(await visitor.open(secret))).toEqual(NOT_FOUND);
    await mainDb().user.update({ where: owner, data: { status: 'ACTIVE' } });
    data(await visitor.view());

    // Ended by someone else: no. By its owner: at once.
    const stranger = await createMember(api);
    expect(refusal(await stranger.client.delete(`${LINKS}/${id}`))).toEqual(NOT_FOUND);
    data(await member.client.delete(`${LINKS}/${id}`));
    expect(refusal(await visitor.view())).toEqual(NOT_FOUND);
    expect(refusal(await visitor.file(second.id))).toEqual(NOT_FOUND);
    expect(refusal(await visitor.open(secret))).toEqual(NOT_FOUND);
    expect(data(await member.client.get<ShareLink[]>(LINKS))).toEqual([]);
  });

  it('lose a document that becomes private, and it does not come back by itself', async () => {
    const member = await createMember(api);
    const lease = await createDocument(member, { title: 'Lease' });
    const passport = await createDocument(member, { title: 'Passport' });
    const both = await makeLink(member, [lease.id, passport.id]);
    const alone = await makeLink(member, [passport.id]);
    const visitor = new Visitor(api, both.id);
    data(await visitor.open(both.secret));

    data(await member.client.patch(`/api/v1/documents/${passport.id}`, { private: true }));
    expect(data(await visitor.view()).documents.map(({ title }) => title)).toEqual(['Lease']);
    expect(refusal(await visitor.file(passport.id))).toEqual(NOT_FOUND);
    // The link that showed nothing else is over; the other one goes on.
    expect(refusal(await new Visitor(api, alone.id).open(alone.secret))).toEqual(NOT_FOUND);
    expect(data(await member.client.get<ShareLink[]>(LINKS)).map(({ id }) => id)).toEqual([
      both.id,
    ]);
    // Nor can a private document be shared again before it leaves the private folder.
    const again = { days: 7, documentIds: [passport.id] };
    expect(refusal(await member.client.post(LINKS, again))).toEqual(NOT_FOUND);

    data(await member.client.patch(`/api/v1/documents/${passport.id}`, { private: false }));
    expect(data(await visitor.view()).documents.map(({ title }) => title)).toEqual(['Lease']);
    data(await member.client.post(LINKS, again), 201);
  });

  it('end by themselves, and a visit ends after half a day', async () => {
    const later = await startApp();
    const member = await createMember(later);
    const { id: documentId } = await createDocument(member);
    const { id, secret, link } = await makeLink(member, [documentId], { days: 1 });
    const visitor = new Visitor(later, id);
    data(await visitor.open(secret));
    later.advance(12 * HOUR_MS + 1000);
    expect(refusal(await visitor.view())).toEqual(NOT_FOUND);
    // Opened again shortly before the end: this visit lasts no longer than the link.
    later.advance(6 * HOUR_MS);
    expect(data(await visitor.open(secret)).expiresAt).toBe(link.expiresAt);
    data(await visitor.view());
    later.advance(6 * HOUR_MS);
    expect(refusal(await visitor.view())).toEqual(NOT_FOUND);
    expect(refusal(await visitor.open(secret))).toEqual(NOT_FOUND);
    await later.close();
  });

  it('ask for the password, and count a right one as no attempt', async () => {
    const member = await createMember(api);
    const { id: documentId } = await createDocument(member);
    const { link, id, secret } = await makeLink(member, [documentId], { password: 'sunflower' });
    expect(link.hasPassword).toBe(true);
    const visitor = new Visitor(api, id);
    expect(refusal(await visitor.open(secret))).toEqual([403, 'LINK_PASSWORD_REQUIRED']);
    expect(refusal(await visitor.open(secret, 'sunflowers'))).toEqual([403, 'LINK_PASSWORD_WRONG']);
    // Without the secret nobody learns that there is a password, or uses up tries.
    expect(refusal(await visitor.open('A'.repeat(22), 'sunflower'))).toEqual(NOT_FOUND);
    data(await visitor.open(secret, 'sunflower'));
    data(await visitor.view());
    const row = await mainDb().shareLink.findUniqueOrThrow({ where: { publicId: id } });
    expect(row.failedAttempts).toBe(1);
    expect(row.passwordHash).toMatch(/^\$argon2id\$/u);
    expect(row.openCount).toBe(1);
  });

  it('stop for good after twenty wrong passwords, however many come at the same time', async () => {
    const member = await createMember(api);
    const { id: documentId } = await createDocument(member);
    const { id, secret } = await makeLink(member, [documentId], { password: 'sunflower' });
    await mainDb().shareLink.update({ where: { publicId: id }, data: { failedAttempts: 15 } });
    const stoppedBefore = await mainDb().auditEvent.count({ where: { action: 'LINK_STOPPED' } });
    // Each from another address, so that only the limit of the link itself is left.
    const answers = await Promise.all(
      Array.from({ length: 12 }, (_, index) =>
        new Visitor(api, id, `198.51.100.${index + 1}`).open(secret, `guess number ${index}`),
      ),
    );
    const codes = answers.map((answer) => answer.body?.error?.code);
    expect(codes.filter((code) => code === 'LINK_PASSWORD_WRONG')).toHaveLength(5);
    expect(codes.filter((code) => code === 'NOT_FOUND')).toHaveLength(7);
    // The right one is too late now, and the owner sees why.
    expect(refusal(await new Visitor(api, id).open(secret, 'sunflower'))).toEqual(NOT_FOUND);
    const [link] = data(await member.client.get<ShareLink[]>(LINKS));
    expect(link).toMatchObject({ id, stopped: true });
    const row = await mainDb().shareLink.findUniqueOrThrow({ where: { publicId: id } });
    expect(row.failedAttempts).toBe(MAX_LINK_PASSWORD_ATTEMPTS);
    expect(await mainDb().auditEvent.count({ where: { action: 'LINK_STOPPED' } })).toBe(
      stoppedBefore + 1,
    );
  });

  it('limit how often one address opens links', async () => {
    const ip = '192.0.2.77';
    const visitor = new Visitor(api, randomUUID(), ip);
    for (let attempt = 0; attempt < 30; attempt += 1) {
      expect(refusal(await visitor.open('A'.repeat(22)))).toEqual(NOT_FOUND);
    }
    const refused = await visitor.open('A'.repeat(22));
    expect(refusal(refused)).toEqual([429, 'RATE_LIMITED']);
    expect(Number(refused.headers.get('retry-after'))).toBeGreaterThan(0);
  });

  it('are only for own documents that are there, and only for members', async () => {
    const member = await createMember(api);
    const stranger = await createMember(api);
    const mine = await createDocument(member);
    const theirs = await createDocument(stranger);
    const pending = await createDocument(member, { file: null });
    const trashed = await createDocument(member);
    await member.client.patch(`/api/v1/documents/${trashed.id}`, { trashed: true });
    for (const wrong of [theirs.id, pending.id, trashed.id, randomUUID()]) {
      const refused = await member.client.post(LINKS, { documentIds: [mine.id, wrong], days: 7 });
      expect(refusal(refused)).toEqual(NOT_FOUND);
    }
    expect(data(await member.client.get<ShareLink[]>(LINKS))).toEqual([]);

    const admin = await createAdmin(api);
    expect(refusal(await admin.client.get(LINKS))).toEqual([403, 'FORBIDDEN']);
    expect(refusal(await admin.client.get(FOLDERS))).toEqual([403, 'FORBIDDEN']);
  });

  it('stay few enough per person', async () => {
    const member = await createMember(api);
    const { id: documentId } = await createDocument(member);
    const user = await mainDb().user.findUniqueOrThrow({ where: { publicId: member.id } });
    await mainDb().shareLink.createMany({
      data: Array.from({ length: 100 }, (_, index) => ({
        userId: user.id,
        secretHash: Buffer.alloc(32),
        secretEnc: Buffer.alloc(1),
        // One of them is over and does not count.
        expiresAt: new Date(Date.now() + (index === 0 ? -1 : 1) * DAY_MS),
      })),
    });
    const { id } = await makeLink(member, [documentId]);
    const refused = await member.client.post(LINKS, { documentIds: [documentId], days: 7 });
    expect(refusal(refused)).toEqual([409, 'LIMIT_REACHED']);
    expect(await mainDb().shareLink.count({ where: { publicId: id } })).toBe(1);
  });

  it('keep neither secrets nor passwords in the database or the logs', async () => {
    const member = await createMember(api);
    const { id: documentId } = await createDocument(member);
    const { id, secret } = await makeLink(member, [documentId], { password: 'sunflower' });
    const visitor = new Visitor(api, id);
    const { token } = data(await visitor.open(secret, 'sunflower'));
    data(await visitor.view());
    const row = await mainDb().shareLink.findUniqueOrThrow({
      where: { publicId: id },
      include: { visits: true },
    });
    const stored = [row.secretHash, row.secretEnc, ...row.visits.map((visit) => visit.tokenHash)]
      .map((bytes) => Buffer.from(bytes).toString('latin1'))
      .join('|');
    const logs = api.logs.join('\n');
    for (const value of [secret, token, 'sunflower']) {
      expect(stored).not.toContain(value);
      expect(logs).not.toContain(value);
    }
  });

  it('send the small picture of a first page', async () => {
    const member = await createMember(api);
    const { id: documentId } = await createDocument(member);
    const { id, secret } = await makeLink(member, [documentId]);
    const visitor = new Visitor(api, id);
    data(await visitor.open(secret));
    expect(refusal(await visitor.preview(documentId))).toEqual(NOT_FOUND);
    const picture = jpeg(9000);
    await storePreview(member, documentId, picture);
    expect(data(await visitor.view()).documents[0]).toMatchObject({ hasPreview: true });
    const answer = await visitor.preview(documentId);
    expect(answer.headers.get('content-type')).toBe('image/jpeg');
    expect(answer.headers.get('cache-control')).toBe('private, no-store');
    expect(answer.raw.equals(picture)).toBe(true);

    // In a shared folder it is the same picture.
    const folder = await makeFolder(member, 'Home');
    const viewer = await join(member, folder.id, 'VIEWER');
    data(await add(member, folder.id, [documentId]));
    const inFolder = await viewer.client.get(
      `${FOLDERS}/${folder.id}/documents/${documentId}/preview`,
    );
    expect(inFolder.raw.equals(picture)).toBe(true);
  });

  it('end when an administrator resets the password', async () => {
    const member = await createMember(api);
    const { id: documentId } = await createDocument(member);
    const { id, secret } = await makeLink(member, [documentId]);
    const folder = await makeFolder(member, 'Home');
    const invitation = await invite(member, folder.id, 'VIEWER');
    const visitor = new Visitor(api, id);
    data(await visitor.open(secret));
    await api.app.get(AdminUsersService).resetPassword(CLI_ACTOR, member.id);
    expect(refusal(await visitor.view())).toEqual(NOT_FOUND);
    expect(refusal(await visitor.open(secret))).toEqual(NOT_FOUND);
    const guest = await createMember(api);
    expect(refusal(await accept(guest, invitation))).toEqual(NOT_FOUND);
  });
});

// ── shared folders ──────────────────────────────────────────────────────────

interface Invitation {
  readonly id: string;
  readonly secret: string;
}

async function makeFolder(member: TestUser, name: string): Promise<SharedFolder> {
  return data(await member.client.post<SharedFolder>(FOLDERS, { name }), 201);
}

async function invite(
  owner: TestUser,
  folderId: string,
  role: 'VIEWER' | 'CONTRIBUTOR',
): Promise<Invitation> {
  const created = data(
    await owner.client.post<CreatedInvitation>(`${FOLDERS}/${folderId}/invitations`, { role }),
    201,
  );
  const parts = addressParts(created.url, '/app/join');
  expect(parts.id).toBe(created.id);
  return parts;
}

function accept(member: TestUser, { id, secret }: Invitation): Promise<ApiResponse<SharedFolder>> {
  return member.client.post<SharedFolder>(`/api/v1/invitations/${id}/accept`, { secret });
}

async function join(
  owner: TestUser,
  folderId: string,
  role: 'VIEWER' | 'CONTRIBUTOR',
): Promise<TestUser> {
  const member = await createMember(api);
  data(await accept(member, await invite(owner, folderId, role)));
  return member;
}

async function documentsIn(member: TestUser, folderId: string): Promise<FolderDocument[]> {
  return data(await member.client.get<FolderDocument[]>(`${FOLDERS}/${folderId}/documents`));
}

function add(member: TestUser, folderId: string, documentIds: string[]): Promise<ApiResponse> {
  return member.client.post(`${FOLDERS}/${folderId}/documents`, { documentIds });
}

describe('shared folders', () => {
  it('let several people see the documents each of them put in', async () => {
    const owner = await createMember(api);
    const folder = await makeFolder(owner, '  Our home ');
    expect(folder).toMatchObject({
      name: 'Our home',
      access: 'OWNER',
      ownerName: 'Test MEMBER',
      peopleCount: 1,
      documentCount: 0,
    });
    const contributor = await join(owner, folder.id, 'CONTRIBUTOR');
    const viewer = await join(owner, folder.id, 'VIEWER');

    const lease = await createDocument(owner, { title: 'Lease', tags: ['private tag'] });
    const bill = await createDocument(contributor, { title: 'Power bill' });
    data(await add(owner, folder.id, [lease.id]));
    data(await add(contributor, folder.id, [bill.id]));
    // Twice is harmless.
    data(await add(contributor, folder.id, [bill.id]));

    const listed = await viewer.client.get<FolderDocument[]>(`${FOLDERS}/${folder.id}/documents`);
    expect(data(listed)).toEqual([
      expect.objectContaining({
        id: bill.id,
        title: 'Power bill',
        isYours: false,
        sharedBy: 'Test MEMBER',
        contentSha256: sha256(bill.file!),
      }),
      expect.objectContaining({ id: lease.id, title: 'Lease', isYours: false }),
    ]);
    expect(listed.raw.toString('utf8')).not.toContain('private tag');
    expect((await documentsIn(contributor, folder.id)).map(({ isYours }) => isYours)).toEqual([
      true,
      false,
    ]);
    const file = await viewer.client.get(`${FOLDERS}/${folder.id}/documents/${lease.id}/file`);
    expect(file.status).toBe(200);
    expect(file.raw.equals(lease.file!)).toBe(true);

    const [seen] = data(await viewer.client.get<SharedFolder[]>(FOLDERS));
    expect(seen).toMatchObject({
      id: folder.id,
      name: 'Our home',
      access: 'VIEWER',
      peopleCount: 3,
      documentCount: 2,
    });
    // Seeing a document in a folder gives no other way to it.
    expect((await viewer.client.get(`/api/v1/documents/${lease.id}`)).status).toBe(404);
    expect((await viewer.client.get(`/api/v1/documents/${lease.id}/file`)).status).toBe(404);
  });

  it('do not exist for anyone who is not in them', async () => {
    const owner = await createMember(api);
    const stranger = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const lease = await createDocument(owner);
    data(await add(owner, id, [lease.id]));
    const { client } = stranger;
    const own = await createDocument(stranger);
    for (const response of await Promise.all([
      client.get(`${FOLDERS}/${id}`),
      client.patch(`${FOLDERS}/${id}`, { name: 'Mine now' }),
      client.delete(`${FOLDERS}/${id}`),
      client.get(`${FOLDERS}/${id}/people`),
      client.post(`${FOLDERS}/${id}/leave`),
      client.post(`${FOLDERS}/${id}/invitations`, { role: 'VIEWER' }),
      client.get(`${FOLDERS}/${id}/documents`),
      add(stranger, id, [own.id]),
      client.delete(`${FOLDERS}/${id}/documents/${lease.id}`),
      client.get(`${FOLDERS}/${id}/documents/${lease.id}/file`),
      client.get(`${FOLDERS}/${id}/documents/${lease.id}/preview`),
    ])) {
      expect(refusal(response)).toEqual(NOT_FOUND);
    }
    expect(data(await client.get<SharedFolder[]>(FOLDERS))).toEqual([]);
  });

  it('let everyone do what they are there for, and no more', async () => {
    const owner = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const contributor = await join(owner, id, 'CONTRIBUTOR');
    const viewer = await join(owner, id, 'VIEWER');
    const lease = await createDocument(owner, { title: 'Lease' });
    const bill = await createDocument(contributor, { title: 'Bill' });
    const mine = await createDocument(viewer, { title: 'Viewer’s own' });
    data(await add(owner, id, [lease.id]));
    data(await add(contributor, id, [bill.id]));

    const FORBIDDEN = [403, 'FORBIDDEN'];
    expect(refusal(await add(viewer, id, [mine.id]))).toEqual(FORBIDDEN);
    // Nobody can put in what is not theirs.
    expect(refusal(await add(contributor, id, [lease.id]))).toEqual(NOT_FOUND);
    for (const member of [contributor, viewer]) {
      const people = data(
        await member.client.get<SharedFolderPeople>(`${FOLDERS}/${id}/people`),
      ).members;
      for (const refused of await Promise.all([
        member.client.patch(`${FOLDERS}/${id}`, { name: 'Other' }),
        member.client.delete(`${FOLDERS}/${id}`),
        member.client.post(`${FOLDERS}/${id}/invitations`, { role: 'VIEWER' }),
        member.client.delete(`${FOLDERS}/${id}/members/${people[0]!.id}`),
        member.client.delete(`${FOLDERS}/${id}/documents/${lease.id}`),
      ])) {
        expect(refusal(refused)).toEqual(FORBIDDEN);
      }
    }
    // The own one, and for the folder's owner anybody's.
    data(await contributor.client.delete(`${FOLDERS}/${id}/documents/${bill.id}`));
    data(await add(contributor, id, [bill.id]));
    data(await owner.client.delete(`${FOLDERS}/${id}/documents/${bill.id}`));
    expect((await documentsIn(owner, id)).map((document) => document.id)).toEqual([lease.id]);
    // Taken out of the folder, still in its owner's library.
    expect((await contributor.client.get(`/api/v1/documents/${bill.id}`)).status).toBe(200);

    data(await owner.client.patch<SharedFolder>(`${FOLDERS}/${id}`, { name: 'Flat 4' }));
    expect(data(await viewer.client.get<SharedFolder>(`${FOLDERS}/${id}`)).name).toBe('Flat 4');
    expect(refusal(await owner.client.post(`${FOLDERS}/${id}/leave`))).toEqual(FORBIDDEN);
  });

  it('show addresses and invitations to the owner only', async () => {
    const owner = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const viewer = await join(owner, id, 'VIEWER');
    const open = await invite(owner, id, 'CONTRIBUTOR');

    const forOwner = await owner.client.get<SharedFolderPeople>(`${FOLDERS}/${id}/people`);
    expect(data(forOwner)).toMatchObject({
      ownerName: 'Test MEMBER',
      members: [{ name: 'Test MEMBER', email: viewer.email, role: 'VIEWER', isYou: false }],
      invitations: [{ id: open.id, role: 'CONTRIBUTOR' }],
    });
    expect(forOwner.raw.toString('utf8')).not.toContain(open.secret);

    const forViewer = await viewer.client.get<SharedFolderPeople>(`${FOLDERS}/${id}/people`);
    expect(data(forViewer)).toMatchObject({
      members: [{ email: null, isYou: true }],
      invitations: [],
    });
    expect(forViewer.raw.toString('utf8')).not.toContain('@');
  });

  it('are gone at once for someone who leaves or is removed, with their documents', async () => {
    const owner = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const leaver = await join(owner, id, 'CONTRIBUTOR');
    const removed = await join(owner, id, 'CONTRIBUTOR');
    const lease = await createDocument(owner, { title: 'Lease' });
    const first = await createDocument(leaver, { title: 'First' });
    const second = await createDocument(removed, { title: 'Second' });
    data(await add(owner, id, [lease.id]));
    data(await add(leaver, id, [first.id]));
    data(await add(removed, id, [second.id]));

    data(await leaver.client.post(`${FOLDERS}/${id}/leave`));
    expect(refusal(await leaver.client.get(`${FOLDERS}/${id}`))).toEqual(NOT_FOUND);
    expect((await documentsIn(owner, id)).map(({ title }) => title)).toEqual(['Second', 'Lease']);

    const [member] = data(
      await owner.client.get<SharedFolderPeople>(`${FOLDERS}/${id}/people`),
    ).members;
    data(await owner.client.delete(`${FOLDERS}/${id}/members/${member!.id}`));
    expect(
      refusal(await removed.client.get(`${FOLDERS}/${id}/documents/${lease.id}/file`)),
    ).toEqual(NOT_FOUND);
    expect((await documentsIn(owner, id)).map(({ title }) => title)).toEqual(['Lease']);
    expect((await removed.client.get(`/api/v1/documents/${second.id}`)).status).toBe(200);
  });

  it('hide what is in the trash and what belongs to a disabled account', async () => {
    const owner = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const contributor = await join(owner, id, 'CONTRIBUTOR');
    const bill = await createDocument(contributor, { title: 'Bill' });
    data(await add(contributor, id, [bill.id]));
    const path = `${FOLDERS}/${id}/documents/${bill.id}/file`;

    await contributor.client.patch(`/api/v1/documents/${bill.id}`, { trashed: true });
    expect(await documentsIn(owner, id)).toEqual([]);
    expect(refusal(await owner.client.get(path))).toEqual(NOT_FOUND);
    await contributor.client.patch(`/api/v1/documents/${bill.id}`, { trashed: false });
    expect(await documentsIn(owner, id)).toHaveLength(1);

    await mainDb().user.update({
      where: { publicId: contributor.id },
      data: { status: 'DISABLED' },
    });
    expect(await documentsIn(owner, id)).toEqual([]);
    expect(refusal(await owner.client.get(path))).toEqual(NOT_FOUND);
    // The owner still sees the person, to be able to remove them.
    expect(
      data(await owner.client.get<SharedFolderPeople>(`${FOLDERS}/${id}/people`)).members,
    ).toHaveLength(1);
  });

  it('lose a document that becomes private', async () => {
    const owner = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const viewer = await join(owner, id, 'VIEWER');
    const passport = await createDocument(owner, { title: 'Passport' });
    data(await add(owner, id, [passport.id]));
    expect(await documentsIn(viewer, id)).toHaveLength(1);

    data(await owner.client.patch(`/api/v1/documents/${passport.id}`, { private: true }));
    expect(await documentsIn(viewer, id)).toEqual([]);
    expect(await documentsIn(owner, id)).toEqual([]);
    expect(
      refusal(await viewer.client.get(`${FOLDERS}/${id}/documents/${passport.id}/file`)),
    ).toEqual(NOT_FOUND);
    expect(refusal(await add(owner, id, [passport.id]))).toEqual(NOT_FOUND);

    data(await owner.client.patch(`/api/v1/documents/${passport.id}`, { private: false }));
    expect(await documentsIn(viewer, id)).toEqual([]);
  });

  it('survive the deletion of a member, and go with their owner', async () => {
    const owner = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const leaving = await join(owner, id, 'CONTRIBUTOR');
    const staying = await join(owner, id, 'VIEWER');
    const bill = await createDocument(leaving, { title: 'Bill' });
    data(await add(leaving, id, [bill.id]));

    const { password } = leaving;
    data(await leaving.client.post('/api/v1/me/delete', { currentPassword: password }));
    expect(await documentsIn(owner, id)).toEqual([]);
    expect(
      data(await owner.client.get<SharedFolderPeople>(`${FOLDERS}/${id}/people`)).members,
    ).toHaveLength(1);
    expect(data(await owner.client.get<SharedFolder>(`${FOLDERS}/${id}`)).peopleCount).toBe(2);

    data(await owner.client.post('/api/v1/me/delete', { currentPassword: owner.password }));
    expect(refusal(await staying.client.get(`${FOLDERS}/${id}`))).toEqual(NOT_FOUND);
    expect(data(await staying.client.get<SharedFolder[]>(FOLDERS))).toEqual([]);
  });

  it('delete no document when they are deleted', async () => {
    const owner = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const lease = await createDocument(owner);
    data(await add(owner, id, [lease.id]));
    data(await owner.client.delete(`${FOLDERS}/${id}`));
    expect(refusal(await owner.client.get(`${FOLDERS}/${id}`))).toEqual(NOT_FOUND);
    const file = await owner.client.get(`/api/v1/documents/${lease.id}/file`);
    expect(file.raw.equals(lease.file!)).toBe(true);
  });
});

describe('invitations', () => {
  it('say what they are for before anyone joins, and work once', async () => {
    const owner = await createMember(api);
    const folder = await makeFolder(owner, 'Home');
    const invitation = await invite(owner, folder.id, 'CONTRIBUTOR');
    const [first, second] = await Promise.all([createMember(api), createMember(api)]);
    const look = (member: TestUser): Promise<ApiResponse<InvitationPreview>> =>
      member.client.post<InvitationPreview>(`/api/v1/invitations/${invitation.id}/look`, {
        secret: invitation.secret,
      });
    expect(data(await look(first))).toMatchObject({
      folderName: 'Home',
      ownerName: 'Test MEMBER',
      role: 'CONTRIBUTOR',
      alreadyIn: false,
    });
    // The owner tries it out: nothing happens to it.
    expect(data(await look(owner)).alreadyIn).toBe(true);
    expect(data(await accept(owner, invitation)).access).toBe('OWNER');

    // Two people at the same time: one gets in.
    const answers = await Promise.all([accept(first, invitation), accept(second, invitation)]);
    expect(answers.map(({ status }) => status).sort()).toEqual([200, 404]);
    expect(refusal(await look(second))).toEqual(NOT_FOUND);
    expect(data(await owner.client.get<SharedFolder>(`${FOLDERS}/${folder.id}`)).peopleCount).toBe(
      2,
    );
  });

  it('are worth nothing with another secret, withdrawn or too old', async () => {
    const later = await startApp();
    const owner = await createMember(later);
    const guest = await createMember(later);
    const folder = await makeFolder(owner, 'Home');
    const withdrawn = await invite(owner, folder.id, 'VIEWER');
    const old = await invite(owner, folder.id, 'VIEWER');
    expect(refusal(await accept(guest, { ...old, secret: withdrawn.secret }))).toEqual(NOT_FOUND);
    data(await owner.client.delete(`${FOLDERS}/${folder.id}/invitations/${withdrawn.id}`));
    expect(refusal(await accept(guest, withdrawn))).toEqual(NOT_FOUND);
    // The tokens are only good for ten minutes, so the clock is moved in the database instead.
    await mainDb().sharedFolderInvitation.update({
      where: { publicId: old.id },
      data: { expiresAt: new Date(Date.now() - 1000) },
    });
    expect(refusal(await accept(guest, old))).toEqual(NOT_FOUND);
    await later.close();
  });

  it('are few at a time, and a folder can be full', async () => {
    const owner = await createMember(api);
    const guest = await createMember(api);
    const { id } = await makeFolder(owner, 'Home');
    const invitation = await invite(owner, id, 'VIEWER');
    for (let count = 1; count < MAX_OPEN_INVITATIONS; count += 1) {
      await invite(owner, id, 'VIEWER');
    }
    const refused = await owner.client.post(`${FOLDERS}/${id}/invitations`, { role: 'VIEWER' });
    expect(refusal(refused)).toEqual([409, 'LIMIT_REACHED']);

    const folder = await mainDb().sharedFolder.findUniqueOrThrow({ where: { publicId: id } });
    const others = await mainDb().user.findMany({
      where: { publicId: { notIn: [owner.id, guest.id] } },
      take: 50,
    });
    // Enough accounts exist by now in this suite; otherwise the test would prove nothing.
    const needed = 50 - others.length;
    const extra = await Promise.all(
      Array.from({ length: Math.max(0, needed) }, () => createMember(api)),
    );
    const extraRows = await mainDb().user.findMany({
      where: { publicId: { in: extra.map((user) => user.id) } },
    });
    await mainDb().sharedFolderMember.createMany({
      data: [...others, ...extraRows]
        .slice(0, 50)
        .map((user) => ({ folderId: folder.id, userId: user.id, role: 'VIEWER' as const })),
    });
    expect(refusal(await accept(guest, invitation))).toEqual([409, 'LIMIT_REACHED']);
    // It is not used up by that.
    expect(
      await mainDb().sharedFolderInvitation.count({ where: { publicId: invitation.id } }),
    ).toBe(1);
  });
});

describe('a server without a member portal', () => {
  it('offers no sharing', async () => {
    const plain = await startApp({
      features: { serverOcr: true, ai: false, signup: true, sharing: false },
      sharing: { portalOrigin: null },
    });
    const member = await createMember(plain);
    expect(refusal(await member.client.get(LINKS))).toEqual([403, 'FORBIDDEN']);
    expect(refusal(await member.client.get(FOLDERS))).toEqual([403, 'FORBIDDEN']);
    const info = await plain.client.get<{ features: { sharing: boolean } }>('/api/v1/server-info');
    expect(data(info).features.sharing).toBe(false);
    await plain.close();
  });
});

describe('uploads', () => {
  it('change what a link shows', async () => {
    const member = await createMember(api);
    const { id: documentId } = await createDocument(member);
    const { id, secret } = await makeLink(member, [documentId]);
    const visitor = new Visitor(api, id);
    data(await visitor.open(secret));
    const newer = pdf(6000);
    expect((await member.client.uploadPdf(documentId, newer)).status).toBe(200);
    expect((await visitor.file(documentId)).raw.equals(newer)).toBe(true);
  });
});
