import type { Document } from '@scanova/contracts/documents';
import { readUploadAnswer, UploadError, type OutgoingFile } from './upload';

/** Sends the file. XMLHttpRequest, because `fetch` cannot tell how much has been sent. */
export function sendUpload(
  documentId: string,
  upload: OutgoingFile,
  options: { readonly signal: AbortSignal; readonly onProgress: (share: number) => void },
): Promise<Document> {
  return new Promise((resolve, reject) => {
    const request = new XMLHttpRequest();
    const abort = (): void => {
      request.abort();
    };
    const settle = (action: () => void): void => {
      options.signal.removeEventListener('abort', abort);
      action();
    };
    request.open('PUT', `/app/api/uploads/${documentId}`);
    request.setRequestHeader('content-type', 'application/pdf');
    request.setRequestHeader('x-content-sha256', upload.sha256Hex);
    if (upload.madeFrom !== undefined) {
      request.setRequestHeader('x-base-sha256', upload.madeFrom.sha256Hex);
      request.setRequestHeader('x-page-changes', upload.madeFrom.changes);
    }
    request.upload.addEventListener('progress', (event) => {
      options.onProgress(event.loaded / upload.bytes.length);
    });
    request.addEventListener('load', () => {
      settle(() => {
        try {
          resolve(
            readUploadAnswer(
              request.status,
              request.responseText,
              request.getResponseHeader('retry-after'),
            ),
          );
        } catch (error) {
          reject(
            error instanceof Error ? error : new UploadError('Something went wrong. Try again.'),
          );
        }
      });
    });
    request.addEventListener('error', () => {
      settle(() => {
        reject(new UploadError('The connection was lost. Try again.'));
      });
    });
    request.addEventListener('abort', () => {
      settle(() => {
        reject(new UploadError('Cancelled.'));
      });
    });
    options.signal.addEventListener('abort', abort);
    if (options.signal.aborted) {
      reject(new UploadError('Cancelled.'));
      return;
    }
    request.send(upload.bytes);
  });
}
