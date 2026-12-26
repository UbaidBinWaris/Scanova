import type { DocumentReminder } from '@scanova/contracts/documents';
import { describe, expect, it } from 'vitest';
import { addDays, daysBetween, formatDay, isDay, localDay } from './days';
import {
  NO_FILTER,
  filterDocuments,
  filterParams,
  isFiltering,
  listTags,
  parseFilter,
  scannedBetween,
  type DocumentFilter,
} from './filters';
import { describeReminder, reminderDistance, reminderState, sortByReminder } from './reminders';
import { planTags, planTitles, sharedTags } from './several';
import { testDocument } from './test-document';

const TODAY = '2026-12-26';

describe('calendar days', () => {
  it('counts across months, years and leap days', () => {
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
    expect(addDays('2028-03-01', -1)).toBe('2028-02-29');
    expect(daysBetween('2026-12-26', '2027-01-12')).toBe(17);
    expect(daysBetween('2026-12-26', '2026-12-20')).toBe(-6);
  });

  it('knows a real day from one that does not exist', () => {
    expect(isDay('2028-02-29')).toBe(true);
    for (const value of ['2027-02-29', '2027-13-01', '27-01-01', '2027-1-1', '', null]) {
      expect(isDay(value), String(value)).toBe(false);
    }
  });

  it('names the day it is where the person is, and shows a day without shifting it', () => {
    expect(localDay(new Date(2027, 0, 5, 23, 59))).toBe('2027-01-05');
    expect(localDay(new Date(2027, 0, 5, 0, 0))).toBe('2027-01-05');
    expect(formatDay('2027-01-12', 'en-GB')).toBe('12 Jan 2027');
  });
});

describe('reminders', () => {
  const due = (date: string, daysBefore = 3): DocumentReminder => ({
    date,
    kind: 'DUE',
    daysBefore,
  });

  it('says what is to happen and when', () => {
    expect(describeReminder(due('2027-01-12'), TODAY, 'en-GB')).toBe('Due 12 Jan 2027');
    expect(describeReminder(due(TODAY), TODAY)).toBe('Due today');
    expect(describeReminder({ ...due('2026-12-27'), kind: 'EXPIRY' }, TODAY)).toBe(
      'Expires tomorrow',
    );
    expect(describeReminder(due('2026-12-03'), TODAY, 'en-GB')).toBe('Was due 3 Dec 2026');
    expect(describeReminder({ ...due('2026-12-03'), kind: 'EXPIRY' }, TODAY, 'en-GB')).toBe(
      'Expired 3 Dec 2026',
    );
    expect(reminderDistance(due('2027-01-12'), TODAY)).toBe('in 17 days');
    expect(reminderDistance(due('2026-12-25'), TODAY)).toBe('yesterday');
    expect(reminderDistance(due('2026-12-21'), TODAY)).toBe('5 days ago');
    expect(reminderDistance(due(TODAY), TODAY)).toBeNull();
  });

  it('becomes pressing as many days before as was asked for', () => {
    expect(reminderState(due('2026-12-30'), TODAY)).toBe('later');
    expect(reminderState(due('2026-12-29'), TODAY)).toBe('soon');
    expect(reminderState(due(TODAY), TODAY)).toBe('today');
    expect(reminderState(due('2026-12-25'), TODAY)).toBe('past');
    expect(reminderState(due('2026-12-27', 0), TODAY)).toBe('later');
  });

  it('lists what is overdue first, then what comes next, and nothing else', () => {
    const documents = [
      testDocument({ title: 'passport', reminder: { ...due('2028-05-01'), kind: 'EXPIRY' } }),
      testDocument({ title: 'loose page' }),
      testDocument({ title: 'water', reminder: due('2027-01-12') }),
      testDocument({ title: 'phone', reminder: due('2026-12-03') }),
      testDocument({ title: 'gas', reminder: due('2027-01-12') }),
    ];
    expect(sortByReminder(documents).map((document) => document.title)).toEqual([
      'phone',
      'gas',
      'water',
      'passport',
    ]);
  });
});

