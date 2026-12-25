/**
 * Headers on every response of the web app. The edge adds HSTS; the
 * Content-Security-Policy is per response (nonce) and set by the proxy.
 */
export const SECURITY_HEADERS: Readonly<Record<string, string>> = {
  'x-content-type-options': 'nosniff',
  'x-frame-options': 'DENY',
  'referrer-policy': 'no-referrer',
  'cross-origin-opener-policy': 'same-origin',
  'cross-origin-resource-policy': 'same-origin',
  'permissions-policy':
    'camera=(), microphone=(), geolocation=(), payment=(), usb=(), browsing-topics=()',
  // Private pages: never indexed, on either host.
  'x-robots-tag': 'noindex, nofollow',
};

/** The Content-Security-Policy of an answer that is not a page. */
export const NO_CONTENT_POLICY =
  "default-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
