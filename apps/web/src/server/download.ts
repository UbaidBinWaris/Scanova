import 'server-only';
import { FileVariantQuerySchema } from '@scanova/contracts/documents';
import type { NextRequest } from 'next/server';
import { contentDisposition } from '@/lib/filename';
import type { ApiFailure, ApiResult } from './api/client';
import { envelopeJson, errorJson } from './route';

/**
 * Passes a file from the API to the browser as a stream: nothing is buffered
 * or written to disk here. The answer is private and never cached.
 */
export function streamFile(
  upstream: Response | ApiFailure,
  contentType: 'application/pdf' | 'application/zip' | 'image/jpeg',
  disposition: string,
): Response {
  if (!(upstream instanceof Response)) {
    return envelopeJson(upstream);
  }
  const headers = new Headers({
    'content-type': contentType,
    'content-disposition': disposition,
    'cache-control': 'private, no-store',
    'x-content-type-options': 'nosniff',
  });
  for (const name of ['content-length', 'etag', 'x-content-sha256']) {
    const value = upstream.headers.get(name);
    if (value !== null) {
      headers.set(name, value);
    }
  }
  return new Response(upstream.body, { status: 200, headers });
}

/** Where a PDF comes from: an own document, one in a shared folder, or one of a link. */
export interface PdfSource {
  /** Only asked for when the file is saved, to name it. */
  title(): Promise<ApiResult<string>>;
  file(variant: 'original' | 'searchable', signal: AbortSignal): Promise<Response | ApiFailure>;
}

/**
 * Answers a request for a PDF: `?variant=searchable` for the server's OCR copy,
 * `?download=1` to save it under the document's title.
 */
export async function streamPdf(request: NextRequest, source: PdfSource): Promise<Response> {
  const query = FileVariantQuerySchema.safeParse({
    variant: request.nextUrl.searchParams.get('variant') ?? undefined,
  });
  if (!query.success) {
    return errorJson(404, 'NOT_FOUND', 'Not found.');
  }
  const { variant } = query.data;
  let disposition = contentDisposition('inline', 'document', 'pdf');
  if (request.nextUrl.searchParams.get('download') === '1') {
    const title = await source.title();
    if (!title.ok) {
      return envelopeJson(title);
    }
    const suffix = variant === 'searchable' ? ' (searchable)' : '';
    disposition = contentDisposition('attachment', `${title.data}${suffix}`, 'pdf');
  }
  return streamFile(await source.file(variant, request.signal), 'application/pdf', disposition);
}

/** The title of one document in a longer answer, or NOT_FOUND when it is not in there. */
export function titleOf<Answer>(
  result: ApiResult<Answer>,
  documentId: string,
  documents: (answer: Answer) => readonly { readonly id: string; readonly title: string }[],
): ApiResult<string> {
  if (!result.ok) {
    return result;
  }
  const found = documents(result.data).find(({ id }) => id === documentId);
  return found === undefined
    ? { ok: false, status: 404, code: 'NOT_FOUND', message: 'Not found.' }
    : { ...result, data: found.title };
}
