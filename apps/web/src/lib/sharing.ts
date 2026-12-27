import {
  ShareSecretSchema,
  type SharedFolder,
  type SharedFolderAccess,
  type ShareLink,
} from '@scanova/contracts/sharing';
import { formatBytes, pluralize } from './format';

/** The secret of a link or an invitation, from the part of the address after the `#`. Null: not complete. */
export function secretFromHash(hash: string): string | null {
  const secret = ShareSecretSchema.safeParse(hash.replace(/^#/u, ''));
  return secret.success ? secret.data : null;
}

/** What an app link for an invitation looks like; the app reads the address it carries (§5.6). */
export function appInvitationHref(address: string): string {
  return `scanova://join?address=${encodeURIComponent(address)}`;
}

/** "Lease", "Lease and Receipt", "Lease and 3 more". */
export function linkTitle(link: Pick<ShareLink, 'documents'>): string {
  const [first, second, ...rest] = link.documents.map(({ title }) => title);
  if (first === undefined) {
    return 'No documents left';
  }
  if (second === undefined) {
    return first;
  }
  return rest.length === 0 ? `${first} and ${second}` : `${first} and ${rest.length + 1} more`;
}

export function openedText(openCount: number): string {
  return openCount === 0 ? 'Not opened yet' : `Opened ${pluralize(openCount, 'time')}`;
}

/** What someone may do in a shared folder, in a few words. */
export const ACCESS_TEXT: Readonly<Record<SharedFolderAccess, string>> = {
  OWNER: 'Your folder',
  CONTRIBUTOR: 'You can add documents',
  VIEWER: 'You can look at documents',
};

export function canAdd(folder: Pick<SharedFolder, 'access'>): boolean {
  return folder.access !== 'VIEWER';
}

export function documentFacts(document: { pageCount: number; sizeBytes: number | null }): string {
  return `${pluralize(document.pageCount, 'page')} · ${formatBytes(document.sizeBytes)}`;
}

/** Where the files of a document in a shared folder are; its page has the same address. */
export function folderDocumentPath(folderPath: string, documentId: string): string {
  return `${folderPath}/documents/${documentId}`;
}
