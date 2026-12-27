import type { VisibleDocument } from '@scanova/contracts/sharing';
import type { ReactNode } from 'react';
import { DocumentViewer } from '@/components/documents/document-viewer';
import { buttonClasses } from '@/components/ui/button';
import { DownloadIcon } from '@/components/ui/icons';
import { documentFacts } from '@/lib/sharing';

/** One document of someone else, to read and download: title, facts and pages, nothing more. */
export function VisibleDocumentView({
  document,
  filesUrl,
  detail,
  actions,
}: {
  document: VisibleDocument;
  filesUrl: string;
  detail?: ReactNode;
  actions?: ReactNode;
}): ReactNode {
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-4 lg:flex-row lg:items-start lg:justify-between">
        <div className="flex min-w-0 flex-col gap-2">
          <h1 className="break-words text-2xl font-semibold tracking-tight" dir="auto">
            {document.title}
          </h1>
          <p className="text-sm text-muted-foreground">
            {documentFacts(document)}
            {detail}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <a className={buttonClasses('primary')} href={`${filesUrl}/file?download=1`} download>
            <DownloadIcon width={18} height={18} />
            Download PDF
          </a>
          {document.hasSearchablePdf ? (
            <a
              className={buttonClasses('secondary')}
              href={`${filesUrl}/file?variant=searchable&download=1`}
              download
            >
              Searchable PDF
            </a>
          ) : null}
          {actions}
        </div>
      </div>
      <DocumentViewer
        key={document.id}
        filesUrl={filesUrl}
        title={document.title}
        pages={null}
        hasSearchablePdf={document.hasSearchablePdf}
      />
    </div>
  );
}
