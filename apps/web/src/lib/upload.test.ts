import { createHash } from 'node:crypto';
import { describe, expect, it, vi } from 'vitest';
import { imagePdf } from './image-pdf';
import {
  readUploadAnswer,
  sha256Hex,
  titleFromFileName,
  UploadError,
  uploadKind,
  type PreparedUpload,
} from './upload';
import { UploadQueue, type UploadItem, type UploadSteps } from './upload-queue';

describe('choosing files', () => {
  it('takes PDFs and pictures, by type or, where the system has none, by name', () => {
    expect(uploadKind({ name: 'a.pdf', type: 'application/pdf' })).toBe('pdf');
    expect(uploadKind({ name: 'A.PDF', type: '' })).toBe('pdf');
    expect(uploadKind({ name: 'a.jpg', type: 'image/jpeg' })).toBe('picture');
    expect(uploadKind({ name: 'IMG_1.HEIC', type: '' })).toBe('picture');
    expect(uploadKind({ name: 'a.docx', type: 'application/msword' })).toBeNull();
    expect(uploadKind({ name: 'a.svg', type: 'image/svg+xml' })).toBeNull();
    // A folder has neither.
    expect(uploadKind({ name: 'Taxes', type: '' })).toBeNull();
  });

  it('makes a title out of the file name that the API accepts', () => {
    expect(titleFromFileName('Rent  contract.pdf')).toBe('Rent contract');
    expect(titleFromFileName('v1.2 final.PDF')).toBe('v1.2 final');
    expect(titleFromFileName('Zu\u0308rich\u0007.pdf')).toBe('Zürich');
    expect(titleFromFileName('.pdf')).toBe('Document');
    const long = titleFromFileName(`${'😀'.repeat(150)}.pdf`);
    expect(long).toBe('😀'.repeat(100));
  });

  it('computes the checksum the API expects', async () => {
    const bytes = new TextEncoder().encode('%PDF-1.7');
    expect(await sha256Hex(bytes)).toBe(createHash('sha256').update(bytes).digest('hex'));
  });
});

describe('imagePdf', () => {
  it('writes one page around the untouched picture, with a correct table of objects', () => {
    const jpeg = Uint8Array.of(0xff, 0xd8, 0xff, 0x0a, 0x0d, 0xd9);
    const file = imagePdf(jpeg, 3000, 4000);
    const text = Buffer.from(file).toString('latin1');
    expect(text.startsWith('%PDF-1.4\n')).toBe(true);
    // The short side is A4's.
    expect(text).toContain('/MediaBox [0 0 595.28 793.71]');
    expect(text).toContain('/Width 3000 /Height 4000');
    expect(Buffer.from(file).includes(Buffer.from(jpeg))).toBe(true);

    const table = Number(/startxref\n(\d+)\n%%EOF/u.exec(text)?.[1]);
    expect(text.slice(table, table + 4)).toBe('xref');
    const offsets = [...text.slice(table).matchAll(/^(\d{10}) 00000 n $/gmu)].map((match) =>
      Number(match[1]),
    );
    expect(offsets).toHaveLength(5);
    offsets.forEach((offset, index) => {
      expect(text.slice(offset, offset + 7)).toBe(`${index + 1} 0 obj`);
    });
  });
});

const DOCUMENT = {
  id: '6f1d7c1e-2f3a-4b5c-8d9e-0a1b2c3d4e5f',
  title: 'Invoice',
  tags: [],
  folder: null,
  favorite: false,
  private: false,
  note: '',
  reminder: null,
  pageCount: 1,
  sizeBytes: 1024,
  contentSha256: 'a'.repeat(64),
  status: 'READY',
  ocrStatus: 'PENDING',
  hasSearchablePdf: false,
  hasPreview: false,
  capturedAt: '2026-11-16T12:00:00.000Z',
  createdAt: '2026-11-16T12:00:00.000Z',
  updatedAt: '2026-11-16T12:00:00.000Z',
  trashedAt: null,
  deletedAt: null,
  pagesUpdatedAt: null,
};

function failureBody(code: string, message: string): string {
  return JSON.stringify({ data: null, error: { code, message }, meta: { nextCursor: null } });
}

function answerError(status: number, body: string, retryAfter: string | null = null): UploadError {
  try {
    readUploadAnswer(status, body, retryAfter);
  } catch (error) {
    expect(error).toBeInstanceOf(UploadError);
    return error as UploadError;
  }
  throw new Error('expected an UploadError');
}

