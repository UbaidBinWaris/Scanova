'use client';

import { DocumentListSchema, type Document } from '@scanova/contracts/documents';
import { useInfiniteQuery } from '@tanstack/react-query';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Button, buttonClasses } from '@/components/ui/button';
import { Alert, EmptyState, PageHeader, Skeleton } from '@/components/ui/feedback';
import {
  BellIcon,
  DocumentIcon,
  DownloadIcon,
  LockIcon,
  SearchIcon,
  StarIcon,
  TrashIcon,
} from '@/components/ui/icons';
import { fetchEnvelope } from '@/lib/client-api';
import {
  NO_FILTER,
  filterDocuments,
  filterParams,
  isFiltering,
  listTags,
  parseFilter,
  type DocumentFilter,
} from '@/lib/filters';
import { formatBytes, pluralize } from '@/lib/format';
import {
  ALL_DOCUMENTS,
  filterByView,
  isSameView,
  libraryViewParams,
  listFolders,
  parseLibraryView,
  previewRefreshInterval,
  type Folder,
  type LibraryView,
} from '@/lib/library';
import { sortByReminder } from '@/lib/reminders';
import {
  isDocumentSort,
  sortDocuments,
  sortNeedsAllDocuments,
  type DocumentSort,
} from '@/lib/sorting';
import { DocumentRow } from './document-row';
import { DropZone } from './drop-zone';
import { LibraryControls } from './library-controls';
import { LibraryViews } from './library-views';
import { SelectionBar } from './selection-bar';
import { UploadButton } from './upload-button';
import { UploadList } from './upload-list';
import { useUploads } from './uploads-provider';

/** Documents per API page: the most the API allows, as the whole list is loaded. */
const API_PAGE = 200;
/** Rows added by "Show more". */
const STEP = 50;
/**
 * Folders, favourites, reminders, filters and sorting need the whole list (it is all encrypted
 * at rest, so only the browser can group it). It is loaded in the background, up to this many documents.
 */
const MAX_LOADED = 5000;

function listUrl(q: string, trashed: boolean, cursor: string | null): string {
  const params = new URLSearchParams({ limit: String(API_PAGE) });
  if (q !== '') {
    params.set('q', q);
  }
  if (trashed) {
    params.set('trashed', 'true');
  }
  if (cursor !== null) {
    params.set('cursor', cursor);
  }
  return `/app/api/documents?${params.toString()}`;
}

/** What the page shows; all of it is in the address, so that "back" and bookmarks work. */
interface Shown {
  readonly q: string;
  readonly view: LibraryView;
  readonly filter: DocumentFilter;
  readonly sort: DocumentSort;
}

function shownParams({ q, view, filter, sort }: Shown): string {
  return new URLSearchParams({
    ...libraryViewParams(view),
    ...(q === '' ? {} : { q }),
    ...filterParams(filter),
    ...(sort === 'recent' ? {} : { sort }),
  }).toString();
}

/** What the row of views and the filters offer, from the whole library. */
interface LibrarySummary {
  readonly folders: readonly Folder[];
  readonly reminders: number;
  readonly tags: ReturnType<typeof listTags>;
}

const NOTHING_YET: LibrarySummary = { folders: [], reminders: 0, tags: { types: [], own: [] } };

