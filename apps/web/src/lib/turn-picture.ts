import type { TurnPicture } from './rearrange-pdf';

/** What every browser can draw at once; phones refuse more without saying so. */
const MAX_CANVAS_PIXELS = 16_777_216;
const QUALITY = 0.92;

/** Draws a page's picture turned, with the browser's canvas, and packs it as a JPEG again. */
export const turnPicture: TurnPicture = async (page, turn) => {
  const picture = await createImageBitmap(
    new Blob([withoutExif(page.jpeg)], { type: 'image/jpeg' }),
  );
  const canvas = document.createElement('canvas');
  try {
    const scale = Math.min(1, Math.sqrt(MAX_CANVAS_PIXELS / (picture.width * picture.height)));
    const width = Math.floor(picture.width * scale);
    const height = Math.floor(picture.height * scale);
    const lying = turn !== 180;
    canvas.width = lying ? height : width;
    canvas.height = lying ? width : height;
    const drawing = canvas.getContext('2d', { alpha: false });
    if (drawing === null) {
      throw new Error('This browser cannot draw the page.');
    }
    drawing.imageSmoothingQuality = 'high';
    drawing.translate(canvas.width / 2, canvas.height / 2);
    drawing.rotate((turn * Math.PI) / 180);
    drawing.drawImage(picture, -width / 2, -height / 2, width, height);
    const jpeg = await new Promise<Blob | null>((resolve) => {
      canvas.toBlob(resolve, 'image/jpeg', QUALITY);
    });
    if (jpeg === null) {
      throw new Error('This browser cannot store the page.');
    }
    return {
      jpeg: new Uint8Array(await jpeg.arrayBuffer()),
      width: canvas.width,
      height: canvas.height,
      components: 3,
    };
  } finally {
    picture.close();
    // Frees the memory now rather than at the next garbage collection.
    canvas.width = 0;
    canvas.height = 0;
  }
};

/**
 * The JPEG without its camera notes. One of them can say that the picture is to be turned
 * when shown: PDFs ignore that, a browser follows it, and the page would be turned twice.
 */
export function withoutExif(jpeg: Uint8Array<ArrayBuffer>): Uint8Array<ArrayBuffer> {
  const kept: Uint8Array<ArrayBuffer>[] = [jpeg.subarray(0, 2)];
  let position = 2;
  while (position + 4 <= jpeg.length && jpeg[position] === 0xff) {
    const marker = jpeg[position + 1]!;
    if (marker === 0xda) {
      break;
    }
    const end = position + 2 + jpeg[position + 2]! * 256 + jpeg[position + 3]!;
    if (marker !== 0xe1) {
      kept.push(jpeg.subarray(position, end));
    }
    position = end;
  }
  if (position === 2) {
    return jpeg;
  }
  kept.push(jpeg.subarray(position));
  const result = new Uint8Array(kept.reduce((sum, part) => sum + part.length, 0));
  let at = 0;
  for (const part of kept) {
    result.set(part, at);
    at += part.length;
  }
  return result;
}
