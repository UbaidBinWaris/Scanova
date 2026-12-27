import { getApi } from '@/server/api/instance';
import { envelopeJson, sessionForRoute } from '@/server/route';

/** The member's links that work, for the browser (React Query). */
export async function GET(): Promise<Response> {
  const signedIn = await sessionForRoute('site');
  if (signedIn instanceof Response) {
    return signedIn;
  }
  return envelopeJson(await getApi().links.list(signedIn.context));
}
