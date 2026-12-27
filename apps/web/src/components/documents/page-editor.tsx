'use client';

import {
  MAX_PAGE_CHANGES_LENGTH,
  formatPageChanges,
  type KeptPage,
} from '@scanova/contracts/page-changes';
import { useQueryClient } from '@tanstack/react-query';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { useRouter } from 'next/navigation';
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type DragEvent,
  type FormEvent,
  type ReactNode,
} from 'react';
import { BarButton } from '@/components/ui/bar-button';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { DiscardDialog } from '@/components/ui/discard-dialog';
import { Alert, ProgressBar } from '@/components/ui/feedback';
import { Field, fieldAria, Input } from '@/components/ui/field';
import {
  ChevronLeftIcon,
  ChevronRightIcon,
  ListIcon,
  TrashIcon,
  TurnLeftIcon,
  TurnRightIcon,
  UndoIcon,
} from '@/components/ui/icons';
import { useToast } from '@/components/ui/toast';
import { useWarnBeforeLeaving } from '@/components/ui/use-warn-before-leaving';
import { cn } from '@/lib/cn';
import { formatBytes, pluralize } from '@/lib/format';
import {
  describeLoss,
  describePage,
  isUntouched,
  movePagesTo,
  placeOfDrop,
  removePages,
  shiftPages,
  turnPages,
  untouchedPages,
  type PageOrder,
} from '@/lib/page-edits';
import { openPdf } from '@/lib/pdf';
import { sendUpload } from '@/lib/send-upload';
import { PATHS } from '@/lib/surface';
import { sha256Hex, UploadError } from '@/lib/upload';
import { currentDocument } from '@/server/actions/documents';
import { PageCanvas } from './page-canvas';
import { useUploads } from './uploads-provider';
import { useNearViewport } from './use-element-width';

const THUMBNAIL_WIDTH = 128;
const THUMBNAIL_HEIGHT = 168;

type Saving =
  | { readonly step: 'idle' }
  | { readonly step: 'writing' }
  | { readonly step: 'sending'; readonly share: number }
  | { readonly step: 'failed'; readonly message: string; readonly changed: boolean };

/**
 * Turns, reorders and deletes the pages of a document. Nothing changes until "Save
 * changes": then the browser writes the new PDF and sends it, and the server changes the
 * page list (recipes, originals) in the same moment.
 */
