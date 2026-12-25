import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { afterEach, describe, expect, it } from 'vitest';
import { allowLongUploads, REQUEST_TIMEOUT_MS } from './upload-time';

let server: Server | null = null;

afterEach(() => {
  server?.close();
  server = null;
});

async function serve(requestTimeout: number): Promise<Server> {
  const created = createServer({ requestTimeout }, (_request, response) => {
    response.end('ok');
  });
  await new Promise<void>((resolve) => created.listen(0, '127.0.0.1', resolve));
  server = created;
  await fetch(`http://127.0.0.1:${(created.address() as AddressInfo).port}/`);
  return created;
}

describe('allowLongUploads', () => {
  it('gives a request half an hour to arrive, and never shortens a longer limit', async () => {
    allowLongUploads();
    expect((await serve(300_000)).requestTimeout).toBe(REQUEST_TIMEOUT_MS);
    server?.close();
    expect((await serve(0)).requestTimeout).toBe(0);
  });
});
