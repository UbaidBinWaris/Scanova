import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';

/**
 * Around a table that can be wider than the screen: it scrolls by itself, the page does not.
 * It takes the focus, so that the arrow keys scroll it too, and it is positioned: visually
 * hidden texts are placed absolutely and would otherwise make the whole page wider.
 */
export function TableScroll({
  label,
  className,
  children,
}: {
  label: string;
  className?: string;
  children: ReactNode;
}): ReactNode {
  return (
    <div
      role="region"
      aria-label={label}
      tabIndex={0}
      className={cn(
        'relative overflow-x-auto focus-visible:ring-2 focus-visible:ring-ring',
        className,
      )}
    >
      {children}
    </div>
  );
}
