import 'server-only';
import { VISIT_HEADER, VisitHeadersSchema, type LinkVisit } from '@scanova/contracts/sharing';
import { cookies } from 'next/headers';
import { linkPath } from '@/lib/surface';
import type { CallContext } from '../api/client';
import type { RequestInfo } from '../request';

export interface VisitCookieAttributes {
  readonly httpOnly: true;
  readonly secure: boolean;
  readonly sameSite: 'strict';
  readonly path: string;
  readonly expires: Date;
}

/**
 * Someone's visit to a link (§5.6). The path is the link's own page, so the browser keeps
 * visits to different links apart and never sends one to the member portal. That rules out
 * the `__Host-` prefix; `__Secure-` still means: set over HTTPS only.
 */
export function visitCookieName(secure: boolean): string {
  return secure ? '__Secure-scanova-link' : 'scanova-link';
}

/** SameSite=Strict: no other page can make a browser that has opened a link load from it. */
export function visitCookieAttributes(
  linkId: string,
  visit: LinkVisit,
  secure: boolean,
): VisitCookieAttributes {
  return {
    httpOnly: true,
    secure,
    sameSite: 'strict',
    path: linkPath(linkId),
    expires: new Date(visit.expiresAt),
  };
}

/** What API calls for this visitor carry, or null when this browser has not opened the link. */
export async function visitContext(info: RequestInfo): Promise<CallContext | null> {
  const value = (await cookies()).get(visitCookieName(info.secure))?.value;
  const token = VisitHeadersSchema.safeParse({ [VISIT_HEADER]: value });
  return token.success ? { visitToken: token.data[VISIT_HEADER], clientIp: info.clientIp } : null;
}

/** Only in server actions: Next.js cannot set cookies while rendering. */
export async function writeVisit(
  linkId: string,
  visit: LinkVisit,
  info: RequestInfo,
): Promise<void> {
  (await cookies()).set(
    visitCookieName(info.secure),
    visit.token,
    visitCookieAttributes(linkId, visit, info.secure),
  );
}