describe('readUploadAnswer', () => {
  it('gives the stored document', () => {
    const body = JSON.stringify({ data: DOCUMENT, error: null, meta: { nextCursor: null } });
    expect(readUploadAnswer(200, body, null).id).toBe(DOCUMENT.id);
  });

  it('says in words what went wrong, also when something in between answered', () => {
    expect(
      answerError(413, failureBody('QUOTA_EXCEEDED', 'Not enough storage left.')).message,
    ).toBe('Not enough storage left.');
    expect(answerError(413, '').message).toBe('The file is too large.');
    expect(answerError(502, '<html>Bad gateway</html>').message).toBe(
      'Something went wrong. Try again.',
    );
    expect(answerError(200, 'ok').message).toBe('Something went wrong. Try again.');
  });

  it('knows a busy server and a session that has ended', () => {
    const busy = failureBody('RATE_LIMITED', 'Too many attempts.');
    expect(answerError(429, busy, '7').options.retryAfterSeconds).toBe(7);
    expect(answerError(429, busy, 'soon').options.retryAfterSeconds).toBe(10);
    expect(answerError(429, busy, '9999').options.retryAfterSeconds).toBe(60);
    const ended = answerError(401, failureBody('SESSION_REVOKED', 'Signed out.'));
    expect(ended.options.sessionEnded).toBe(true);
  });
});

const PREPARED: PreparedUpload = {
  title: 'Invoice',
  pageCount: 1,
  capturedAt: '2026-11-16T12:00:00.000Z',
  bytes: new Uint8Array(4),
  sha256Hex: 'a'.repeat(64),
};

function files(...names: string[]): File[] {
  return names.map((name) => new File(['x'], name));
}

function setUp(overrides: Partial<UploadSteps> = {}): {
  queue: UploadQueue;
  steps: { [Name in keyof UploadSteps]: ReturnType<typeof vi.fn<UploadSteps[Name]>> };
  settled: () => Promise<readonly UploadItem[]>;
} {
  let documents = 0;
  const steps = {
    prepare: vi.fn<UploadSteps['prepare']>(() => Promise.resolve(PREPARED)),
    create: vi.fn<UploadSteps['create']>(() => {
      documents += 1;
      return Promise.resolve(`document-${documents}`);
    }),
    send: vi.fn<UploadSteps['send']>(() => Promise.resolve()),
    discard: vi.fn<UploadSteps['discard']>(() => Promise.resolve()),
    stored: vi.fn<UploadSteps['stored']>(),
    sessionEnded: vi.fn<UploadSteps['sessionEnded']>(),
    wait: vi.fn<UploadSteps['wait']>(() => Promise.resolve()),
  };
  for (const [name, step] of Object.entries(overrides)) {
    steps[name as keyof UploadSteps].mockImplementation(step as never);
  }
  const queue = new UploadQueue(steps);
  return {
    queue,
    steps,
    settled: async () => {
      await vi.waitFor(() => {
        expect(queue.busy).toBe(false);
      });
      return queue.getItems();
    },
  };
}

