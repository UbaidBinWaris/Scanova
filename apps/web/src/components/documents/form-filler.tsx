'use client';

import { useQueryClient } from '@tanstack/react-query';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { useRouter } from 'next/navigation';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { DiscardDialog } from '@/components/ui/discard-dialog';
import { Alert, ProgressBar, Skeleton } from '@/components/ui/feedback';
import { useToast } from '@/components/ui/toast';
import { useWarnBeforeLeaving } from '@/components/ui/use-warn-before-leaving';
import { cn } from '@/lib/cn';
import { formatBytes, pluralize } from '@/lib/format';
import { documentHref } from '@/lib/library';
import { storeDocument } from '@/lib/new-document';
import { openPdf } from '@/lib/pdf';
import { filledTitle, writeFilledForm } from '@/lib/pdf-form';
import { PATHS } from '@/lib/surface';
import { sha256Hex, UploadError } from '@/lib/upload';
import { FormPage } from './form-page';
import { useUploads } from './uploads-provider';
import { useElementWidth } from './use-element-width';
import { FIT_WIDTH, PageControls, ZoomControls } from './viewer-controls';

type Saving =
  | { readonly step: 'idle' }
  | { readonly step: 'writing' }
  | { readonly step: 'sending'; readonly share: number }
  | { readonly step: 'failed'; readonly message: string };

/**
 * Fills in a PDF's own fields, in the browser. The result is a new document that is still
 * a form; the empty one stays as it is.
 */
export function FormFiller({
  pdf,
  title,
  onClose,
}: {
  pdf: PDFDocumentProxy;
  title: string;
  onClose: () => void;
}): ReactNode {
  const { form, failed, hasPrograms } = useOwnCopy(pdf);
  const [current, setCurrent] = useState(1);
  const [zoom, setZoom] = useState(FIT_WIDTH);
  const [fields, setFields] = useState<{ count: number; required: boolean } | null>(null);
  const [changed, setChanged] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const stage = useRef<HTMLDivElement>(null);
  const width = useElementWidth(stage);
  const { saving, save } = useSaveForm(title);
  const busy = saving.step === 'writing' || saving.step === 'sending';
  const count = pdf.numPages;

  useEffect(() => {
    // The button that opened this is gone: start where the new things are.
    heading.current?.focus();
  }, []);
  useEffect(() => {
    if (form !== null) {
      // Its type says that this can only be null.
      Object.assign(form.annotationStorage, {
        onSetModified: () => {
          setChanged(true);
        },
      });
    }
  }, [form]);
  useWarnBeforeLeaving(changed);

  const go = (page: number): void => {
    setFields(null);
    setCurrent(page);
    stage.current?.scrollIntoView({ block: 'nearest' });
  };

  return (
    <section aria-labelledby="form-filler-title" className="flex flex-col gap-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
        <div className="flex flex-col gap-1">
          <h2
            id="form-filler-title"
            ref={heading}
            tabIndex={-1}
            className="text-xl font-semibold focus-visible:ring-0 focus-visible:ring-offset-0"
          >
            Fill in the form
          </h2>
          <p className="max-w-prose text-sm text-muted-foreground">
            Type into the coloured fields. What you save is a new document; this one stays as it is.
            {hasPrograms
              ? ' This form also has calculations or checks of its own. They do not run here, so look at sums yourself.'
              : null}
          </p>
        </div>
        <div className="flex shrink-0 gap-2">
          <Button
            variant="ghost"
            disabled={busy}
            onClick={() => {
              if (changed) {
                setLeaving(true);
              } else {
                onClose();
              }
            }}
          >
            Cancel
          </Button>
          <Button
            pending={busy}
            disabled={!changed || form === null}
            onClick={() => {
              if (form !== null) {
                void save(form);
              }
            }}
          >
            Save as new document
          </Button>
        </div>
      </div>

      {failed ? <Alert title="The form could not be opened">Go back and try again.</Alert> : null}
      {saving.step === 'failed' ? (
        <Alert title="The form was not saved">{saving.message}</Alert>
      ) : null}
      {busy ? (
        <div className="flex flex-col gap-2">
          <p className="text-sm text-muted-foreground" role="status">
            {saving.step === 'writing' ? 'Writing the new PDF…' : 'Sending it to your server…'}
          </p>
          <ProgressBar
            label="Saving the form"
            value={saving.step === 'sending' ? saving.share * 100 : 0}
          />
        </div>
      ) : null}

      <div className="flex flex-wrap items-center gap-2">
        <PageControls current={current} count={count} onGo={go} />
        <ZoomControls zoom={zoom} onZoom={setZoom} />
        <p className="text-sm text-muted-foreground sm:ml-auto" role="status">
          {fields === null
            ? null
            : fields.count === 0
              ? 'Nothing to fill in on this page'
              : `${pluralize(fields.count, 'field')} on this page${fields.required ? '; those with a thick red border are required' : ''}`}
        </p>
      </div>
      <div
        ref={stage}
        inert={busy}
        className="overflow-auto rounded-lg border border-border bg-surface-low"
      >
        {form === null ? (
          <Skeleton className="h-[32rem] w-full" />
        ) : (
          <div className={cn('flex min-w-full', zoom <= 1 ? 'justify-center' : 'justify-start')}>
            <FormPage
              key={current}
              form={form}
              pageNumber={current}
              cssWidth={Math.floor(width * zoom)}
              onFields={setFields}
            />
          </div>
        )}
      </div>
      {current < count ? (
        <Button
          variant="secondary"
          className="w-fit self-center"
          onClick={() => {
            go(current + 1);
          }}
        >
          Go to page {current + 1}
        </Button>
      ) : null}

      {leaving ? (
        <DiscardDialog
          description="What you filled in is not saved yet."
          onKeep={() => {
            setLeaving(false);
          }}
          onDiscard={onClose}
        />
      ) : null}
    </section>
  );
}

