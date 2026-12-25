import { UuidSchema } from '@scanova/contracts/common';
import type { NextRequest } from 'next/server';
import { contentDisposition } from '@/lib/filename';
import { getApi } from '@/server/api/instance';
import { streamFile } from '@/server/download';
import { errorJson, sessionForRoute } from '@/server/route';

/** The small picture of a document's first page, for the list. */
export async function GET(
  request: NextRequest,
  { params }: { params: Promise<{ id: string }> },
): Promise<Response> {
  const signedIn = await sessionForRoute('site');
  if (signedIn instanceof Response) {
    return signedIn;
  }
  const id = UuidSchema.safeParse((await params).id);
  if (!id.success) {
    return errorJson(404, 'NOT_FOUND', 'Not found.');
  }
  const upstream = await getApi().documents.preview(signedIn.context, id.data, request.signal);
  return streamFile(upstream, 'image/jpeg', contentDisposition('inline', 'preview', 'jpg'));
}