export function PageEditor({
  documentId,
  pdf,
  hasOriginals,
  onClose,
}: {
  documentId: string;
  pdf: PDFDocumentProxy;
  /** Some pages have their camera photo on the server: it goes with a deleted page. */
  hasOriginals: boolean;
  /** `true` when the document was changed, or turned out to be another one by now. */
  onClose: (reload: boolean) => void;
}): ReactNode {
  const count = pdf.numPages;
  const [pages, setPages] = useState<PageOrder>(() => untouchedPages(count));
  const [past, setPast] = useState<readonly PageOrder[]>([]);
  const [chosen, setChosen] = useState<ReadonlySet<number>>(new Set());
  const [open, setOpen] = useState<'move' | 'delete' | 'leave' | null>(null);
  const [spoken, setSpoken] = useState('');
  const [dropPlace, setDropPlace] = useState<number | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const { saving, save } = useSavePages(documentId, pdf, onClose);
  const busy = saving.step === 'writing' || saving.step === 'sending';
  const untouched = isUntouched(pages, count);
  const loss = describeLoss(pages, count);
  const none = chosen.size === 0;
  const chosenPages = pluralize(chosen.size, 'page');

  useEffect(() => {
    // The button that opened this is gone: start where the new things are.
    heading.current?.focus();
  }, []);
  useWarnBeforeLeaving(!untouched);

  const change = (next: PageOrder, says: string): void => {
    setPast([...past, pages]);
    setPages(next);
    setSpoken(says);
  };
  const undo = (): void => {
    const before = past.at(-1);
    if (before !== undefined) {
      setPages(before);
      setPast(past.slice(0, -1));
      setSpoken('Undone');
    }
  };
  const placesOf = (order: PageOrder): string =>
    order.flatMap(({ from }, index) => (chosen.has(from) ? [index + 1] : [])).join(', ');
  const move = (next: PageOrder): void => {
    change(next, `Moved to place ${placesOf(next)}`);
  };
  const toggle = (from: number): void => {
    const next = new Set(chosen);
    if (!next.delete(from)) {
      next.add(from);
    }
    setChosen(next);
  };

  const onDragStart = (event: DragEvent, from: number): void => {
    if (!chosen.has(from)) {
      setChosen(new Set([from]));
    }
    event.dataTransfer.effectAllowed = 'move';
    event.dataTransfer.setData('text/plain', '');
  };
  const onDragOver = (event: DragEvent, place: number): void => {
    // Files from outside are not pages.
    if (none || event.dataTransfer.types.includes('Files')) {
      return;
    }
    event.preventDefault();
    const card = event.currentTarget.getBoundingClientRect();
    setDropPlace(event.clientX > card.left + card.width / 2 ? place + 1 : place);
  };
  const onDrop = (event: DragEvent): void => {
    if (dropPlace === null) {
      return;
    }
    event.preventDefault();
    move(movePagesTo(pages, chosen, placeOfDrop(pages, chosen, dropPlace)));
    setDropPlace(null);
  };

  return (
    <section aria-labelledby="page-editor-title" className="flex flex-col gap-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
        <div className="flex flex-col gap-1">
          <h2
            id="page-editor-title"
            ref={heading}
            tabIndex={-1}
            className="text-xl font-semibold focus-visible:ring-0 focus-visible:ring-offset-0"
          >
            Edit pages
          </h2>
          <p className="max-w-prose text-sm text-muted-foreground">
            Choose one or more pages, then turn, move or delete them. With a mouse you can also drag
            pages to their new place. Nothing changes until you save.
          </p>
        </div>
        <div className="flex shrink-0 gap-2">
          <Button
            variant="ghost"
            disabled={busy}
            onClick={() => {
              if (untouched) {
                onClose(false);
              } else {
                setOpen('leave');
              }
            }}
          >
            Cancel
          </Button>
          <Button
            pending={busy}
            disabled={untouched}
            onClick={() => {
              if (loss === null) {
                void save(pages);
              } else {
                setOpen('delete');
              }
            }}
          >
            Save changes
          </Button>
        </div>
      </div>

      {saving.step === 'failed' ? (
        <Alert title="The changes were not saved">
          <p>{saving.message}</p>
          {saving.changed ? (
            <Button
              variant="secondary"
              size="sm"
              className="mt-2 w-fit"
              onClick={() => {
                onClose(true);
              }}
            >
              Open it again
            </Button>
          ) : null}
        </Alert>
      ) : null}
      {busy ? (
        <div className="flex flex-col gap-2">
          <p className="text-sm text-muted-foreground" role="status">
            {saving.step === 'writing' ? 'Writing the new PDF…' : 'Sending it to your server…'}
          </p>
          <ProgressBar
            label="Saving the pages"
            value={saving.step === 'sending' ? saving.share * 100 : 0}
          />
        </div>
      ) : null}

      <ol
        aria-label="Pages in their new order"
        className="grid grid-cols-[repeat(auto-fill,minmax(9rem,1fr))] gap-4"
        onDragLeave={(event) => {
          if (!event.currentTarget.contains(event.relatedTarget as Node | null)) {
            setDropPlace(null);
          }
        }}
        onDrop={onDrop}
      >
        {pages.map((page, index) => (
          <PageCard
            key={page.from}
            pdf={pdf}
            page={page}
            place={index + 1}
            chosen={chosen.has(page.from)}
            disabled={busy}
            drop={
              dropPlace === index
                ? 'before'
                : dropPlace === pages.length && index === pages.length - 1
                  ? 'after'
                  : null
            }
            onToggle={() => {
              toggle(page.from);
            }}
            onDragStart={(event) => {
              onDragStart(event, page.from);
            }}
            onDragOver={(event) => {
              onDragOver(event, index);
            }}
            onDragEnd={() => {
              setDropPlace(null);
            }}
          />
        ))}
      </ol>
      <p className="sr-only" role="status" aria-live="polite">
        {spoken}
      </p>

      <div
        role="toolbar"
        aria-label="Change the chosen pages"
        data-bottom-bar=""
        className="sticky bottom-4 z-30 flex flex-col gap-2 rounded-lg border border-outline bg-surface-high p-2 shadow-lg md:flex-row md:items-center md:justify-between"
      >
        <div className="flex items-center justify-between gap-2 pl-2 md:justify-start">
          <p className="text-sm font-medium" aria-live="polite">
            {none ? 'No page chosen' : `${chosenPages} chosen`}
          </p>
          <Button
            variant="ghost"
            size="sm"
            disabled={busy}
            onClick={() => {
              setChosen(
                chosen.size === pages.length ? new Set() : new Set(pages.map(({ from }) => from)),
              );
            }}
          >
            {chosen.size === pages.length ? 'Choose none' : 'Choose all'}
          </Button>
        </div>
        <div className="flex gap-1">
          <BarButton
            icon={<TurnLeftIcon width={18} height={18} />}
            label="Left"
            aria-label="Turn left"
            disabled={none || busy}
            onClick={() => {
              change(turnPages(pages, chosen, -1), `Turned ${chosenPages} left`);
            }}
          />
          <BarButton
            icon={<TurnRightIcon width={18} height={18} />}
            label="Right"
            aria-label="Turn right"
            disabled={none || busy}
            onClick={() => {
              change(turnPages(pages, chosen, 1), `Turned ${chosenPages} right`);
            }}
          />
          <BarButton
            icon={<ChevronLeftIcon width={18} height={18} />}
            label="Earlier"
            aria-label="Move earlier"
            disabled={none || busy}
            onClick={() => {
              move(shiftPages(pages, chosen, -1));
            }}
          />
          <BarButton
            icon={<ChevronRightIcon width={18} height={18} />}
            label="Later"
            aria-label="Move later"
            disabled={none || busy}
            onClick={() => {
              move(shiftPages(pages, chosen, 1));
            }}
          />
          <BarButton
            icon={<ListIcon width={18} height={18} />}
            label="Place"
            aria-label="Move to a place"
            disabled={none || busy}
            onClick={() => {
              setOpen('move');
            }}
          />
          <BarButton
            icon={<TrashIcon width={18} height={18} />}
            label="Delete"
            aria-label="Delete the chosen pages"
            variant="danger"
            disabled={none || busy || chosen.size === pages.length}
            onClick={() => {
              const left = removePages(pages, chosen);
              change(left, `Deleted ${chosenPages}. ${pluralize(left.length, 'page')} left`);
              setChosen(new Set());
            }}
          />
          <BarButton
            icon={<UndoIcon width={18} height={18} />}
            label="Undo"
            disabled={past.length === 0 || busy}
            onClick={undo}
          />
        </div>
      </div>
      {chosen.size === pages.length ? (
        <p className="text-sm text-muted-foreground">
          A document keeps at least one page. To delete all of it, move the document to the trash.
        </p>
      ) : null}

      {open === 'move' ? (
        <MoveToPlaceDialog
          chosenPages={chosenPages}
          last={pages.length - chosen.size + 1}
          onClose={() => {
            setOpen(null);
          }}
          onMove={(place) => {
            move(movePagesTo(pages, chosen, place - 1));
            setOpen(null);
          }}
        />
      ) : null}
      {open === 'delete' && loss !== null ? (
        <Dialog
          open
          onClose={() => {
            setOpen(null);
          }}
          title={`Delete ${loss} for good?`}
          description={
            hasOriginals
              ? 'What you delete disappears from this document on every device, together with the original photo. This cannot be undone.'
              : 'What you delete disappears from this document on every device. This cannot be undone.'
          }
          footer={
            <>
              <Button
                variant="ghost"
                onClick={() => {
                  setOpen(null);
                }}
              >
                Go back
              </Button>
              <Button
                variant="destructive"
                onClick={() => {
                  setOpen(null);
                  void save(pages);
                }}
              >
                Delete and save
              </Button>
            </>
          }
        />
      ) : null}
      {open === 'leave' ? (
        <DiscardDialog
          description="The document stays as it was."
          onKeep={() => {
            setOpen(null);
          }}
          onDiscard={() => {
            onClose(false);
          }}
        />
      ) : null}
    </section>
  );
}

