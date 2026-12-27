import { UploadError, type PreparedUpload } from './upload';

/** `locked`: a PDF that waits for its password; the files after it go on meanwhile. */
export type UploadStatus = 'waiting' | 'preparing' | 'sending' | 'locked' | 'done' | 'failed';

/** One chosen file, as the list of uploads shows it. */
export interface UploadItem {
  readonly key: number;
  readonly name: string;
  readonly status: UploadStatus;
  /** 0 to 1, while the file is being sent. */
  readonly share: number;
  /** Why it failed, or why it is still locked after a password was typed. */
  readonly message: string | null;
  /** It failed on the way, not because of what is in the file: another try can help. */
  readonly canRetry: boolean;
  /** Once it is stored. */
  readonly documentId: string | null;
}

/** What an upload consists of; the browser's parts are passed in, so the order of things can be tested. */
export interface UploadSteps {
  /** Rejects with `needsPassword` when the file is locked and [password] is missing or wrong. */
  prepare(file: File, password?: string): Promise<PreparedUpload>;
  /** Announces the document and gives its id. */
  create(upload: PreparedUpload, folder: string | null): Promise<string>;
  send(
    documentId: string,
    upload: PreparedUpload,
    options: { readonly signal: AbortSignal; readonly onProgress: (share: number) => void },
  ): Promise<unknown>;
  /** Removes a document whose file never arrived completely. */
  discard(documentId: string): Promise<void>;
  /** A file is stored; `remaining` more are on their way. */
  stored(remaining: number): void;
  sessionEnded(): void;
  wait(seconds: number): Promise<void>;
}

interface Job {
  readonly file: File;
  readonly folder: string | null;
  readonly abort: AbortController;
  /** Typed for a locked PDF; used once and then forgotten. */
  readonly password?: string;
}

/** How often a busy server is asked again before the upload counts as failed. */
const MAX_BUSY_RETRIES = 6;

/**
 * Uploads files one after another: the server allows two at a time for each person,
 * and their phone may be syncing. Lives outside React, so uploads go on while the
 * person looks at something else in the app.
 */
export class UploadQueue {
  private items: readonly UploadItem[] = [];
  private readonly jobs = new Map<number, Job>();
  private readonly listeners = new Set<() => void>();
  private nextKey = 1;
  private running = false;

  public constructor(private readonly steps: UploadSteps) {}