describe('filters', () => {
  const at = (year: number, month: number, day: number): string =>
    new Date(year, month - 1, day, 12).toISOString();
  const documents = [
    testDocument({ title: 'today', capturedAt: at(2026, 12, 26), tags: ['Bill'] }),
    testDocument({ title: 'last week', capturedAt: at(2026, 12, 20), tags: ['receipt', 'Car'] }),
    testDocument({ title: 'eight days', capturedAt: at(2026, 12, 19), tags: ['Bill', 'home'] }),
    testDocument({ title: 'january', capturedAt: at(2026, 1, 1) }),
    testDocument({ title: 'new year’s eve', capturedAt: at(2025, 12, 31), tags: ['Bill'] }),
  ];
  const titles = (filter: Partial<DocumentFilter>): string[] =>
    filterDocuments(documents, { ...NO_FILTER, ...filter }, TODAY).map(({ title }) => title);

  it('filters by the day of the scan', () => {
    expect(titles({})).toHaveLength(5);
    expect(titles({ scanned: 'week' })).toEqual(['today', 'last week']);
    expect(titles({ scanned: 'month' })).toEqual(['today', 'last week', 'eight days']);
    expect(titles({ scanned: 'this-year' })).toEqual([
      'today',
      'last week',
      'eight days',
      'january',
    ]);
    expect(titles({ scanned: 'last-year' })).toEqual(['new year’s eve']);
    // Both days count, whichever way round they are typed; one may be left open.
    for (const [from, to] of [
      ['2026-12-19', '2026-12-20'],
      ['2026-12-20', '2026-12-19'],
    ] as const) {
      expect(titles({ scanned: 'dates', from, to })).toEqual(['last week', 'eight days']);
    }
    expect(titles({ scanned: 'dates', to: '2026-01-01' })).toEqual(['january', 'new year’s eve']);
    expect(scannedBetween({ ...NO_FILTER, scanned: 'dates' }, TODAY)).toEqual({
      from: null,
      to: null,
    });
  });

  it('filters by type or tag, whatever its case, and together with the date', () => {
    expect(titles({ tag: 'Receipt' })).toEqual(['last week']);
    expect(titles({ tag: 'bill', scanned: 'week' })).toEqual(['today']);
    expect(titles({ tag: 'Passport' })).toEqual([]);
    expect(isFiltering(NO_FILTER)).toBe(false);
    expect(isFiltering({ ...NO_FILTER, tag: 'Bill' })).toBe(true);
  });

  it('offers the types in use before the person’s own tags', () => {
    expect(listTags(documents)).toEqual({ types: ['Receipt', 'Bill'], own: ['Car', 'home'] });
    expect(listTags([])).toEqual({ types: [], own: [] });
  });

  it('keeps the filter in the address', () => {
    const filter: DocumentFilter = {
      tag: 'Bank statement',
      scanned: 'dates',
      from: '2026-01-01',
      to: null,
    };
    expect(parseFilter(new URLSearchParams(filterParams(filter)))).toEqual(filter);
    expect(filterParams(NO_FILTER)).toEqual({});
    expect(parseFilter(new URLSearchParams('tag=+&scanned=never&from=2026-01-01'))).toEqual(
      NO_FILTER,
    );
    expect(parseFilter(new URLSearchParams('scanned=dates&from=2026-02-31')).from).toBeNull();
  });
});

describe('several documents at once', () => {
  const documents = [
    { id: 'a', title: 'Scan 1', tags: ['Bill', 'home'], capturedAt: '2026-12-03T00:00:00.000Z' },
    { id: 'b', title: 'Scan 2', tags: ['bill'], capturedAt: '2026-12-01T00:00:00.000Z' },
    { id: 'c', title: 'Scan 3', tags: ['Bill', 'Car'], capturedAt: '2026-12-02T00:00:00.000Z' },
  ];

  it('shows which tags all of them have and which only some', () => {
    expect(sharedTags(documents)).toEqual([
      { tag: 'Bill', onAll: true },
      { tag: 'Car', onAll: false },
      { tag: 'home', onAll: false },
    ]);
  });

  it('adds and takes away tags, and leaves alone what does not change', () => {
    expect(planTags(documents, { add: ['Home'], remove: ['BILL'] })).toEqual([
      { id: 'a', tags: ['home'] },
      { id: 'b', tags: ['Home'] },
      { id: 'c', tags: ['Car', 'Home'] },
    ]);
    expect(planTags(documents, { add: ['bill'], remove: [] })).toEqual([]);
    expect(planTags(documents, { add: [], remove: ['Car'] })).toEqual([
      { id: 'c', tags: ['Bill'] },
    ]);
  });

  it('numbers titles from the oldest scan, with leading zeros once there are ten', () => {
    expect(planTitles(documents, 'number', '  Lease  2026 ')).toEqual([
      { id: 'b', title: 'Lease 2026 1', before: 'Scan 2' },
      { id: 'c', title: 'Lease 2026 2', before: 'Scan 3' },
      { id: 'a', title: 'Lease 2026 3', before: 'Scan 1' },
    ]);
    const ten = Array.from({ length: 10 }, (_, index) => ({
      id: String(index),
      title: 'x',
      capturedAt: '2026-12-01T00:00:00.000Z',
    }));
    const titles = planTitles(ten, 'number', 'Page').map(({ title }) => title);
    expect([titles[0], titles[9]]).toEqual(['Page 01', 'Page 10']);
    expect(planTitles(documents.slice(0, 1), 'number', 'Lease')).toEqual([
      { id: 'a', title: 'Lease', before: 'Scan 1' },
    ]);
    expect(planTitles(documents, 'number', ' ')).toEqual([]);
  });

  it('puts words in front, and never makes a title too long', () => {
    expect(planTitles(documents, 'prefix', 'Taxes 2026')[0]!.title).toBe('Taxes 2026 Scan 1');
    const long = 'x'.repeat(250);
    expect(planTitles(documents, 'number', long)[2]!.title).toBe(`${'x'.repeat(198)} 3`);
    expect(planTitles(documents, 'prefix', long)[0]!.title).toHaveLength(200);
    // An emoji is never cut in half.
    const [first] = planTitles(documents, 'prefix', `${'x'.repeat(199)}😀`);
    expect(first!.title).toBe('x'.repeat(199));
  });
});
