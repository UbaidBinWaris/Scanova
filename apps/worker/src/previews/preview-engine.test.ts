import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ToolError } from '../platform/run-tool.js';
import { jpegSize } from './jpeg-size.js';
import { GhostscriptPreviewEngine, type PreviewRequest } from './preview-engine.js';

let dir: string;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), 'scanova-preview-engine-'));
});

afterEach(() => {
  rmSync(dir, { recursive: true, force: true });
});

/** The start of a JPEG: a table the reader has to step over, then the frame header. */
function jpegStart(width: number, height: number): Buffer {
  const table = Buffer.from([0xff, 0xdb, 0x00, 0x04, 0x01, 0x02]);
  const frame = Buffer.from([0xff, 0xc0, 0x00, 0x0b, 0x08, 0, 0, 0, 0, 0x03, 0x01]);
  frame.writeUInt16BE(height, 5);
  frame.writeUInt16BE(width, 7);
  return Buffer.concat([Buffer.from([0xff, 0xd8]), table, frame]);
}

function request(): PreviewRequest {
  return {
    inputPath: join(dir, 'input.pdf'),
    outputPath: join(dir, 'preview.jpg'),
    workDir: dir,
    signal: new AbortController().signal,
  };
}

/** Records every call, and answers like Ghostscript: a page of the given size for each. */
function standIn(page: Buffer | null, script: string = ''): string {
  const path = join(dir, 'fake-gs');
  if (page !== null) {
    writeFileSync(join(dir, 'page.bin'), page);
  }
  writeFileSync(
    path,
    `#!/bin/sh
printf '%s\\n' "$@" '--' >> "$TMPDIR/calls.txt"
${script}
for argument in "$@"; do
  case "$argument" in
    -sOutputFile=*) [ -f "$TMPDIR/page.bin" ] && cp "$TMPDIR/page.bin" "\${argument#-sOutputFile=}" ;;
  esac
done
exit 0
`,
  );
  chmodSync(path, 0o755);
  return path;
}

function calls(): string[][] {
  return readFileSync(join(dir, 'calls.txt'), 'utf8')
    .split('--\n')
    .filter((call) => call !== '')
    .map((call) => call.trim().split('\n'));
}

describe('GhostscriptPreviewEngine', () => {
  it('measures the empty page first, then draws it with its longer side at 400 pixels', async () => {
    // An A4 page at 18 dots per inch.
    const engine = new GhostscriptPreviewEngine(standIn(jpegStart(149, 210)));
    expect(await engine.run(request())).toBe(true);
    const [probe, draw] = calls();
    expect(probe).toEqual(
      expect.arrayContaining(['-dFILTERIMAGE', '-dFILTERTEXT', '-dFILTERVECTOR', '-r18.000']),
    );
    expect(draw).toEqual(expect.arrayContaining(['-r34.286', join(dir, 'input.pdf')]));
    expect(draw).not.toContain('-dFILTERIMAGE');
    for (const call of [probe, draw]) {
      expect(call).toEqual(expect.arrayContaining(['-dSAFER', '-dFirstPage=1', '-dLastPage=1']));
    }
  });

  it('does not blow up a page the size of a stamp', async () => {
    await new GhostscriptPreviewEngine(standIn(jpegStart(6, 4))).run(request());
    expect(calls()[1]).toContain('-r300.000');
  });

  it('says so when there is nothing to draw: Ghostscript succeeds without writing a file', async () => {
    const engine = new GhostscriptPreviewEngine(standIn(null));
    expect(await engine.run(request())).toBe(false);
    expect(calls()).toHaveLength(1);
    expect(existsSync(join(dir, 'preview.jpg'))).toBe(false);
  });

  it('reports a crash by its exit code only', async () => {
    const engine = new GhostscriptPreviewEngine(
      standIn(null, 'echo "secret document words" >&2; exit 3'),
    );
    const error = await engine.run(request()).catch((caught: unknown) => caught);
    expect(error).toBeInstanceOf(ToolError);
    expect((error as ToolError).code).toBe('EXIT_3');
    expect((error as ToolError).message).not.toContain('secret');
  });
});

describe('jpegSize', () => {
  it('reads width and height, stepping over tables', () => {
    expect(jpegSize(jpegStart(282, 400))).toEqual({ width: 282, height: 400 });
  });

  it('answers null for anything that is not a complete JPEG header', () => {
    const start = jpegStart(282, 400);
    for (const bytes of [
      Buffer.alloc(0),
      Buffer.from('%PDF-1.7'),
      start.subarray(0, 10),
      Buffer.from([0xff, 0xd8, 0x00, 0x00, 0x00, 0x00]),
    ]) {
      expect(jpegSize(bytes)).toBeNull();
    }
  });
});
