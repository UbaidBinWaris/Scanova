import { getApi } from '@/server/api/instance';
import { envelopeJson, sessionForRoute } from '@/server/route';

/** The shared folders the member is in, for the browser (React Query). */
export async function GET(): Promise<Response> {
  const signedIn = await sessionForRoute('site');
  if (signedIn instanceof Response) {
    return signedIn;
  }
  return envelopeJson(await getApi().sharedFolders.list(signedIn.context));
}
