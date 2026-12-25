import { open, stat } from 'node:fs/promises';
import { join } from 'node:path';
import { runTool } from '../platform/run-tool.js';
import { jpegSize } from './jpeg-size.js';

export interface PreviewRequest {
  /** Plaintext PDF to read. Lives on the tmpfs scratch directory. */
  readonly inputPath: string;
  /** Where to write the JPEG. */
  readonly outputPath: string;
  readonly workDir: string;
  readonly signal: AbortSignal;
}

/** Draws a small picture of a PDF's first page. */
export interface PreviewEngine {
  /** False when the file has no page that can be drawn (locked with a password, damaged). */
  run(request: PreviewRequest): Promise<boolean>;
}

/** The longer side of a preview in pixels: sharp at list size on any screen, about 10 to 40 KB. */
export const PREVIEW_PIXELS = 400;
const JPEG_QUALITY = 80;
/** Resolution of the blank page that is only made to learn its size. */
const PROBE_DPI = 18;
/** Keeps a page the size of a stamp from being blown up. */
const MAX_DPI = 300;
/** Even a 100-megapixel photo takes a few seconds. */
const TIMEOUT_MS = 60_000;

/**
 * Ghostscript, which OCRmyPDF brings along. Two short runs: the first draws the page
 * without its content, which costs next to nothing and tells its size with rotation and
 * crop applied; the second draws it at the resolution that makes it `PREVIEW_PIXELS` long.
 */
export class GhostscriptPreviewEngine implements PreviewEngine {
  /** @param command The Ghostscript executable. Tests point it at a stand-in. */
  public constructor(private readonly command: string = 'gs') {}

  public async run(request: PreviewRequest): Promise<boolean> {
    const probePath = join(request.workDir, 'probe.jpg');
    await this.draw(request, probePath, PROBE_DPI, [
      '-dFILTERIMAGE',
      '-dFILTERTEXT',
      '-dFILTERVECTOR',
    ]);
    const page = await readJpegSize(probePath);
    if (page === null) {
      return false;
    }
    const longer = Math.max(page.width, page.height, 1);
    const dpi = Math.min(MAX_DPI, (PREVIEW_PIXELS * PROBE_DPI) / longer);
    await this.draw(request, request.outputPath, dpi, [
      '-dTextAlphaBits=4',
      '-dGraphicsAlphaBits=4',
      '-dDOINTERPOLATE',
      `-dJPEGQ=${JPEG_QUALITY}`,
    ]);
    return (await readJpegSize(request.outputPath)) !== null;
  }

  private draw(
    request: PreviewRequest,
    outputPath: string,
    dpi: number,
    options: readonly string[],
  ): Promise<void> {
    return runTool(this.command, {
      args: [
        '-q',
        // No file access beyond the input and the output, whatever the PDF asks for.
        '-dSAFER',
        '-dBATCH',
        '-dNOPAUSE',
        '-dNOPROMPT',
        '-dUseCropBox',
        '-dFirstPage=1',
        '-dLastPage=1',
        '-sDEVICE=jpeg',
        ...options,
        `-r${dpi.toFixed(3)}`,
        `-sOutputFile=${outputPath}`,
        request.inputPath,
      ],
      workDir: request.workDir,
      timeoutMs: TIMEOUT_MS,
      signal: request.signal,
    });
  }
}

/** Ghostscript ends with success and writes nothing when it cannot read a PDF. */
async function readJpegSize(path: string): Promise<ReturnType<typeof jpegSize>> {
  const size = await stat(path).then(
    (file) => file.size,
    () => 0,
  );
  if (size === 0) {
    return null;
  }
  const handle = await open(path, 'r');
  try {
    // The frame header comes after the colour tables, well within the first kilobytes.
    const start = Buffer.alloc(Math.min(size, 64 * 1024));
    await handle.read(start, 0, start.length, 0);
    return jpegSize(start);
  } finally {
    await handle.close();
  }
}
