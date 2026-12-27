'use client';

import type { FolderDocument } from '@scanova/contracts/sharing';
import type { ReactNode } from 'react';
import { UploadList } from '@/components/documents/upload-list';
import { Button } from '@/components/ui/button';
import { DocumentIcon } from '@/components/ui/icons';
import { useSaveCopy } from './use-save-copy';

/** Saves a copy in the member's own library, and shows how far it is. */
export function SaveCopyButton({
  document,
  filesUrl,
}: {
  document: FolderDocument;
  filesUrl: string;
}): ReactNode {
  const { fetching, save } = useSaveCopy();
  return (
    <>
      <Button
        variant="secondary"
        pending={fetching !== null}
        onClick={() => void save(document, filesUrl)}
      >
        <DocumentIcon width={18} height={18} />
        Save to my documents
      </Button>
      <div className="w-full">
        <UploadList />
      </div>
    </>
  );
}
