import { INVITATION_PATH } from '@scanova/contracts/sharing';
import { PATHS, RECOVER_PATH, SIGN_UP_PATH, type Surface } from './surface';

/** What the proxy does with a request before the app sees it. */
export type RouteDecision =
  | { readonly kind: 'not-found' }
  | { readonly kind: 'redirect'; readonly location: string }
  /** Sign-in, sign-up, "Forgot your password?" and invitations: open to everyone. */
  | { readonly kind: 'public-page' }
  /** A link someone was given, and its files. No session: the visit to the link counts (§5.6). */
  | { readonly kind: 'link' }
  /** Pages behind a session: without one, the browser is sent to sign-in. */
  | { readonly kind: 'protected-page' }
  /** JSON and file routes behind a session: without one, a 401. */
  | { readonly kind: 'protected-data' }
  /** The expired-session route: it inspects the session itself. */
  | { readonly kind: 'session-endpoint' }
  /** Container health check. */
  | { readonly kind: 'health' };

/** The PDF, and the small picture of its first page: of an own document, or one in a shared folder. */
const DOCUMENT_FILE = /^\/app\/(?:shared\/[^/]+\/)?documents\/[^/]+\/(?:file|preview)$/u;
const LINK = /^\/s\/[^/]+(?:\/documents\/[^/]+\/(?:file|preview))?$/u;
const PAGE_ORIGINAL = /^\/app\/documents\/[^/]+\/pages\/[^/]+\/original$/u;

function within(pathname: string, prefix: string): boolean {
  return pathname === prefix || pathname.startsWith(`${prefix}/`);
}

/**
 * Host-based routing: each surface answers only its own paths, so the admin
 * console does not exist on the member host and vice versa.
 */
export function classifyRequest(surface: Surface, pathname: string): RouteDecision {
  if (pathname === '/healthz') {
    return { kind: 'health' };
  }
  const paths = PATHS[surface];
  const other = PATHS[surface === 'site' ? 'admin' : 'site'];
  if (surface === 'admin' && pathname === '/') {
    return { kind: 'redirect', location: paths.root };
  }
  if (surface === 'site' && LINK.test(pathname)) {
    return { kind: 'link' };
  }
  if (!within(pathname, paths.root) || within(pathname, other.root)) {
    return { kind: 'not-found' };
  }
  if (
    within(pathname, paths.signIn) ||
    (surface === 'site' &&
      [RECOVER_PATH, SIGN_UP_PATH, INVITATION_PATH].some((path) => within(pathname, path)))
  ) {
    return { kind: 'public-page' };
  }
  if (pathname === paths.expired) {
    return { kind: 'session-endpoint' };
  }
  if (
    within(pathname, `${paths.root}/api`) ||
    (surface === 'site' && (DOCUMENT_FILE.test(pathname) || PAGE_ORIGINAL.test(pathname)))
  ) {
    return { kind: 'protected-data' };
  }
  return { kind: 'protected-page' };
}