/** [privateCount]: how many documents the app keeps in its private folder. They are never listed here. */
export function DocumentsBrowser({ privateCount }: { privateCount: number }): ReactNode {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const [shown, setShown] = useState<Shown>(() => {
    const sort = searchParams.get('sort');
    return {
      q: (searchParams.get('q') ?? '').slice(0, 200).trim(),
      view: parseLibraryView({
        view: searchParams.get('view'),
        folder: searchParams.get('folder'),
      }),
      filter: parseFilter(searchParams),
      sort: isDocumentSort(sort) ? sort : 'recent',
    };
  });
  const { q, view, filter, sort } = shown;
  const [text, setText] = useState(q);
  const [visible, setVisible] = useState(STEP);
  const [ticked, setTicked] = useState<ReadonlySet<string>>(new Set());
  const searchRef = useRef<HTMLInputElement>(null);
  const uploads = useUploads();

  const show = (change: Partial<Shown>): void => {
    const next = { ...shown, ...change };
    setShown(next);
    setVisible(STEP);
    const query = shownParams(next);
    router.replace(query === '' ? pathname : `${pathname}?${query}`, { scroll: false });
  };

  // Search as the person types, 300 ms after the last key.
  useEffect(() => {
    const timer = window.setTimeout(() => {
      const words = text.trim();
      setShown((current) => (current.q === words ? current : { ...current, q: words }));
    }, 300);
    return () => {
      window.clearTimeout(timer);
    };
  }, [text]);

  const inTrash = view.kind === 'trash';
  const query = useInfiniteQuery({
    queryKey: ['documents', inTrash ? 'trash' : 'library', q],
    queryFn: ({ pageParam, signal }) =>
      fetchEnvelope(listUrl(q, inTrash, pageParam), DocumentListSchema, 'site', signal),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
    refetchInterval: ({ state }) => {
      const pages = state.data?.pages ?? [];
      return previewRefreshInterval(
        pages.flatMap((page) => page.data),
        pages.length,
        Date.now(),
      );
    },
  });
  const { data, hasNextPage, isFetchingNextPage, fetchNextPage } = query;

  const loaded = useMemo<Document[]>(
    () =>
      (data?.pages ?? [])
        .flatMap((page) => page.data)
        // Like the app: a scan still uploading from a phone is not shown yet.
        .filter((document) => document.status === 'READY' && document.deletedAt === null),
    [data],
  );
  // Stops at an error (shown below with "Try again") instead of asking over and over.
  const loadingMore = hasNextPage && !query.isError && loaded.length < MAX_LOADED;
  const needsAll =
    sortNeedsAllDocuments(sort) ||
    isFiltering(filter) ||
    (view.kind !== 'all' && view.kind !== 'trash');

  useEffect(() => {
    if (loadingMore && !isFetchingNextPage) {
      void fetchNextPage();
    }
  }, [loadingMore, isFetchingNextPage, fetchNextPage]);

  // The views and the filters stay as they were while a search or the trash is on screen.
  const current = useMemo<LibrarySummary | null>(
    () =>
      inTrash || q !== '' || data === undefined
        ? null
        : {
            folders: listFolders(loaded),
            reminders: loaded.filter((document) => document.reminder !== null).length,
            tags: listTags(loaded),
          },
    [inTrash, q, data, loaded],
  );
  const [summary, setSummary] = useState<LibrarySummary>(NOTHING_YET);
  if (current !== null && current !== summary) {
    setSummary(current);
  }
  const { folders } = summary;

  const sorted = useMemo(() => {
    const matching = filterDocuments(filterByView(loaded, view), filter);
    return view.kind === 'reminders' ? sortByReminder(matching) : sortDocuments(matching, sort);
  }, [loaded, view, filter, sort]);
  // Only what the list has right now: nothing happens to a document that is out of sight.
  const selected = useMemo(
    () => sorted.filter((document) => ticked.has(document.id)),
    [sorted, ticked],
  );
  const loadingAll = needsAll && loadingMore;

  const clearSelection = (): void => {
    setTicked(new Set());
  };
  const openView = (next: LibraryView): void => {
    clearSelection();
    show({ view: next });
  };

  /** New files go into the folder that is open. What is in the trash or a favourite is up to the person. */
  const folder = view.kind === 'folder' ? view.name : null;
  const upload = (files: File[]): void => {
    if (files.length > 0) {
      uploads.queue.add(files, folder);
    }
  };
  const uploadHint = `PDFs and pictures, up to ${formatBytes(uploads.maxBytes)} each.`;

  const countLabel = query.isPending
    ? 'Loading…'
    : `${pluralize(sorted.length, 'document')}${hasNextPage ? ' so far' : ''}${q === '' ? '' : ` matching “${q}”`}`;

  return (
    <div className="flex flex-col gap-6">
      <PageHeader
        title={view.kind === 'folder' ? view.name : VIEW_TITLES[view.kind]}
        description={<span aria-live="polite">{countLabel}</span>}
        actions={<UploadButton onFiles={upload} />}
      />
      <DropZone
        title={
          folder === null ? 'Drop files to upload them' : `Drop files to add them to ${folder}`
        }
        hint={uploadHint}
        onFiles={upload}
      />
      <UploadList />

      <LibraryViews
        view={view}
        reminders={summary.reminders}
        // A folder opened from a link shows up even before the list has reached one of its documents.
        folders={
          view.kind === 'folder' &&
          !folders.some((folder) => isSameView({ kind: 'folder', name: folder.name }, view))
            ? [{ name: view.name, count: sorted.length }, ...folders]
            : folders
        }
        onChange={openView}
      />

      <LibraryControls
        text={text}
        onText={setText}
        onTextDone={() => {
          if (text.trim() !== (searchParams.get('q') ?? '')) {
            show({ q: text.trim() });
          }
        }}
        searchRef={searchRef}
        filter={filter}
        tags={summary.tags}
        onFilter={(next) => {
          show({ filter: next });
        }}
        sort={view.kind === 'reminders' ? null : sort}
        onSort={(next) => {
          show({ sort: next });
        }}
      />

      {query.isPending ? (
        <ListSkeleton />
      ) : query.isError ? (
        <div className="flex flex-col items-start gap-4">
          <Alert title="The documents could not be loaded">{query.error.message}</Alert>
          <Button variant="secondary" onClick={() => void query.refetch()}>
            Try again
          </Button>
        </div>
      ) : sorted.length === 0 && loadingMore ? (
        <ListSkeleton />
      ) : sorted.length === 0 ? (
        q === '' && !isFiltering(filter) && view.kind !== 'all' ? (
          <EmptyView
            view={view}
            onShowAll={() => {
              openView(ALL_DOCUMENTS);
            }}
          />
        ) : q === '' && !isFiltering(filter) ? (
          <EmptyState
            icon={<DocumentIcon />}
            title="No documents yet"
            description={`Upload files from this computer, or drop them anywhere on this page. ${uploadHint} Scans from the Scanova app on your phone appear here too, once you sign in there.`}
            action={
              <a href="/" className={buttonClasses('secondary')}>
                <DownloadIcon width={18} height={18} />
                Get the Android app
              </a>
            }
          />
        ) : (
          <EmptyState
            icon={<SearchIcon />}
            title="No matching documents"
            description={
              isFiltering(filter)
                ? 'Nothing here fits the filters. Choose another type or other dates, or show everything again.'
                : `Nothing contains every word of “${q}”. Check the spelling or search for fewer words.`
            }
            action={
              <Button
                variant="secondary"
                onClick={() => {
                  if (isFiltering(filter)) {
                    show({ filter: NO_FILTER });
                    return;
                  }
                  setText('');
                  show({ q: '' });
                  searchRef.current?.focus();
                }}
              >
                {isFiltering(filter) ? 'Clear filters' : 'Clear search'}
              </Button>
            }
          />
        )
      ) : (
        <>
          {loadingAll ? (
            <Alert tone="info">
              Loading all documents ({pluralize(loaded.length, 'document')} so far)…
            </Alert>
          ) : null}
          <div className="overflow-hidden rounded-lg border border-border bg-card">
            <label className="flex min-h-11 cursor-pointer items-center border-b border-border text-xs text-muted-foreground sm:min-h-9">
              <span className="flex w-11 shrink-0 justify-center">
                <input
                  type="checkbox"
                  className="h-4 w-4 accent-primary"
                  checked={selected.length === sorted.length}
                  ref={(box) => {
                    if (box !== null) {
                      box.indeterminate = selected.length > 0 && selected.length < sorted.length;
                    }
                  }}
                  onChange={(event) => {
                    setTicked(new Set(event.target.checked ? sorted.map(({ id }) => id) : []));
                  }}
                />
              </span>
              Select all {sorted.length.toLocaleString('en-US')}
            </label>
            <ul className="divide-y divide-border">
              {sorted.slice(0, visible).map((document) => (
                <DocumentRow
                  key={document.id}
                  document={document}
                  showFolder={view.kind !== 'folder'}
                  search={q}
                  selected={ticked.has(document.id)}
                  onSelect={(select) => {
                    const next = new Set(ticked);
                    if (select) {
                      next.add(document.id);
                    } else {
                      next.delete(document.id);
                    }
                    setTicked(next);
                  }}
                />
              ))}
            </ul>
          </div>
          {inTrash ? (
            <p className="text-xs text-muted-foreground">
              Documents are deleted for good after a while in the trash. Restore what you want to
              keep.
            </p>
          ) : null}
          {visible < sorted.length ? (
            <div className="flex justify-center">
              <Button
                variant="secondary"
                onClick={() => {
                  setVisible((count) => count + STEP);
                }}
              >
                Show more
              </Button>
            </div>
          ) : null}
          {selected.length > 0 ? (
            <SelectionBar documents={selected} inTrash={inTrash} onClear={clearSelection} />
          ) : null}
        </>
      )}
      {privateCount > 0 && view.kind === 'all' && !query.isPending ? (
        <p className="flex items-center gap-2 text-xs text-muted-foreground">
          <LockIcon width={16} height={16} className="shrink-0" />
          {pluralize(privateCount, 'private document')} not shown here. Private documents open only
          in the app, behind your phone’s lock.
        </p>
      ) : null}
    </div>
  );
}

