import type { ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { ChevronLeftIcon, ChevronRightIcon, ZoomInIcon, ZoomOutIcon } from '@/components/ui/icons';

const ZOOMS = [0.5, 0.75, 1, 1.25, 1.5, 2, 3] as const;

/** The page as wide as there is room for it. */
export const FIT_WIDTH = 1;

export function PageControls({
  current,
  count,
  onGo,
}: {
  current: number;
  count: number;
  onGo: (page: number) => void;
}): ReactNode {
  return (
    <div className="flex items-center gap-1">
      <Button
        variant="ghost"
        size="icon"
        aria-label="Previous page"
        disabled={current <= 1}
        onClick={() => {
          onGo(current - 1);
        }}
      >
        <ChevronLeftIcon />
      </Button>
      <span className="min-w-24 text-center text-sm tabular-nums" aria-live="polite">
        Page {current} of {count}
      </span>
      <Button
        variant="ghost"
        size="icon"
        aria-label="Next page"
        disabled={current >= count}
        onClick={() => {
          onGo(current + 1);
        }}
      >
        <ChevronRightIcon />
      </Button>
    </div>
  );
}

export function ZoomControls({
  zoom,
  onZoom,
}: {
  zoom: number;
  onZoom: (zoom: number) => void;
}): ReactNode {
  const smaller = ZOOMS.findLast((step) => step < zoom);
  const larger = ZOOMS.find((step) => step > zoom);
  return (
    <div className="flex items-center gap-1">
      <Button
        variant="ghost"
        size="icon"
        aria-label="Zoom out"
        disabled={smaller === undefined}
        onClick={() => {
          onZoom(smaller ?? zoom);
        }}
      >
        <ZoomOutIcon />
      </Button>
      <Button
        variant="ghost"
        size="sm"
        aria-label={`${Math.round(zoom * 100)}%, fit to width`}
        onClick={() => {
          onZoom(FIT_WIDTH);
        }}
      >
        {Math.round(zoom * 100)}%
      </Button>
      <Button
        variant="ghost"
        size="icon"
        aria-label="Zoom in"
        disabled={larger === undefined}
        onClick={() => {
          onZoom(larger ?? zoom);
        }}
      >
        <ZoomInIcon />
      </Button>
    </div>
  );
}
