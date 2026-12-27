import type { ReactNode } from 'react';
import { encode } from 'uqr';

/** The empty edge a scanner needs around the code, in modules (ISO 18004 asks for four). */
const EDGE = 4;

/**
 * A QR code, drawn here: what it says may be a secret, so no other service makes the
 * picture. Always black on white, also in the dark theme: many scanners cannot read it inverted.
 */
export function QrCode({ text, label }: { text: string; label: string }): ReactNode {
  const { data, size } = encode(text, { ecc: 'M', border: EDGE });
  const path = data
    .flatMap((row, y) => row.map((dark, x) => (dark ? `M${x} ${y}h1v1h-1z` : '')))
    .join('');
  return (
    <svg
      viewBox={`0 0 ${size} ${size}`}
      role="img"
      aria-label={label}
      shapeRendering="crispEdges"
      className="h-auto w-full max-w-56 rounded"
    >
      <rect width={size} height={size} fill="white" />
      <path d={path} fill="black" />
    </svg>
  );
}