  public readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  };

  public readonly getItems = (): readonly UploadItem[] => this.items;

  /** Whether leaving the page now would lose something. */
  public get busy(): boolean {
    return this.running;
  }

  public add(files: readonly File[], folder: string | null): void {
    const added = files.map((file): UploadItem => {
      const key = this.nextKey;
      this.nextKey += 1;
      this.jobs.set(key, { file, folder, abort: new AbortController() });
      return waiting(key, file.name);
    });
    this.setItems([...this.items, ...added]);
    void this.run();
  }

  /** Takes a file out of the list; one that is being sent is stopped and removed from the server. */
  public remove(key: number): void {
    this.jobs.get(key)?.abort.abort();
    this.jobs.delete(key);
    this.setItems(this.items.filter((item) => item.key !== key));
  }

  public retry(key: number): void {
    const job = this.jobs.get(key);
    if (job === undefined || this.find(key)?.canRetry !== true) {
      return;
    }
    this.jobs.set(key, { ...job, abort: new AbortController() });
    this.update(key, waiting(key, job.file.name));
    void this.run();
  }

  /** Tries a locked PDF with the password that was typed for it. */
  public unlock(key: number, password: string): void {
    const job = this.jobs.get(key);
    if (job === undefined || this.find(key)?.status !== 'locked') {
      return;
    }
    this.jobs.set(key, { ...job, password });
    this.update(key, waiting(key, job.file.name));
    void this.run();
  }

  /** Empties the list of everything that is finished, well or not. */
  public clearFinished(): void {
    for (const item of this.items) {
      if (isFinished(item)) {
        this.jobs.delete(item.key);
      }
    }
    this.setItems(this.items.filter((item) => !isFinished(item)));
  }

  private async run(): Promise<void> {
    if (this.running) {
      return;
    }
    this.running = true;
    try {
      let next = this.nextWaiting();
      while (next !== undefined) {
        await this.upload(next.key);
        next = this.nextWaiting();
      }
    } finally {
      this.running = false;
    }
  }

  private async upload(key: number): Promise<void> {
    const job = this.jobs.get(key);
    if (job === undefined) {
      return;
    }
    const { password, ...withoutIt } = job;
    this.jobs.set(key, withoutIt);
    const { signal } = job.abort;
    let prepared: PreparedUpload | null = null;
    let documentId: string | null = null;
    try {
      this.update(key, { status: 'preparing' });
      prepared = await this.steps.prepare(job.file, password);
      if (signal.aborted) {
        return;
      }
      documentId = await this.steps.create(prepared, job.folder);
      await this.send(key, documentId, prepared, signal);
      // The file itself is not needed any more; it may be large.
      this.jobs.delete(key);
      this.update(key, { status: 'done', share: 1, documentId });
      this.steps.stored(this.items.filter(isOnItsWay).length);
    } catch (error) {
      if (documentId !== null) {
        // Best effort: what is left behind is hidden, and the server removes it later.
        await this.steps.discard(documentId).catch(() => undefined);
      }
      if (signal.aborted) {
        return;
      }
      if (error instanceof UploadError && error.options.needsPassword === true) {
        this.update(key, {
          status: 'locked',
          message: password === undefined ? null : error.message,
        });
        return;
      }
      this.update(key, {
        status: 'failed',
        share: 0,
        message: error instanceof UploadError ? error.message : 'Something went wrong. Try again.',
        canRetry: prepared !== null,
      });
      if (error instanceof UploadError && error.options.sessionEnded === true) {
        this.steps.sessionEnded();
      }
    }
  }

  private async send(
    key: number,
    documentId: string,
    prepared: PreparedUpload,
    signal: AbortSignal,
  ): Promise<void> {
    for (let attempt = 0; ; attempt += 1) {
      if (signal.aborted) {
        throw new UploadError('Cancelled.');
      }
      this.update(key, { status: 'sending', share: 0 });
      try {
        await this.steps.send(documentId, prepared, {
          signal,
          onProgress: (share) => {
            this.update(key, { share: Math.min(1, share) });
          },
        });
        return;
      } catch (error) {
        const pause = error instanceof UploadError ? error.options.retryAfterSeconds : undefined;
        if (pause === undefined || attempt >= MAX_BUSY_RETRIES) {
          throw error;
        }
        await Promise.race([this.steps.wait(pause), aborted(signal)]);
      }
    }
  }

  private nextWaiting(): UploadItem | undefined {
    return this.items.find((item) => item.status === 'waiting');
  }

  private find(key: number): UploadItem | undefined {
    return this.items.find((item) => item.key === key);
  }

  private update(key: number, change: Partial<UploadItem>): void {
    this.setItems(this.items.map((item) => (item.key === key ? { ...item, ...change } : item)));
  }

  private setItems(items: readonly UploadItem[]): void {
    this.items = items;
    for (const listener of this.listeners) {
      listener();
    }
  }
}

function aborted(signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    signal.addEventListener(
      'abort',
      () => {
        resolve();
      },
      { once: true },
    );
  });
}

export function isFinished(item: UploadItem): boolean {
  return item.status === 'done' || item.status === 'failed';
}

/** Goes on by itself, unlike a locked PDF, which waits for the person. */
export function isOnItsWay(item: UploadItem): boolean {
  return !isFinished(item) && item.status !== 'locked';
}

function waiting(key: number, name: string): UploadItem {
  return {
    key,
    name,
    status: 'waiting',
    share: 0,
    message: null,
    canRetry: false,
    documentId: null,
  };
}
