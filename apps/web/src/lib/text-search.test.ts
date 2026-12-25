import { describe, expect, it } from 'vitest';
import { findText, firstMatchFrom, foldQuery, toSearchablePage, type TextRun } from './text-search';

/** A run on the given line, a tenth of the page high, each letter a hundredth wide. */
function run(text: string, line = 0, left = 0, endsLine = false): TextRun {
  return {
    text,
    box: { left, top: line / 10, width: text.length / 100, height: 0.1 },
    endsLine,
  };
}

describe('finding words in a document', () => {
  it('ignores capitals, accents, extra spaces and printed quotes and dashes', () => {
    expect(foldQuery('  Café   MÜLLER ')).toBe('cafe muller');
    const page = toSearchablePage([run('The café’s   ﬁnal bill – 2026')]);
    expect(page.text).toBe("the cafe's final bill - 2026");
    for (const query of ["CAFE'S", 'final bill', 'bill - 2026']) {
      expect(findText([page], query), query).toHaveLength(1);
    }
  });

  it('marks exactly the letters that were searched for', () => {
    const [match] = findText([toSearchablePage([run('Invoice 4711', 2, 0.1)])], '4711');
    expect(match?.page).toBe(1);
    expect(match?.boxes).toHaveLength(1);
    expect(match?.boxes[0]?.left).toBeCloseTo(0.18);
    expect(match?.boxes[0]?.width).toBeCloseTo(0.04);
    expect(match?.boxes[0]?.top).toBeCloseTo(0.2);
  });

  it('counts letters by their place on paper, also after a ligature or an accent', () => {
    const [match] = findText([toSearchablePage([run('ﬁnal bill')])], 'bill');
    expect(match?.boxes[0]?.left).toBeCloseTo(0.05);
  });

  it('uses the widths of the letters when they are known', () => {
    const measure = (text: string): number => text.replace(/i/gu, '').length + 1;
    const [match] = findText([toSearchablePage([run('iiiii bill')], measure)], 'bill');
    expect(match?.boxes[0]?.left).toBeCloseTo((0.1 * 2) / 5);
  });

  it('finds words that go over a line break, with a box on each line', () => {
    const page = toSearchablePage([run('rental', 0, 0.5, true), run('agreement', 1)]);
    const matches = findText([page], 'rental agreement');
    expect(matches).toHaveLength(1);
    expect(matches[0]?.boxes.map((box) => box.top)).toEqual([0, 0.1]);
  });

  it('does not join the end of one line to the start of the next', () => {
    const page = toSearchablePage([run('car', 0, 0, true), run('pet', 1)]);
    expect(findText([page], 'carpet')).toEqual([]);
  });

  it('looks for each word when they are nowhere next to each other', () => {
    const pages = [toSearchablePage([run('Invoice from ACME')]), toSearchablePage([run('Acme')])];
    expect(findText(pages, 'acme invoice').map((match) => match.page)).toEqual([1, 1, 2]);
    // Together somewhere: only those places count.
    expect(findText(pages, 'from acme').map((match) => match.page)).toEqual([1]);
    expect(findText(pages, 'in invoice')).toHaveLength(1);
  });

  it('finds nothing for an empty search or a page without text', () => {
    expect(findText([toSearchablePage([run('text')])], '   ')).toEqual([]);
    expect(findText([toSearchablePage([])], 'text')).toEqual([]);
  });

  it('starts at the page on screen, and goes round to the first match', () => {
    const matches = [2, 2, 5].map((page) => ({ page, boxes: [] }));
    expect(firstMatchFrom(matches, 1)).toBe(0);
    expect(firstMatchFrom(matches, 3)).toBe(2);
    expect(firstMatchFrom(matches, 6)).toBe(0);
  });
});
