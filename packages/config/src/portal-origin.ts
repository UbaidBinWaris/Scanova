import { z } from 'zod';
import type { ConfigIssue } from './errors.js';
import { envString } from './parse.js';

/** Host names that may be served over plain HTTP: a development machine only. */
const LOOPBACK_HOST = /^(localhost|127\.0\.0\.1|\[::1\]|[a-z0-9-]+\.localhost)$/u;

const optionalString = envString.optional();

/** Where the member portal is: for the web app, which serves it, and the API, which makes links to it. */
export const portalShape = {
  /** Explicit origin (development). Empty: derived from the edge settings below. */
  WEB_SITE_ORIGIN: optionalString,
  SCANOVA_TLS_MODE: z.enum(['internal', 'acme', 'public']).default('internal'),
  SCANOVA_PUBLIC_URL: optionalString,
  SCANOVA_SITE_HOST: optionalString,
};

/**
 * The portal's address as configured: on the download site's host in `public` TLS mode,
 * otherwise on the one host of `SCANOVA_PUBLIC_URL`. Undefined when there is none.
 */
export function portalAddress(env: {
  readonly WEB_SITE_ORIGIN?: string | undefined;
  readonly SCANOVA_TLS_MODE: 'internal' | 'acme' | 'public';
  readonly SCANOVA_PUBLIC_URL?: string | undefined;
  readonly SCANOVA_SITE_HOST?: string | undefined;
}): string | undefined {
  return (
    env.WEB_SITE_ORIGIN ??
    (env.SCANOVA_TLS_MODE === 'public' ? hostOrigin(env.SCANOVA_SITE_HOST) : env.SCANOVA_PUBLIC_URL)
  );
}

export function hostOrigin(host: string | undefined): string | undefined {
  return host === undefined ? undefined : `https://${host}`;
}

/** An `http(s)://host[:port]` origin; plain HTTP only for loopback development hosts. */
export function parseOrigin(variable: string, value: string, issues: ConfigIssue[]): string | null {
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    issues.push({ variable, message: 'must be an absolute URL such as https://host' });
    return null;
  }
  const secure = url.protocol === 'https:';
  if (!secure && !(url.protocol === 'http:' && LOOPBACK_HOST.test(url.hostname))) {
    issues.push({ variable, message: 'must use https (plain http only for localhost)' });
    return null;
  }
  return url.origin;
}
