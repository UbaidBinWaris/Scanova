import type { KeptPage, PageTurn } from '@scanova/contracts/page-changes';
import { pluralize } from './format';

/** The pages of a document as they are being rearranged. A page is known by its old number, `from`. */
export type PageOrder = readonly KeptPage[];

export function untouchedPages(count: number): PageOrder {
  return Array.from({ length: count }, (_, index) => ({ from: index + 1, turn: 0 }));
}

export function isUntouched(pages: PageOrder, count: number): boolean {
  return (
    pages.length === count &&
    pages.every(({ from, turn }, index) => from === index + 1 && turn === 0)
  );
}

/** Turns the chosen pages a quarter further, clockwise (1) or anticlockwise (-1). */
export function turnPages(
  pages: PageOrder,
  chosen: ReadonlySet<number>,
  quarter: 1 | -1,
): PageOrder {
  return pages.map((page) =>
    chosen.has(page.from)
      ? { from: page.from, turn: ((page.turn + quarter * 90 + 360) % 360) as PageTurn }
      : page,
  );
}

export function removePages(pages: PageOrder, chosen: ReadonlySet<number>): PageOrder {
  return pages.filter(({ from }) => !chosen.has(from));
}

/** Moves each chosen page one place, keeping their order; at the edge they close up. */
export function shiftPages(pages: PageOrder, chosen: ReadonlySet<number>, by: 1 | -1): PageOrder {
  const result = by === 1 ? [...pages].reverse() : [...pages];
  for (let index = 1; index < result.length; index += 1) {
    const [before, page] = [result[index - 1]!, result[index]!];
    if (chosen.has(page.from) && !chosen.has(before.from)) {
      result[index - 1] = page;
      result[index] = before;
    }
  }
  return by === 1 ? result.reverse() : result;
}

/**
 * Puts the chosen pages together, the first of them at `place` (from 0) or as near to it
 * as the end allows.
 */
export function movePagesTo(
  pages: PageOrder,
  chosen: ReadonlySet<number>,
  place: number,
): PageOrder {
  const moving = pages.filter(({ from }) => chosen.has(from));
  const others = pages.filter(({ from }) => !chosen.has(from));
  const at = Math.min(Math.max(0, place), others.length);
  return [...others.slice(0, at), ...moving, ...others.slice(at)];
}

/** Where a drop before the page at `place` puts the chosen ones: they no longer count themselves. */
export function placeOfDrop(pages: PageOrder, chosen: ReadonlySet<number>, place: number): number {
  return place - pages.slice(0, place).filter(({ from }) => chosen.has(from)).length;
}

/** What is told to a screen reader after a change, and to everyone as a card's name. */
export function describePage({ from, turn }: KeptPage, place: number): string {
  return [
    `Page ${place}`,
    ...(from === place ? [] : [`was page ${from}`]),
    ...(turn === 0 ? [] : [TURNED[turn]]),
  ].join(', ');
}

const TURNED: Record<Exclude<PageTurn, 0>, string> = {
  90: 'turned right',
  180: 'upside down',
  270: 'turned left',
};

/** What saving does that cannot be taken back; null when nothing is lost. */
export function describeLoss(pages: PageOrder, count: number): string | null {
  const lost = count - pages.length;
  return lost === 0 ? null : pluralize(lost, 'page');
}
