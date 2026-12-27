import type { FieldBinding } from './hierarchy.js';

/**
 * Every encrypted database field and what it is bound to (§5.3). The table,
 * column and row id go into the associated data of the ciphertext, so a value
 * cannot be moved to another column or row and still decrypt. Row ids are public
 * UUIDs. This list is the single definition used by the API and the worker.
 *
 * Under a user's PROFILE key: e-mail, name, device names, the key of their authenticator app,
 * the names of the shared folders they own and the secrets of their links.
 * Under a key derived from a DOCUMENT key: title, tags, folder, note, reminder, OCR text
 * and page recipes.
 * Under the system AUDIT key: audit payloads.
 */
export const FIELDS = {
  userEmail: (userId: string): FieldBinding => ({
    table: 'users',
    column: 'email_enc',
    rowId: userId,
  }),
  userName: (userId: string): FieldBinding => ({
    table: 'users',
    column: 'name_enc',
    rowId: userId,
  }),
  userTwoStepKey: (userId: string): FieldBinding => ({
    table: 'users',
    column: 'two_step_key_enc',
    rowId: userId,
  }),
  sessionDeviceName: (sessionId: string): FieldBinding => ({
    table: 'sessions',
    column: 'device_name_enc',
    rowId: sessionId,
  }),
  sessionDeviceModel: (sessionId: string): FieldBinding => ({
    table: 'sessions',
    column: 'device_model_enc',
    rowId: sessionId,
  }),
  documentTitle: (documentId: string): FieldBinding => ({
    table: 'documents',
    column: 'title_enc',
    rowId: documentId,
  }),
  documentTags: (documentId: string): FieldBinding => ({
    table: 'documents',
    column: 'tags_enc',
    rowId: documentId,
  }),
  documentFolder: (documentId: string): FieldBinding => ({
    table: 'documents',
    column: 'folder_enc',
    rowId: documentId,
  }),
  documentNote: (documentId: string): FieldBinding => ({
    table: 'documents',
    column: 'note_enc',
    rowId: documentId,
  }),
  documentReminder: (documentId: string): FieldBinding => ({
    table: 'documents',
    column: 'reminder_enc',
    rowId: documentId,
  }),
  documentText: (documentId: string): FieldBinding => ({
    table: 'document_texts',
    column: 'text_enc',
    rowId: documentId,
  }),
  /**
   * A page's edit recipe. Page ids are unique within their document only; the
   * key (derived from that document's DOCUMENT key) binds the value to the document.
   */
  pageEdit: (pageId: string): FieldBinding => ({
    table: 'document_pages',
    column: 'edit_enc',
    rowId: pageId,
  }),
  shareLinkSecret: (linkId: string): FieldBinding => ({
    table: 'share_links',
    column: 'secret_enc',
    rowId: linkId,
  }),
  sharedFolderName: (folderId: string): FieldBinding => ({
    table: 'shared_folders',
    column: 'name_enc',
    rowId: folderId,
  }),
  auditPayload: (eventId: string): FieldBinding => ({
    table: 'audit_events',
    column: 'payload_enc',
    rowId: eventId,
  }),
} as const;
