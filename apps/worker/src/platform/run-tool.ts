import { spawn } from 'node:child_process';

/** The tool failed. Carries the exit code only: its output could quote the document. */
export class ToolError extends Error {
  public readonly code: string;

  public constructor(code: string) {
    super(`A document tool failed (${code}).`);
    this.name = 'ToolError';
    this.code = code;
  }
}

export interface ToolRun {
  readonly args: readonly string[];
  /** The job's scratch directory (tmpfs): working directory, home, cache and temporary files. */
  readonly workDir: string;
  readonly timeoutMs: number;
  readonly signal: AbortSignal;
}

// A fixed search path: a tool must not depend on (or inherit) the worker's environment.
const TOOL_PATH = '/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin';

/**
 * Runs a program that reads a user's PDF, as a child process.
 *
 * - Arguments are passed as an array; no shell is involved.
 * - The child gets a minimal environment. Its temporary files, home and cache all
 *   point at the job's scratch directory, which is on tmpfs: plaintext never touches
 *   a persistent disk, and the worker's root filesystem can be read-only.
 * - Nothing of its output is kept or logged.
 */
export function runTool(command: string, run: ToolRun): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    const child = spawn(command, [...run.args], {
      cwd: run.workDir,
      env: {
        PATH: TOOL_PATH,
        HOME: run.workDir,
        TMPDIR: run.workDir,
        XDG_CACHE_HOME: run.workDir,
        LANG: 'C.UTF-8',
        OMP_THREAD_LIMIT: '1',
      },
      stdio: 'ignore',
      signal: run.signal,
      timeout: run.timeoutMs,
      killSignal: 'SIGKILL',
    });
    child.on('error', (error) => {
      const code = (error as { code?: unknown }).code;
      reject(new ToolError(typeof code === 'string' ? code : 'SPAWN_FAILED'));
    });
    child.on('close', (exitCode, signal) => {
      if (exitCode === 0) {
        resolve();
      } else {
        reject(new ToolError(signal === null ? `EXIT_${exitCode}` : `SIGNAL_${signal}`));
      }
    });
  });
}
