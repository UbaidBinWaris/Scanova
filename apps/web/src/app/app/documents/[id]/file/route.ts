import { UuidSchema } from '@scanova/contracts/common';
import type { NextRequest } from 'next/server';
import { getApi } from '@/server/api/instance';
import { streamPdf } from '@/server/download';
import { errorJson, sessionForRoute } from '@/server/route';

/** The document's PDF; [streamPdf] explains the parameters. */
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
  const { context } = signedIn;
  const { documents } = getApi();
  return streamPdf(request, {
    title: async () => {
      const document = await documents.get(context, id.data);
      return document.ok ? { ...document, data: document.data.title } : document;
    },
    file: (variant, signal) => documents.file(context, id.data, variant, signal),
  });
}
