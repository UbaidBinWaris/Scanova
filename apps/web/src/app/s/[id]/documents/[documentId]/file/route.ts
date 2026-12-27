import { SharedDocumentParamSchema } from '@scanova/contracts/sharing';
import type { NextRequest } from 'next/server';
import { getApi } from '@/server/api/instance';
import { streamPdf, titleOf } from '@/server/download';
import { errorJson, visitForRoute } from '@/server/route';

/** The PDF of a document someone was sent a link to; [streamPdf] explains the parameters. */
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
  const { visits } = getApi();
  return streamPdf(request, {
    title: async () =>
      titleOf(await visits.view(context, id), documentId, ({ documents }) => documents),
    file: (variant, signal) => visits.file(context, id, documentId, variant, signal),
  });
}
