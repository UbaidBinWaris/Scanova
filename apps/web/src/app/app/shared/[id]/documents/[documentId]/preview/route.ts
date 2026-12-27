import { SharedDocumentParamSchema } from '@scanova/contracts/sharing';
import type { NextRequest } from 'next/server';
import { contentDisposition } from '@/lib/filename';
import { getApi } from '@/server/api/instance';
import { streamFile } from '@/server/download';
import { errorJson, sessionForRoute } from '@/server/route';

/** The small picture of the first page of a document in a shared folder. */
export async function GET(
  request: NextRequest,
  { params }: { params: Promise<{ id: string; documentId: string }> },
): Promise<Response> {
  const signedIn = await sessionForRoute('site');
  if (signedIn instanceof Response) {
    return signedIn;
  }
  const path = SharedDocumentParamSchema.safeParse(await params);
  if (!path.success) {
    return errorJson(404, 'NOT_FOUND', 'Not found.');
  }
  const { id, documentId } = path.data;
  const upstream = await getApi().sharedFolders.preview(
    signedIn.context,
    id,
    documentId,
    request.signal,
  );
  return streamFile(upstream, 'image/jpeg', contentDisposition('inline', 'preview', 'jpg'));
}
