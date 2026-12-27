import type { KeptPage } from '@scanova/contracts/page-changes';
import { describe, expect, it } from 'vitest';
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
} from './page-edits';

const order = (pages: PageOrder): number[] => pages.map(({ from }) => from);
const five = untouchedPages(5);
const chosen = (...pages: number[]): ReadonlySet<number> => new Set(pages);

describe('rearranging pages', () => {
  it('moves the chosen ones a place, and closes them up at the edge', () => {
    expect(order(shiftPages(five, chosen(3), -1))).toEqual([1, 3, 2, 4, 5]);
    expect(order(shiftPages(five, chosen(3), 1))).toEqual([1, 2, 4, 3, 5]);
    expect(order(shiftPages(five, chosen(2, 3), 1))).toEqual([1, 4, 2, 3, 5]);
    expect(order(shiftPages(five, chosen(1, 3), -1))).toEqual([1, 3, 2, 4, 5]);
    expect(order(shiftPages(five, chosen(3, 5), 1))).toEqual([1, 2, 4, 3, 5]);
    expect(order(shiftPages(five, chosen(5), 1))).toEqual([1, 2, 3, 4, 5]);
  });

  it('moves them together to a place', () => {
    expect(order(movePagesTo(five, chosen(5, 2), 0))).toEqual([2, 5, 1, 3, 4]);
    expect(order(movePagesTo(five, chosen(1), 2))).toEqual([2, 3, 1, 4, 5]);
    expect(order(movePagesTo(five, chosen(1, 2), 99))).toEqual([3, 4, 5, 1, 2]);
    // Dropped before the fourth page: right behind the third one.
    expect(order(movePagesTo(five, chosen(1), placeOfDrop(five, chosen(1), 3)))).toEqual([
      2, 3, 1, 4, 5,
    ]);
    expect(placeOfDrop(five, chosen(4), 1)).toBe(1);
  });

  it('turns and removes them, and knows when nothing is left of it', () => {
    const turned = turnPages(five, chosen(2), -1);
    expect(turned[1]).toEqual({ from: 2, turn: 270 });
    expect(isUntouched(turned, 5)).toBe(false);
    expect(isUntouched(turnPages(turned, chosen(2), 1), 5)).toBe(true);
    const fewer = removePages(five, chosen(1, 5));
    expect(order(fewer)).toEqual([2, 3, 4]);
    expect(isUntouched(fewer, 5)).toBe(false);
    expect(describeLoss(fewer, 5)).toBe('2 pages');
    expect(describeLoss(turned, 5)).toBeNull();
  });

  it('says where a page was and how it lies', () => {
    const page = (from: number, turn: KeptPage['turn']): KeptPage => ({ from, turn });
    expect(describePage(page(2, 0), 2)).toBe('Page 2');
    expect(describePage(page(5, 90), 2)).toBe('Page 2, was page 5, turned right');
    expect(describePage(page(1, 180), 1)).toBe('Page 1, upside down');
  });
});
