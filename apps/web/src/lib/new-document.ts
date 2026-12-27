import { createDocument, deleteDocument } from '@/server/actions/documents';
import { sendUpload } from './send-upload';
import { UploadError, type PreparedUpload } from './upload';

/** Tells the server about a document whose file follows, and gives its id. */
export async function announceDocument(
  upload: PreparedUpload,
  folder: string | null,
): Promise<string> {
  const result = await createDocument({
    id: crypto.randomUUID(),
    title: upload.title,
    pageCount: upload.pageCount,
    capturedAt: upload.capturedAt,
    folder,
  });
  if (!result.ok) {
    throw new UploadError(result.message);
  }
  return result.data.id;
}

/** Stores one document while the person waits for it; nothing of it stays when that fails. */
export async function storeDocument(
  upload: PreparedUpload,
  options: { readonly signal: AbortSignal; readonly onProgress: (share: number) => void },
): Promise<string> {
  const id = await announceDocument(upload, null);
  try {
    await sendUpload(id, upload, options);
    return id;
  } catch (error) {
    // Best effort: what is left behind is hidden, and the server removes it later.
    await deleteDocument(id).catch(() => undefined);
    throw error;
  }
}