const VIEW_TITLES = {
  all: 'Documents',
  favorites: 'Favourites',
  reminders: 'Reminders',
  trash: 'Trash',
} as const;

/** What an empty folder, favourites list, list of reminders or trash says; always with a way on. */
function EmptyView({ view, onShowAll }: { view: LibraryView; onShowAll: () => void }): ReactNode {
  const action = (
    <Button variant="secondary" onClick={onShowAll}>
      Show all documents
    </Button>
  );
  if (view.kind === 'trash') {
    return (
      <EmptyState
        icon={<TrashIcon />}
        title="The trash is empty"
        description="Documents you move to the trash wait here, so you can change your mind."
        action={action}
      />
    );
  }
  if (view.kind === 'favorites') {
    return (
      <EmptyState
        icon={<StarIcon />}
        title="No favourites yet"
        description="Mark a document with the star and it is always one click away."
        action={action}
      />
    );
  }
  if (view.kind === 'reminders') {
    return (
      <EmptyState
        icon={<BellIcon />}
        title="No reminders"
        description="Open a document and choose Add reminder: when a bill is due, or a passport runs out."
        action={action}
      />
    );
  }
  return (
    <EmptyState
      icon={<DocumentIcon />}
      title="Nothing in this folder"
      description="Open a document and choose Move to file it here."
      action={action}
    />
  );
}

function ListSkeleton(): ReactNode {
  return (
    <div className="flex flex-col gap-2" aria-busy="true" aria-label="Loading documents">
      {Array.from({ length: 6 }, (_, index) => (
        <Skeleton key={index} className="h-20 w-full" />
      ))}
    </div>
  );
}
