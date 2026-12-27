import type { PageEdit } from '@scanova/contracts/documents';
import type { PageTurn } from '@scanova/contracts/page-changes';

/** Places are kept to a millionth of the page: finer than any page has pixels. */
const PRECISION = 1_000_000;

/** A page's size after it was turned. */
export function turnedSize(
  size: { readonly width: number; readonly height: number },
  turn: PageTurn,
): { width: number; height: number } {
  return turn === 90 || turn === 270
    ? { width: size.height, height: size.width }
    : { width: size.width, height: size.height };
}

/**
 * The recipe of a page of `width` × `height` after it was turned clockwise by `turn`,
 * as the phone's own editor changes it (`EditorViewModel.onRotate`): the page is turned
 * further, and what was drawn on it turns along. A stroke's thickness is a fraction of
 * the page's width, so it is counted anew when the page lies down or stands up.
 */
export function turnedEdit(
  edit: PageEdit,
  turn: PageTurn,
  { width, height }: { readonly width: number; readonly height: number },
): PageEdit {
  if (turn === 0) {
    return edit;
  }
  const widthScale = turn === 180 ? 1 : width / height;
  return {
    ...edit,
    rotation: quarterTurns((edit.rotation ?? 0) + turn) * 90,
    ...(edit.markup === undefined
      ? {}
      : {
          markup: edit.markup.map((stroke) => ({
            ...stroke,
            width: rounded(stroke.width * widthScale),
            points: stroke.points.map((point) => ({ ...point, ...turnedPoint(point, turn) })),
          })),
        }),
  };
}

/** The nearest quarter turn of any angle, 0 to 3, like `RecipeGeometry.quarterTurns` on the phone. */
function quarterTurns(degrees: number): number {
  return ((Math.floor((degrees + 45) / 90) % 4) + 4) % 4;
}

function turnedPoint(
  { x, y }: { readonly x: number; readonly y: number },
  turn: PageTurn,
): { x: number; y: number } {
  switch (turn) {
    case 90:
      return { x: rounded(1 - y), y: rounded(x) };
    case 180:
      return { x: rounded(1 - x), y: rounded(1 - y) };
    case 270:
      return { x: rounded(y), y: rounded(1 - x) };
    case 0:
      return { x, y };
  }
}

function rounded(value: number): number {
  return Math.round(value * PRECISION) / PRECISION;
}