function PageCard({
  pdf,
  page,
  place,
  chosen,
  disabled,
  drop,
  onToggle,
  onDragStart,
  onDragOver,
  onDragEnd,
}: {
  pdf: PDFDocumentProxy;
  page: KeptPage;
  place: number;
  chosen: boolean;
  disabled: boolean;
  drop: 'before' | 'after' | null;
  onToggle: () => void;
  onDragStart: (event: DragEvent) => void;
  onDragOver: (event: DragEvent) => void;
  onDragEnd: () => void;
}): ReactNode {
  const ref = useRef<HTMLLIElement>(null);
  const near = useNearViewport(ref);
  return (
    <li ref={ref} className="relative" onDragOver={onDragOver}>
      {drop !== null ? (
        <span
          aria-hidden="true"
          className={cn(
            'absolute inset-y-0 w-1 rounded-full bg-primary',
            drop === 'before' ? '-left-2.5' : '-right-2.5',
          )}
        />
      ) : null}
      <button
        type="button"
        draggable={!disabled}
        disabled={disabled}
        aria-pressed={chosen}
        aria-label={describePage(page, place)}
        onClick={onToggle}
        onDragStart={onDragStart}
        onDragEnd={onDragEnd}
        className={cn(
          'flex w-full flex-col items-center gap-2 rounded-lg border-2 p-2 text-sm',
          chosen
            ? 'border-primary bg-primary-container text-primary-on-container'
            : 'border-transparent bg-surface-low text-muted-foreground hover:border-border',
        )}
      >
        <span className="flex h-44 w-full items-center justify-center overflow-hidden">
          {near ? (
            <PageCanvas
              pdf={pdf}
              pageNumber={page.from}
              turn={page.turn}
              cssWidth={THUMBNAIL_WIDTH}
              maxHeight={THUMBNAIL_HEIGHT}
              label=""
              className="shadow-sm"
            />
          ) : null}
        </span>
        <span aria-hidden="true" className="flex items-baseline gap-2 tabular-nums">
          <span className="font-medium">{place}</span>
          {page.from === place ? null : <span className="text-xs">was {page.from}</span>}
        </span>
      </button>
    </li>
  );
}

