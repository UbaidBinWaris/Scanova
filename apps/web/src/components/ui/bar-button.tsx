import type { ComponentProps, ReactNode } from 'react';
import { Button } from './button';

/** An icon over its name on phones, next to it where there is room. For bars at the bottom of the window. */
export function BarButton({
  icon,
  label,
  variant = 'ghost',
  ...props
}: Omit<ComponentProps<typeof Button>, 'children' | 'size' | 'className'> & {
  icon: ReactNode;
  label: string;
}): ReactNode {
  return (
    <Button
      variant={variant}
      size="sm"
      className="min-w-0 flex-1 shrink flex-col gap-1 px-1 py-1 text-xs md:flex-none md:flex-row md:gap-2 md:px-3 md:text-sm"
      {...props}
    >
      {icon}
      {label}
    </Button>
  );
}
