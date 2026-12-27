import { z } from 'zod';
import { readEnvSource, type EnvSource, type EnvSourceOptions } from './env-source.js';
import { ConfigError, type ConfigIssue } from './errors.js';
import { auditShape, runtimeShape, toRuntime } from './fragments.js';
import { envInt, envSecret, envString, parseEnvWith } from './parse.js';
import { hostOrigin, parseOrigin, portalAddress, portalShape } from './portal-origin.js';
import type { WebConfig } from './sections.js';

const optionalString = envString.optional();

const webShape = {
  ...runtimeShape,
  /** The API on the private network (Compose pins http://api:3000). Never the public edge. */
  WEB_API_URL: z.url().default('http://127.0.0.1:3000'),
  WEB_SERVICE_TOKEN: envSecret(32),
  /** Key material of the encrypted session cookie. */
  WEB_COOKIE_SECRET: envSecret(32),
  /** The API's own limit, so the browser can refuse a larger file before sending it. */
  MAX_UPLOAD_BYTES: envInt(1).default(104_857_600),
  ...auditShape,
  ...portalShape,
  /** Explicit origin (development). Empty: derived from SCANOVA_ADMIN_HOST. */
  WEB_ADMIN_ORIGIN: optionalString,
  SCANOVA_ADMIN_HOST: optionalString,
};

/**
 * Configuration of the Next.js web app (docs/ARCHITECTURE.md §12).
 *
 * The member portal is served on the download site's host in `public` TLS
 * mode, otherwise on the one host of `SCANOVA_PUBLIC_URL`. The admin console
 * exists only where it has a host of its own (`SCANOVA_ADMIN_HOST`, public mode).
 */
export function parseWebConfig(source: EnvSource): WebConfig {
  const env = parseEnvWith('web', webShape, source);
  const issues: ConfigIssue[] = [];

  const siteOrigin = resolveOrigin('WEB_SITE_ORIGIN', portalAddress(env), issues);
  const adminOrigin =
    env.WEB_ADMIN_ORIGIN !== undefined || env.SCANOVA_TLS_MODE === 'public'
      ? resolveOrigin(
          'WEB_ADMIN_ORIGIN',
          env.WEB_ADMIN_ORIGIN ?? hostOrigin(env.SCANOVA_ADMIN_HOST),
          issues,
        )
      : null;

  if (siteOrigin !== null && adminOrigin !== null && siteOrigin === adminOrigin) {
    issues.push({
      variable: 'WEB_ADMIN_ORIGIN',
      message: 'must be a different host from the member portal',
    });
  }
  if (issues.length > 0 || siteOrigin === null) {
    throw new ConfigError('web', issues);
  }

  return {
    runtime: toRuntime(env),
    apiUrl: env.WEB_API_URL.replace(/\/+$/u, ''),
    serviceToken: env.WEB_SERVICE_TOKEN,
    cookieSecret: env.WEB_COOKIE_SECRET,
    maxUploadBytes: env.MAX_UPLOAD_BYTES,
    auditRetentionDays: env.AUDIT_RETENTION_DAYS,
    siteOrigin,
    adminOrigin,
  };
}

export function loadWebConfig(options?: EnvSourceOptions): WebConfig {
  return parseWebConfig(readEnvSource(options));
}

function resolveOrigin(
  variable: string,
  value: string | undefined,
  issues: ConfigIssue[],
): string | null {
  if (value === undefined) {
    issues.push({
      variable,
      message:
        variable === 'WEB_SITE_ORIGIN'
          ? 'is required: set it, SCANOVA_SITE_HOST (public mode) or SCANOVA_PUBLIC_URL'
          : 'is required: set it or SCANOVA_ADMIN_HOST (public mode)',
    });
    return null;
  }
  return parseOrigin(variable, value, issues);
}
