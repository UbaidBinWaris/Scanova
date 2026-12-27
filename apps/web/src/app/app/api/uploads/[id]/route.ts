import { UuidSchema } from '@scanova/contracts/common';
import { PdfUploadHeadersSchema, formatPageChanges } from '@scanova/contracts/page-changes';
import type { NextRequest } from 'next/server';
import { isSameOriginRequest } from '@/lib/csrf';
import { getApi } from '@/server/api/instance';
import { getLogger } from '@/server/logger';
import { envelopeJson, errorJson, sessionForRoute } from '@/server/route';
import { NO_CONTENT_POLICY, SECURITY_HEADERS } from '@/server/security-headers';

/**
 * A document's file, straight from the browser to the API: the bytes are passed
 * on as they arrive and never held here.
 *
 * This is the one route the proxy does not see (it would keep the body in memory
 * and cut it off, see `src/proxy.ts`), so everything the proxy does for others is
 * done here: host, origin, session and security headers. The session needs no
 * renewal: the browser announces the document first, or asks for the one it changes, and
 * that call renews it.
 */
export async function PUT(
  request: NextRequest,
  { params }: { params: Promise<{ id: string }> },
): Promise<Response> {
  const response = await receive(request, (await params).id);
  for (const [name, value] of Object.entries(SECURITY_HEADERS)) {
    response.headers.set(name, value);
  }
  response.headers.set('content-security-policy', NO_CONTENT_POLICY);
  return response;
}

async function receive(request: NextRequest, id: string): Promise<Response> {
  const signedIn = await sessionForRoute('site');
  if (signedIn instanceof Response) {
    return signedIn;
  }
  if (!isSameOriginRequest(request.headers, signedIn.info.origin)) {
    getLogger().event('warn', 'request.cross_origin_refused', { surface: 'site' });
    return errorJson(403, 'FORBIDDEN', 'You are not allowed to do this.');
  }
  const documentId = UuidSchema.safeParse(id);
  const file = PdfUploadHeadersSchema.safeParse(Object.fromEntries(request.headers));
  if (!documentId.success || !file.success || request.body === null) {
    return errorJson(400, 'VALIDATION_FAILED', 'The request is not valid.');
  }
  if (request.headers.get('content-type') !== 'application/pdf') {
    return errorJson(415, 'UNSUPPORTED_MEDIA_TYPE', 'Only PDF files are accepted.');
  }
  const baseSha256 = file.data['x-base-sha256'];
  const changes = file.data['x-page-changes'];
  const result = await getApi().documents.upload(signedIn.context, documentId.data, {
    body: request.body,
    contentType: 'application/pdf',
    sizeBytes: file.data['content-length'],
    sha256Hex: file.data['x-content-sha256'],
    madeFrom:
      baseSha256 === undefined || changes === undefined
        ? undefined
        : { sha256Hex: baseSha256, changes: formatPageChanges(changes) },
    signal: request.signal,
  });
  const response = envelopeJson(result);
  if (!result.ok && result.retryAfterSeconds !== undefined) {
    response.headers.set('retry-after', String(result.retryAfterSeconds));
  }
  return response;
}
