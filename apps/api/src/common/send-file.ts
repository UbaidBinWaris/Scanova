import { StreamableFile } from '@nestjs/common';
import type { FastifyReply } from 'fastify';
import type { OpenedFile } from '../documents/documents.service.js';

/** A stored PDF or photo as the answer: never cached by anyone, with its checksum. */
export function sendFile(
  reply: FastifyReply,
  file: OpenedFile,
  type: 'application/pdf' | 'image/jpeg',
): StreamableFile {
  void reply.header('cache-control', 'private, no-store');
  void reply.header('etag', `"${file.sha256Hex}"`);
  void reply.header('x-content-sha256', file.sha256Hex);
  return new StreamableFile(file.stream, { type, length: file.sizeBytes });
}

export function sendPdf(reply: FastifyReply, file: OpenedFile): StreamableFile {
  return sendFile(reply, file, 'application/pdf');
}

/** The small picture of a first page, for lists. */
export function sendPreview(reply: FastifyReply, file: OpenedFile): StreamableFile {
  void reply.header('cache-control', 'private, no-store');
  return new StreamableFile(file.stream, { type: 'image/jpeg', length: file.sizeBytes });
}
