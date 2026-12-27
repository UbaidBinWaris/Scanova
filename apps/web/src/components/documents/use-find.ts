'use client';

import type { PDFDocumentProxy } from 'pdfjs-dist';
import { useEffect, useRef, useState } from 'react';
import { openPdf } from '@/lib/pdf';
import { readPdfText } from '@/lib/pdf-text';
import {
  findText,
  firstMatchFrom,
  foldQuery,
  type SearchablePage,
  type TextMatch,
} from '@/lib/text-search';

/** Long enough not to search for every letter typed, short enough to feel immediate. */
const TYPING_PAUSE_MS = 200;

export type FindState =
  | { readonly status: 'idle' }
  | { readonly status: 'searching' }
  /** The text of the document could not be loaded. */
  | { readonly status: 'failed' }
  /** Nothing has been recognised in the document, so there is nothing to search. */
  | { readonly status: 'no-text' }
  | { readonly status: 'done'; readonly matches: readonly TextMatch[]; readonly position: number };

interface Result {
  readonly query: string;
  readonly state: FindState;
}

const NOTHING_YET: Result = { query: '', state: { status: 'idle' } };

export interface Find {
  readonly query: string;
  readonly state: FindState;
  readonly setQuery: (query: string) => void;
  /** Goes to the next match (1) or the previous one (-1), round and round. Tries again after a failure. */
  readonly step: (by: 1 | -1) => void;
}

/**
 * Finds words in the open document. The text is read once, at the first search: from
 * the server's searchable copy when there is one (scans have no text of their own),
 * otherwise from the PDF on screen. Both have the same pages.
 */
export function useFind({
  filesUrl,
  pdf,
  hasSearchablePdf,
  initialQuery,
  page,
  onShowPage,
}: {
  /** Where the document's files are, as for the viewer. */
  filesUrl: string;
  pdf: PDFDocumentProxy;
  hasSearchablePdf: boolean;
  /** Words to look for right away; dropped without a word when they are not in the text. */
  initialQuery: string;
  /** The page on screen: a new search starts here. */
  page: number;
  onShowPage: (page: number) => void;
}): Find {
  const [query, setQuery] = useState(initialQuery);
  const [result, setResult] = useState<Result>(NOTHING_YET);
  const [attempt, setAttempt] = useState(0);
  const textRef = useRef<Promise<SearchablePage[]> | null>(null);
  /** Still looking for the words the document was opened with, not for something typed here. */
  const quietRef = useRef(true);
  const latest = useRef({ page, onShowPage });
  useEffect(() => {
    latest.current = { page, onShowPage };
  });

  useEffect(() => {
    return () => {
      textRef.current = null;
    };
  }, [filesUrl, pdf]);

  useEffect(() => {
    if (foldQuery(query) === '') {
      return;
    }
    let superseded = false;
    const search = async (): Promise<void> => {
      let state: FindState;
      try {
        textRef.current ??= readText(filesUrl, pdf, hasSearchablePdf);
        const pages = await textRef.current;
        const matches = findText(pages, query);
        state = pages.every((entry) => entry.text.trim() === '')
          ? { status: 'no-text' }
          : { status: 'done', matches, position: firstMatchFrom(matches, latest.current.page) };
      } catch {
        // The next search tries again.
        textRef.current = null;
        state = { status: 'failed' };
      }
      if (superseded) {
        return;
      }
      const match = state.status === 'done' ? state.matches[state.position] : undefined;
      const quiet = quietRef.current;
      quietRef.current = false;
      if (match === undefined && quiet) {
        // The document was found by its title or a tag: nothing to report.
        setQuery('');
        return;
      }
      setResult({ query, state });
      if (match !== undefined) {
        latest.current.onShowPage(match.page);
      }
    };
    const timer = window.setTimeout(() => void search(), TYPING_PAUSE_MS);
    return () => {
      superseded = true;
      window.clearTimeout(timer);
    };
  }, [filesUrl, pdf, hasSearchablePdf, query, attempt]);

  const state: FindState =
    foldQuery(query) === ''
      ? { status: 'idle' }
      : result.query === query
        ? result.state
        : { status: 'searching' };

  return {
    query,
    state,
    setQuery: (next) => {
      quietRef.current = false;
      setQuery(next);
    },
    step: (by) => {
      if (state.status === 'failed') {
        setResult(NOTHING_YET);
        setAttempt((value) => value + 1);
      }
      if (state.status !== 'done' || state.matches.length === 0) {
        return;
      }
      const position = (state.position + by + state.matches.length) % state.matches.length;
      setResult({ query, state: { ...state, position } });
      const match = state.matches[position];
      if (match !== undefined) {
        onShowPage(match.page);
      }
    },
  };
}

async function readText(
  filesUrl: string,
  pdf: PDFDocumentProxy,
  hasSearchablePdf: boolean,
): Promise<SearchablePage[]> {
  if (!hasSearchablePdf) {
    return readPdfText(pdf);
  }
  const response = await fetch(`${filesUrl}/file?variant=searchable`, {
    credentials: 'same-origin',
    cache: 'no-store',
  });
  if (!response.ok) {
    throw new Error(`HTTP ${response.status}`);
  }
  const searchable = await openPdf(new Uint8Array(await response.arrayBuffer()));
  try {
    return await readPdfText(searchable);
  } finally {
    void searchable.loadingTask.destroy();
  }
}
