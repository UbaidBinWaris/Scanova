'use client';

import { DocumentListSchema, type Document } from '@scanova/contracts/documents';
import { useInfiniteQuery } from '@tanstack/react-query';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Button, buttonClasses } from '@/components/ui/button';
import { Alert, EmptyState, PageHeader, Skeleton } from '@/components/ui/feedback';
import { Input, Select } from '@/components/ui/field';
import { DocumentIcon, DownloadIcon, SearchIcon, StarIcon, TrashIcon } from '@/components/ui/icons';
import { fetchEnvelope } from '@/lib/client-api';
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
import {
  DOCUMENT_SORTS,
  isDocumentSort,
  sortDocuments,
  sortNeedsAllDocuments,
  type DocumentSort,
} from '@/lib/sorting';
import { DocumentRow } from './document-row';
import { DropZone } from './drop-zone';
import { LibraryViews } from './library-views';
import { UploadButton } from './upload-button';
import { UploadList } from './upload-list';
import { useUploads } from './uploads-provider';

/** Documents per API page: the most the API allows, as the whole list is loaded. */
const API_PAGE = 200;
/** Rows added by "Show more". */
const STEP = 50;
/**
 * Folders, favourites and sorting need the whole list (names are encrypted at rest, so only
 * the browser can group them). It is loaded in the background, up to this many documents.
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

export function DocumentsBrowser(): ReactNode {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const initialQuery = (searchParams.get('q') ?? '').slice(0, 200);
  const initialSort = searchParams.get('sort');

  const [text, setText] = useState(initialQuery);
  const [q, setQ] = useState(initialQuery.trim());
  const [sort, setSort] = useState<DocumentSort>(
    isDocumentSort(initialSort) ? initialSort : 'recent',
  );
  const [view, setView] = useState<LibraryView>(() =>
    parseLibraryView({ view: searchParams.get('view'), folder: searchParams.get('folder') }),
  );
  const [visible, setVisible] = useState(STEP);
  const searchRef = useRef<HTMLInputElement>(null);
  const uploads = useUploads();

  const updateUrl = (nextQ: string, nextSort: DocumentSort, nextView: LibraryView = view): void => {
    const params = new URLSearchParams(libraryViewParams(nextView));
    if (nextQ !== '') {
      params.set('q', nextQ);
    }
    if (nextSort !== 'recent') {
      params.set('sort', nextSort);
    }
    const query = params.toString();
    router.replace(query === '' ? pathname : `${pathname}?${query}`, { scroll: false });
  };

  // Search as the person types, 300 ms after the last key.
  useEffect(() => {
    const timer = window.setTimeout(() => {
      setQ(text.trim());
      setVisible(STEP);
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
    sortNeedsAllDocuments(sort) || view.kind === 'folder' || view.kind === 'favorites';

  useEffect(() => {
    if (loadingMore && !isFetchingNextPage) {
      void fetchNextPage();
    }
  }, [loadingMore, isFetchingNextPage, fetchNextPage]);

  // The row of folders stays as it was while a search or the trash is on screen.
  const current = useMemo(
    () => (inTrash || q !== '' || data === undefined ? null : listFolders(loaded)),
    [inTrash, q, data, loaded],
  );
  const [folders, setFolders] = useState<readonly Folder[]>([]);
  if (current !== null && current !== folders) {
    setFolders(current);
  }

  const sorted = useMemo(
    () => sortDocuments(filterByView(loaded, view), sort),
    [loaded, view, sort],
  );
  const shown = sorted.slice(0, visible);
  const loadingAll = needsAll && loadingMore;

  const openView = (next: LibraryView): void => {
    setView(next);
    setVisible(STEP);
    updateUrl(q, sort, next);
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
        // A folder opened from a link shows up even before the list has reached one of its documents.
        folders={
          view.kind === 'folder' &&
          !folders.some((folder) => isSameView({ kind: 'folder', name: folder.name }, view))
            ? [{ name: view.name, count: sorted.length }, ...folders]
            : folders
        }
        onChange={openView}
      />

      <div className="flex flex-col gap-4 sm:flex-row sm:items-end">
        <div className="flex flex-1 flex-col gap-1.5">
          <label htmlFor="search" className="text-sm font-medium">
            Search
          </label>
          <div className="relative">
            <SearchIcon
              className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-muted-foreground"
              width={18}
              height={18}
            />
            <Input
              ref={searchRef}
              id="search"
              type="search"
              value={text}
              maxLength={200}
              placeholder="Words in titles, tags or text"
              aria-describedby="search-hint"
              className="pl-10"
              onChange={(event) => {
                setText(event.target.value);
              }}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  updateUrl(text.trim(), sort);
                }
              }}
              onBlur={() => {
                updateUrl(text.trim(), sort);
              }}
            />
          </div>
          <p id="search-hint" className="text-xs text-muted-foreground">
            Whole words; every word must appear. Recognised text counts too.
          </p>
        </div>
        <div className="flex flex-col gap-1.5 sm:w-56 sm:pb-[1.375rem]">
          <label htmlFor="sort" className="text-sm font-medium">
            Sort by
          </label>
          <Select
            id="sort"
            value={sort}
            onChange={(event) => {
              const next = isDocumentSort(event.target.value) ? event.target.value : 'recent';
              setSort(next);
              setVisible(STEP);
              updateUrl(q, next);
            }}
          >
            {Object.entries(DOCUMENT_SORTS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
        </div>
      </div>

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
        q === '' && view.kind !== 'all' ? (
          <EmptyView
            view={view}
            onShowAll={() => {
              openView(ALL_DOCUMENTS);
            }}
          />
        ) : q === '' ? (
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
            description={`Nothing contains every word of “${q}”. Check the spelling or search for fewer words.`}
            action={
              <Button
                variant="secondary"
                onClick={() => {
                  setText('');
                  setQ('');
                  updateUrl('', sort);
                  searchRef.current?.focus();
                }}
              >
                Clear search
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
          <ul className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-card">
            {shown.map((document) => (
              <DocumentRow
                key={document.id}
                document={document}
                showFolder={view.kind !== 'folder'}
                search={q}
              />
            ))}
          </ul>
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
        </>
      )}
    </div>
  );
}

const VIEW_TITLES = { all: 'Documents', favorites: 'Favourites', trash: 'Trash' } as const;

/** What an empty folder, favourites list or trash says; always with a way on. */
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
