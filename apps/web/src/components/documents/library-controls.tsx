'use client';

import type { ReactNode, RefObject } from 'react';
import { Button } from '@/components/ui/button';
import { Field, fieldAria, Input, Select } from '@/components/ui/field';
import { SearchIcon, XIcon } from '@/components/ui/icons';
import { isDay } from '@/lib/days';
import {
  NO_FILTER,
  SCAN_PERIODS,
  isFiltering,
  isScanPeriod,
  tagKey,
  type DocumentFilter,
} from '@/lib/filters';
import { DOCUMENT_SORTS, isDocumentSort, type DocumentSort } from '@/lib/sorting';

/** Search, filters and order of the document list. */
export function LibraryControls({
  text,
  onText,
  onTextDone,
  searchRef,
  filter,
  tags,
  onFilter,
  sort,
  onSort,
}: {
  text: string;
  onText: (text: string) => void;
  /** The person has stopped typing: Enter, or somewhere else on the page. */
  onTextDone: () => void;
  searchRef: RefObject<HTMLInputElement | null>;
  filter: DocumentFilter;
  tags: { readonly types: readonly string[]; readonly own: readonly string[] };
  onFilter: (filter: DocumentFilter) => void;
  /** Null where the order is fixed, as in the list of reminders. */
  sort: DocumentSort | null;
  onSort: (sort: DocumentSort) => void;
}): ReactNode {
  // Opened from a link, a filter may name a tag that nothing on the page has yet.
  const chosen = filter.tag;
  const unknown =
    chosen !== null && ![...tags.types, ...tags.own].some((tag) => tagKey(tag) === tagKey(chosen));
  const value =
    chosen === null
      ? ''
      : ([...tags.types, ...tags.own].find((tag) => tagKey(tag) === tagKey(chosen)) ?? chosen);
  const setDay = (name: 'from' | 'to', day: string): void => {
    onFilter({ ...filter, [name]: isDay(day) ? day : null });
  };
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-col gap-1.5">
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
            placeholder="Words in titles, tags, notes or text"
            aria-describedby="search-hint"
            className="pl-10"
            onChange={(event) => {
              onText(event.target.value);
            }}
            onKeyDown={(event) => {
              if (event.key === 'Enter') {
                onTextDone();
              }
            }}
            onBlur={onTextDone}
          />
        </div>
        <p id="search-hint" className="text-xs text-muted-foreground">
          Whole words; every word must appear. Recognised text counts too.
        </p>
      </div>

      <div className="grid grid-cols-2 items-end gap-4 lg:grid-cols-4">
        <Field id="filter-tag" label="Type or tag">
          <Select
            {...fieldAria('filter-tag', undefined)}
            value={value}
            onChange={(event) => {
              const tag = event.target.value;
              onFilter({ ...filter, tag: tag === '' ? null : tag });
            }}
          >
            <option value="">All</option>
            {unknown ? <option value={value}>{value}</option> : null}
            {tags.types.length > 0 ? (
              <optgroup label="Types">
                {tags.types.map((tag) => (
                  <option key={tag} value={tag}>
                    {tag}
                  </option>
                ))}
              </optgroup>
            ) : null}
            {tags.own.length > 0 ? (
              <optgroup label="Your tags">
                {tags.own.map((tag) => (
                  <option key={tag} value={tag}>
                    {tag}
                  </option>
                ))}
              </optgroup>
            ) : null}
          </Select>
        </Field>
        <Field id="filter-scanned" label="Scanned">
          <Select
            {...fieldAria('filter-scanned', undefined)}
            value={filter.scanned}
            onChange={(event) => {
              const scanned = isScanPeriod(event.target.value) ? event.target.value : 'any';
              onFilter({ ...filter, scanned, from: null, to: null });
            }}
          >
            {Object.entries(SCAN_PERIODS).map(([period, label]) => (
              <option key={period} value={period}>
                {label}
              </option>
            ))}
          </Select>
        </Field>
        {sort === null ? null : (
          <Field id="sort" label="Sort by">
            <Select
              {...fieldAria('sort', undefined)}
              value={sort}
              onChange={(event) => {
                onSort(isDocumentSort(event.target.value) ? event.target.value : 'recent');
              }}
            >
              {Object.entries(DOCUMENT_SORTS).map(([order, label]) => (
                <option key={order} value={order}>
                  {label}
                </option>
              ))}
            </Select>
          </Field>
        )}
        {isFiltering(filter) ? (
          <Button
            variant="ghost"
            className="justify-self-start"
            onClick={() => {
              onFilter(NO_FILTER);
            }}
          >
            <XIcon width={16} height={16} />
            Clear filters
          </Button>
        ) : null}
      </div>

      {filter.scanned === 'dates' ? (
        <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
          <Field id="filter-from" label="From">
            <Input
              type="date"
              {...fieldAria('filter-from', undefined)}
              value={filter.from ?? ''}
              onChange={(event) => {
                setDay('from', event.target.value);
              }}
            />
          </Field>
          <Field id="filter-to" label="To">
            <Input
              type="date"
              {...fieldAria('filter-to', undefined)}
              value={filter.to ?? ''}
              onChange={(event) => {
                setDay('to', event.target.value);
              }}
            />
          </Field>
        </div>
      ) : null}
    </div>
  );
}
