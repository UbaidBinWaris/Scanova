import type { PageEdit } from '@scanova/contracts/documents';
import type { PageTurn } from '@scanova/contracts/page-changes';
import { describe, expect, it } from 'vitest';
import { turnedEdit, turnedSize } from './page-turn.js';

const size = { width: 1000, height: 2000 };
const edit: PageEdit = {
  v: 1,
  sourceRotation: 90,
  crop: [
    { x: 0.1, y: 0.1 },
    { x: 0.9, y: 0.1 },
    { x: 0.9, y: 0.9 },
    { x: 0.1, y: 0.9 },
  ],
  rotation: 270,
  markup: [
    { tool: 'text', color: 1, width: 0.04, points: [{ x: 0.1, y: 0.3 }], text: 'Paid', later: 1 },
  ],
  futureField: { kept: true },
};

describe('turning a page', () => {
  it('swaps the sides on a quarter turn only', () => {
    expect(turnedSize(size, 90)).toEqual({ width: 2000, height: 1000 });
    expect(turnedSize(size, 270)).toEqual({ width: 2000, height: 1000 });
    expect(turnedSize(size, 180)).toEqual(size);
    expect(turnedSize(size, 0)).toEqual(size);
  });

  it('turns the recipe further and what is drawn along with it', () => {
    const turned = turnedEdit(edit, 90, size);
    expect(turned).toEqual({
      ...edit,
      rotation: 0,
      // The page is twice as wide now: the same letters are half the fraction of it.
      markup: [{ ...edit.markup![0], width: 0.02, points: [{ x: 0.7, y: 0.1 }] }],
    });
    expect(turnedEdit(edit, 180, size).markup![0]).toMatchObject({
      width: 0.04,
      points: [{ x: 0.9, y: 0.7 }],
    });
    expect(turnedEdit(edit, 270, size).markup![0]!.points).toEqual([{ x: 0.3, y: 0.9 }]);
  });

  it('is undone by turning back, and leaves an unturned page alone', () => {
    const back = turnedEdit(turnedEdit(edit, 90, size), 270, turnedSize(size, 90));
    expect(back).toEqual(edit);
    expect(turnedEdit(edit, 0, size)).toBe(edit);
  });

  it('copes with a recipe that says little', () => {
    expect(turnedEdit({ v: 1 }, 90, size)).toEqual({ v: 1, rotation: 90 });
    const odd: [number, PageTurn, number][] = [
      [-90, 90, 0],
      [450, 180, 270],
      [91, 90, 180],
    ];
    for (const [rotation, turn, expected] of odd) {
      expect(turnedEdit({ v: 1, rotation }, turn, size).rotation).toBe(expected);
    }
  });
});
