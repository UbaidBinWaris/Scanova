import { SharedDocumentParamSchema } from '@scanova/contracts/sharing';
import type { NextRequest } from 'next/server';
import { getApi } from '@/server/api/instance';
import { streamPdf, titleOf } from '@/server/download';
import { errorJson, sessionForRoute } from '@/server/route';

/** The PDF of a document in a shared folder; [streamPdf] explains the parameters. */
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
  const { context } = signedIn;
  const { id, documentId } = path.data;
  const { sharedFolders } = getApi();
  return streamPdf(request, {
    title: async () =>
      titleOf(await sharedFolders.documents(context, id), documentId, (documents) => documents),
    file: (variant, signal) => sharedFolders.file(context, id, documentId, variant, signal),
  });
}