describe('UploadQueue', () => {
  it('uploads one file at a time, into the folder that was open', async () => {
    let atOnce = 0;
    let most = 0;
    const { queue, steps, settled } = setUp({
      send: async (_id, _upload, { onProgress }) => {
        atOnce += 1;
        most = Math.max(most, atOnce);
        onProgress(0.5);
        await Promise.resolve();
        atOnce -= 1;
      },
    });
    queue.add(files('a.pdf', 'b.pdf'), 'Taxes');
    queue.add(files('c.pdf'), null);
    const items = await settled();
    expect(items.map((item) => [item.name, item.status, item.documentId])).toEqual([
      ['a.pdf', 'done', 'document-1'],
      ['b.pdf', 'done', 'document-2'],
      ['c.pdf', 'done', 'document-3'],
    ]);
    expect(most).toBe(1);
    expect(steps.create.mock.calls.map(([, folder]) => folder)).toEqual(['Taxes', 'Taxes', null]);
    expect(steps.stored.mock.calls).toEqual([[2], [1], [0]]);
    expect(steps.discard).not.toHaveBeenCalled();
    queue.clearFinished();
    expect(queue.getItems()).toEqual([]);
  });

  it('goes on after a file that cannot be read, and does not offer to try that one again', async () => {
    const { queue, steps, settled } = setUp({
      prepare: (file) =>
        file.name === 'bad.pdf'
          ? Promise.reject(new UploadError('This file is damaged or not a PDF.'))
          : Promise.resolve(PREPARED),
    });
    queue.add(files('bad.pdf', 'good.pdf'), null);
    const [bad, good] = await settled();
    expect(bad).toMatchObject({
      status: 'failed',
      message: 'This file is damaged or not a PDF.',
      canRetry: false,
    });
    expect(good?.status).toBe('done');
    expect(steps.discard).not.toHaveBeenCalled();
  });

  it('removes what is left of a failed upload, and starts afresh when asked again', async () => {
    let online = false;
    const { queue, steps, settled } = setUp({
      send: () =>
        online
          ? Promise.resolve()
          : Promise.reject(new UploadError('The connection was lost. Try again.')),
      // Offline, this fails as well; the upload still counts as failed and nothing more.
      discard: () => Promise.reject(new Error('offline')),
    });
    queue.add(files('a.pdf'), null);
    const [failed] = await settled();
    expect(failed).toMatchObject({ status: 'failed', canRetry: true });
    expect(steps.discard).toHaveBeenCalledWith('document-1');
    online = true;
    queue.retry(failed?.key ?? 0);
    expect(await settled()).toMatchObject([{ status: 'done', documentId: 'document-2' }]);
  });

  it('waits as long as a busy server asks, for the same document', async () => {
    let refusals = 2;
    const { queue, steps, settled } = setUp({
      send: () => {
        refusals -= 1;
        return refusals >= 0
          ? Promise.reject(new UploadError('Busy.', { retryAfterSeconds: 10 }))
          : Promise.resolve();
      },
    });
    queue.add(files('a.pdf'), null);
    expect(await settled()).toMatchObject([{ status: 'done' }]);
    expect(steps.wait.mock.calls).toEqual([[10], [10]]);
    expect(steps.create).toHaveBeenCalledTimes(1);
  });

  it('gives up on a server that stays busy', async () => {
    const { queue, steps, settled } = setUp({
      send: () => Promise.reject(new UploadError('Busy.', { retryAfterSeconds: 10 })),
    });
    queue.add(files('a.pdf'), null);
    expect(await settled()).toMatchObject([{ status: 'failed', message: 'Busy.' }]);
    expect(steps.wait).toHaveBeenCalledTimes(6);
    expect(steps.discard).toHaveBeenCalledTimes(1);
  });

  it('stops a file that is taken out of the list, even while it waits, and goes on with the next', async () => {
    const { queue, steps, settled } = setUp({
      send: (id) =>
        id === 'document-1'
          ? Promise.reject(new UploadError('Busy.', { retryAfterSeconds: 10 }))
          : Promise.resolve(),
      wait: () => new Promise(() => undefined),
    });
    queue.add(files('a.pdf', 'b.pdf', 'c.pdf'), null);
    await vi.waitFor(() => {
      expect(steps.wait).toHaveBeenCalled();
    });
    const [first, second] = queue.getItems();
    queue.remove(first?.key ?? 0);
    queue.remove(second?.key ?? 0);
    expect(await settled()).toMatchObject([{ name: 'c.pdf', status: 'done' }]);
    expect(steps.discard.mock.calls).toEqual([['document-1']]);
    expect(steps.prepare).toHaveBeenCalledTimes(2);
  });

  it('asks for the password of a locked PDF, and goes on with the files after it meanwhile', async () => {
    const { queue, steps, settled } = setUp({
      prepare: (file, password) =>
        file.name === 'a.pdf' && password !== 'blue tree'
          ? Promise.reject(new UploadError('Not the password.', { needsPassword: true }))
          : Promise.resolve(PREPARED),
    });
    queue.add(files('a.pdf', 'b.pdf'), 'Taxes');
    const [locked, other] = await settled();
    expect(locked).toMatchObject({ status: 'locked', message: null, canRetry: false });
    expect(other).toMatchObject({ status: 'done' });
    // The locked one does not hold up the refresh of the list.
    expect(steps.stored.mock.calls).toEqual([[0]]);
    // It is not finished: clearing the list keeps it.
    queue.clearFinished();
    expect(queue.getItems()).toHaveLength(1);

    const key = locked?.key ?? 0;
    queue.unlock(key, 'red tree');
    expect(await settled()).toMatchObject([{ status: 'locked', message: 'Not the password.' }]);
    queue.unlock(key, 'blue tree');
    expect(await settled()).toMatchObject([{ status: 'done', documentId: 'document-2' }]);
    expect(steps.create.mock.calls.map(([, folder]) => folder)).toEqual(['Taxes', 'Taxes']);
    expect(steps.discard).not.toHaveBeenCalled();
  });

  it('forgets the password after it was used, also when the upload then fails', async () => {
    let sent = 0;
    const { queue, steps, settled } = setUp({
      prepare: (_file, password) =>
        password === undefined
          ? Promise.reject(new UploadError('Locked.', { needsPassword: true }))
          : Promise.resolve(PREPARED),
      send: () => {
        sent += 1;
        return sent === 1 ? Promise.reject(new Error('offline')) : Promise.resolve();
      },
    });
    queue.add(files('a.pdf'), null);
    const key = (await settled())[0]?.key ?? 0;
    queue.unlock(key, 'blue tree');
    const [failed] = await settled();
    expect(failed).toMatchObject({ status: 'failed', canRetry: true });
    expect(JSON.stringify(failed)).not.toContain('blue tree');
    queue.retry(key);
    expect(await settled()).toMatchObject([{ status: 'locked', message: null }]);
    expect(steps.prepare.mock.lastCall?.[1]).toBeUndefined();
  });

  it('sends the person to sign in when the session has ended', async () => {
    const { queue, steps, settled } = setUp({
      send: () => Promise.reject(new UploadError('Signed out.', { sessionEnded: true })),
    });
    queue.add(files('a.pdf'), null);
    await settled();
    expect(steps.sessionEnded).toHaveBeenCalledTimes(1);
  });
});
