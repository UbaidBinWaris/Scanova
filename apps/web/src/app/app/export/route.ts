import { NextResponse, type NextRequest } from 'next/server';
import { contentDisposition } from '@/lib/filename';
import { PATHS } from '@/lib/surface';
import { getApi } from '@/server/api/instance';
import { streamFile } from '@/server/download';
import { SESSION_ENDED_CODES } from '@/server/guard';
import { getLogger } from '@/server/logger';
import { sessionForRoute } from '@/server/route';

/**
 * Everything in the account as one ZIP. It is opened by a link, so a failure goes back to
 * the account page, which says what happened, rather than showing the browser some JSON.
 */
export async function GET(request: NextRequest): Promise<Response> {
  const signedIn = await sessionForRoute('site');
  if (signedIn instanceof Response) {
    return signedIn;
  }
  const upstream = await getApi().me.export(signedIn.context, request.signal);
  if (upstream instanceof Response) {
    const day = new Date().toISOString().slice(0, 10);
    return streamFile(
      upstream,
      'application/zip',
      contentDisposition('attachment', `Scanova ${day}`, 'zip'),
    );
  }
  const back = (path: string): Response =>
    NextResponse.redirect(new URL(path, signedIn.info.origin), 303);
  if (SESSION_ENDED_CODES.has(upstream.code)) {
    return back(PATHS.site.expired);
  }
  if (upstream.code === 'RATE_LIMITED') {
    return back('/app/account?export=busy');
  }
  getLogger().event('warn', 'export.api_failed', { code: upstream.code, status: upstream.status });
  return back('/app/account?export=failed');
}
