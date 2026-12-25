/** Part of a page, as fractions of its width and height (0 to 1), measured from the top left. */
export interface PageBox {
  readonly left: number;
  readonly top: number;
  readonly width: number;
  readonly height: number;
}

/** A run of text on a page: a word, or several words on one line. */
export interface TextRun {
  readonly text: string;
  readonly box: PageBox;
  /** The line ends here, so the next run starts a new word. */
  readonly endsLine: boolean;
}

/** One place where the searched words are. A match over a line break has a box on each line. */
export interface TextMatch {
  /** 1-based, like the page numbers on screen. */
  readonly page: number;
  readonly boxes: readonly PageBox[];
}

/** A page's text, folded for comparison, and where each of its characters came from. */
export interface SearchablePage {
  readonly text: string;
  readonly runs: readonly TextRun[];
  /** For each character of [text]: its run, and its place in that run. -1 for added spaces. */
  readonly runAt: readonly number[];
  readonly offsetAt: readonly number[];
  readonly measure: Measure;
}

/** How wide a text is, in any unit: only used to compare parts of one run with each other. */
export type Measure = (text: string) => number;

const byLength: Measure = (text) => text.length;

/** Typographic characters that people type differently from how they are printed. */
const LOOKALIKES: ReadonlyMap<string, string> = new Map([
  ['‘', "'"],
  ['’', "'"],
  ['“', '"'],
  ['”', '"'],
  ['‐', '-'],
  ['‑', '-'],
  ['–', '-'],
  ['—', '-'],
  ['\u00ad', ''],
]);

/** One character as it is compared: no capitals, no accents, plain quotes and dashes. */
function foldCharacter(character: string): string {
  if (/\s/u.test(character)) {
    return ' ';
  }
  const plain = LOOKALIKES.get(character);
  // NFKD also takes ligatures apart: "ﬁ" becomes "fi".
  return plain ?? character.normalize('NFKD').replace(/\p{M}/gu, '').toLowerCase();
}

/** What was typed, as it is compared: folded, with single spaces. */
export function foldQuery(query: string): string {
  return [...query].map(foldCharacter).join('').replace(/ +/g, ' ').trim();
}

export function toSearchablePage(
  runs: readonly TextRun[],
  measure: Measure = byLength,
): SearchablePage {
  let text = '';
  const runAt: number[] = [];
  const offsetAt: number[] = [];
  const append = (folded: string, run: number, offset: number): void => {
    for (const unit of folded.split('')) {
      // Any amount of space counts as one.
      if (unit === ' ' && (text === '' || text.endsWith(' '))) {
        continue;
      }
      text += unit;
      runAt.push(run);
      offsetAt.push(offset);
    }
  };
  runs.forEach((run, index) => {
    let offset = 0;
    for (const character of run.text) {
      append(foldCharacter(character), index, offset);
      offset += character.length;
    }
    if (run.endsLine) {
      append(' ', -1, 0);
    }
  });
  return { text, runs, runAt, offsetAt, measure };
}

/**
 * Every place where [query] is written, page by page. Capitals and accents do not
 * matter. When the words are nowhere next to each other, each word is looked for on
 * its own, as the search over all documents does.
 */
export function findText(pages: readonly SearchablePage[], query: string): TextMatch[] {
  const phrase = foldQuery(query);
  if (phrase === '') {
    return [];
  }
  const together = findAny(pages, [phrase]);
  const words = [...new Set(phrase.split(' '))];
  return together.length > 0 || words.length === 1 ? together : findAny(pages, words);
}

function findAny(pages: readonly SearchablePage[], needles: readonly string[]): TextMatch[] {
  return pages.flatMap((page, index) => {
    const spans = needles
      .flatMap((needle) => occurrences(page.text, needle))
      .sort((a, b) => a.start - b.start || b.end - a.end);
    let end = 0;
    const matches: TextMatch[] = [];
    for (const span of spans) {
      // "in" inside "invoice" when both were searched for: one place, not two.
      if (span.start >= end) {
        end = span.end;
        matches.push({ page: index + 1, boxes: boxesOf(page, span) });
      }
    }
    return matches;
  });
}

interface Span {
  readonly start: number;
  readonly end: number;
}

function occurrences(text: string, needle: string): Span[] {
  const found: Span[] = [];
  let at = text.indexOf(needle);
  while (at !== -1) {
    found.push({ start: at, end: at + needle.length });
    at = text.indexOf(needle, at + needle.length);
  }
  return found;
}

/** The part of each run that a match covers. */
function boxesOf(page: SearchablePage, span: Span): PageBox[] {
  const covered = new Map<number, { from: number; to: number }>();
  for (let at = span.start; at < span.end; at += 1) {
    const run = page.runAt[at] ?? -1;
    const offset = page.offsetAt[at] ?? 0;
    if (run === -1 || page.text[at] === ' ') {
      continue;
    }
    const known = covered.get(run);
    covered.set(run, { from: known?.from ?? offset, to: offset + 1 });
  }
  return [...covered].flatMap(([index, { from, to }]) => {
    const run = page.runs[index];
    const whole = page.measure(run?.text ?? '');
    if (run === undefined || whole === 0) {
      return [];
    }
    const start = page.measure(run.text.slice(0, from)) / whole;
    const end = page.measure(run.text.slice(0, to)) / whole;
    return [
      {
        ...run.box,
        left: run.box.left + run.box.width * start,
        width: run.box.width * (end - start),
      },
    ];
  });
}

/** The match to show first: the first one on [page] or after it, else the first of all. */
export function firstMatchFrom(matches: readonly TextMatch[], page: number): number {
  return Math.max(
    0,
    matches.findIndex((match) => match.page >= page),
  );
}