function MoveToPlaceDialog({
  chosenPages,
  last,
  onClose,
  onMove,
}: {
  chosenPages: string;
  last: number;
  onClose: () => void;
  onMove: (place: number) => void;
}): ReactNode {
  const [error, setError] = useState<string | undefined>(undefined);
  const onSubmit = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    const place = Number(new FormData(event.currentTarget).get('place'));
    if (Number.isInteger(place) && place >= 1 && place <= last) {
      onMove(place);
    } else {
      setError(`Enter a number from 1 to ${last}.`);
    }
  };
  return (
    <Dialog open onClose={onClose} title={`Move ${chosenPages}`}>
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        <Field id="page-place" label={`New place (1 to ${last})`} error={error}>
          <Input
            type="number"
            name="place"
            inputMode="numeric"
            min={1}
            max={last}
            defaultValue={1}
            {...fieldAria('page-place', error)}
          />
        </Field>
        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit">Move pages</Button>
        </div>
      </form>
    </Dialog>
  );
}

function useSavePages(
  documentId: string,
  pdf: PDFDocumentProxy,
  onClose: (reload: boolean) => void,
): { saving: Saving; save: (pages: PageOrder) => Promise<void> } {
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
    async (pages: PageOrder): Promise<void> => {
      const failed = (message: string, changed = false): void => {
        setSaving({ step: 'failed', message, changed });
      };
      setSaving({ step: 'writing' });
      try {
        const changes = formatPageChanges({ pageCount: pdf.numPages, pages });
        if (changes.length > MAX_PAGE_CHANGES_LENGTH) {
          failed('These are too many changes at once. Undo some, save, and go on from there.');
          return;
        }
        const file = Uint8Array.from(await pdf.getData());
        const madeFrom = await sha256Hex(file);
        // Asked first: it is quick, and it renews the session for the upload.
        const current = await currentDocument(documentId);
        if (!current.ok) {
          failed(current.message);
          return;
        }
        if (current.data.contentSha256 !== madeFrom) {
          failed('This document was changed in the meantime, on a phone or in another tab.', true);
          return;
        }
        const [{ rearrangedPdf }, { turnPicture }] = await Promise.all([
          import('@/lib/rearrange-pdf'),
          import('@/lib/turn-picture'),
        ]);
        const bytes = await rearrangedPdf(pdf, file, pages, { open: openPdf, turnPicture });
        if (bytes.length > maxBytes) {
          failed(`The new PDF is too large. Files can be up to ${formatBytes(maxBytes)}.`);
          return;
        }
        abort.current = new AbortController();
        setSaving({ step: 'sending', share: 0 });
        await sendUpload(
          documentId,
          { bytes, sha256Hex: await sha256Hex(bytes), madeFrom: { sha256Hex: madeFrom, changes } },
          {
            signal: abort.current.signal,
            onProgress: (share) => {
              setSaving({ step: 'sending', share });
            },
          },
        );
        await queryClient.invalidateQueries({ queryKey: ['documents'] });
        notify('Pages saved');
        router.refresh();
        onClose(true);
      } catch (error) {
        if (error instanceof UploadError) {
          if (error.options.sessionEnded === true) {
            window.location.assign(PATHS.site.expired);
            return;
          }
          failed(error.message, error.options.documentChanged === true);
        } else {
          failed('This browser could not write the new PDF. Your document is unchanged.');
        }
      }
    },
    [documentId, pdf, maxBytes, notify, queryClient, router, onClose],
  );
  return { saving, save };
}
