import { useEffect, useRef, type ReactNode } from 'react';
import type { TextMatch } from '@/lib/text-search';

/**
 * Marks the found words over the page, like a highlighter; the current one also has an
 * outline. Drawn as an SVG that stretches with the page, so it fits at every zoom.
 */
export function FoundWords({
  matches,
  position,
  page,
}: {
  matches: readonly TextMatch[];
  position: number;
  page: number;
}): ReactNode {
  const currentRef = useRef<SVGGElement>(null);
  useEffect(() => {
    currentRef.current?.scrollIntoView({ block: 'center', inline: 'center' });
  }, [matches, position]);

  return (
    <svg
      viewBox="0 0 1 1"
      preserveAspectRatio="none"
      aria-hidden="true"
      className="pointer-events-none absolute inset-0 h-full w-full"
    >
      {matches.map((match, index) =>
        match.page === page ? (
          <g
            key={index}
            ref={index === position ? currentRef : undefined}
            className={
              index === position
                ? 'fill-found-current/40 stroke-found-current'
                : 'fill-found/40 stroke-none'
            }
          >
            {match.boxes.map((box, part) => (
              <rect
                key={part}
                x={box.left}
                y={box.top}
                width={box.width}
                height={box.height}
                strokeWidth={2}
                vectorEffect="non-scaling-stroke"
              />
            ))}
          </g>
        ) : null,
      )}
    </svg>
  );
}
