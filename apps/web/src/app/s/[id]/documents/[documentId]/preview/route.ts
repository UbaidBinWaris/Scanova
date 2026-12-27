import { SharedDocumentParamSchema } from '@scanova/contracts/sharing';
import type { NextRequest } from 'next/server';
import { contentDisposition } from '@/lib/filename';
import { getApi } from '@/server/api/instance';
import { streamFile } from '@/server/download';
import { errorJson, visitForRoute } from '@/server/route';

/** The small picture of the first page of a document someone was sent a link to. */
export async function GET(
  request: NextRequest,
  { params }: { params: Promise<{ id: string; documentId: string }> },
): Promise<Response> {
  const context = await visitForRoute();
  if (context instanceof Response) {
    return context;
  }
  const path = SharedDocumentParamSchema.safeParse(await params);
  if (!path.success) {
    return errorJson(404, 'NOT_FOUND', 'Not found.');
  }
  const { id, documentId } = path.data;
  const upstream = await getApi().visits.preview(context, id, documentId, request.signal);
  return streamFile(upstream, 'image/jpeg', contentDisposition('inline', 'preview', 'jpg'));
}
