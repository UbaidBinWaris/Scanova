import { createRequire } from 'node:module';
import { pathToFileURL } from 'node:url';
import type * as PdfJsModule from 'pdfjs-dist';
import type { OpenPdf } from './unlock-pdf';

/** For tests: the build of pdf.js that runs outside a browser. */
export async function pdfJsForTests(): Promise<OpenPdf> {
  const { resolve } = createRequire(import.meta.url);
  const build = (name: string): string =>
    pathToFileURL(resolve(`pdfjs-dist/legacy/build/${name}`)).href;
  const pdfjs = (await import(/* @vite-ignore */ build('pdf.mjs'))) as typeof PdfJsModule;
  pdfjs.GlobalWorkerOptions.workerSrc = build('pdf.worker.mjs');
  return (data, password) =>
    pdfjs.getDocument({
      data,
      verbosity: pdfjs.VerbosityLevel.ERRORS,
      ...(password === undefined ? {} : { password }),
    }).promise;
}