/** What is typed stays in the opened PDF: a copy of its own, so that the viewer's is never touched. */
function useOwnCopy(pdf: PDFDocumentProxy): {
  form: PDFDocumentProxy | null;
  failed: boolean;
  hasPrograms: boolean;
} {
  const [form, setForm] = useState<PDFDocumentProxy | null>(null);
  const [failed, setFailed] = useState(false);
  const [hasPrograms, setHasPrograms] = useState(false);
  useEffect(() => {
    let cancelled = false;
    let copy: PDFDocumentProxy | null = null;
    void (async () => {
      try {
        copy = await openPdf(Uint8Array.from(await pdf.getData()));
        const programs = await copy.hasJSActions();
        if (cancelled) {
          void copy.loadingTask.destroy();
          return;
        }
        setHasPrograms(programs);
        setForm(copy);
      } catch {
        if (!cancelled) {
          setFailed(true);
        }
      }
    })();
    return () => {
      cancelled = true;
      void copy?.loadingTask.destroy();
    };
  }, [pdf]);
  return { form, failed, hasPrograms };
}

function useSaveForm(title: string): {
  saving: Saving;
  save: (form: PDFDocumentProxy) => Promise<void>;
} {
  const [saving, setSaving] = useState<Saving>({ step: 'idle' });
  const { maxBytes } = useUploads();
  const { notify } = useToast();
  const queryClient = useQueryClient();
  const router = useRouter();
  const abort = useRef<AbortController | null>(null);
  useEffect(
    () => () => {
      abort.current?.abort();
    },
    [],
  );

  const save = useCallback(
    async (form: PDFDocumentProxy): Promise<void> => {
      setSaving({ step: 'writing' });
      try {
        const bytes = await writeFilledForm(form, openPdf);
        if (bytes.length > maxBytes) {
          throw new UploadError(
            `The new PDF is too large. Files can be up to ${formatBytes(maxBytes)}.`,
          );
        }
        abort.current = new AbortController();
        setSaving({ step: 'sending', share: 0 });
        const id = await storeDocument(
          {
            title: filledTitle(title),
            pageCount: form.numPages,
            capturedAt: new Date().toISOString(),
            bytes,
            sha256Hex: await sha256Hex(bytes),
          },
          {
            signal: abort.current.signal,
            onProgress: (share) => {
              setSaving({ step: 'sending', share });
            },
          },
        );
        await queryClient.invalidateQueries({ queryKey: ['documents'] });
        notify('Saved as a new document');
        router.push(documentHref(id));
      } catch (error) {
        if (error instanceof UploadError && error.options.sessionEnded === true) {
          window.location.assign(PATHS.site.expired);
          return;
        }
        setSaving({
          step: 'failed',
          message:
            error instanceof UploadError
              ? error.message
              : 'This browser could not write the filled-in PDF. Try it on your phone or in another browser.',
        });
      }
    },
    [title, maxBytes, notify, queryClient, router],
  );
  return { saving, save };
}
