import { subscribe } from 'node:diagnostics_channel';
import type { Server } from 'node:http';

/** As long as the API gives a request (apps/api/src/bootstrap.ts). */
export const REQUEST_TIMEOUT_MS = 30 * 60_000;

/**
 * Node.js ends every request that has not arrived completely after five minutes,
 * which cuts off a large file on a slow connection. Next.js creates the server
 * itself and has no setting for this, so it is changed on the server as soon as a
 * request (the health check, at the latest) shows which one it is. Headers keep
 * their own, short limit.
 */
export function allowLongUploads(): void {
  subscribe('http.server.request.start', (message) => {
    const { server } = message as { server: Server };
    if (server.requestTimeout !== 0 && server.requestTimeout < REQUEST_TIMEOUT_MS) {
      server.requestTimeout = REQUEST_TIMEOUT_MS;
    }
  });
}
