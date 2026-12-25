'use client';

import { useEffect, useRef, useState, type ReactNode } from 'react';
import { UploadIcon } from '@/components/ui/icons';

function hasFiles(event: DragEvent): boolean {
  return event.dataTransfer?.types.includes('Files') === true;
}

/**
 * Takes files dropped anywhere on the page. Without a listener on the whole window
 * the browser would open a file that misses the target, and leave the app.
 */
export function DropZone({
  title,
  hint,
  onFiles,
}: {
  title: string;
  hint: string;
  onFiles: (files: File[]) => void;
}): ReactNode {
  const [active, setActive] = useState(false);
  const receive = useRef(onFiles);
  useEffect(() => {
    receive.current = onFiles;
  }, [onFiles]);

  useEffect(() => {
    // Every element the pointer crosses sends an enter and a leave; the drag is over the page while they differ.
    let depth = 0;
    const enter = (event: DragEvent): void => {
      if (hasFiles(event)) {
        event.preventDefault();
        depth += 1;
        setActive(true);
      }
    };
    const over = (event: DragEvent): void => {
      if (hasFiles(event)) {
        event.preventDefault();
      }
    };
    const leave = (event: DragEvent): void => {
      if (hasFiles(event)) {
        depth = Math.max(0, depth - 1);
        setActive(depth > 0);
      }
    };
    const drop = (event: DragEvent): void => {
      if (hasFiles(event)) {
        event.preventDefault();
        depth = 0;
        setActive(false);
        receive.current([...(event.dataTransfer?.files ?? [])]);
      }
    };
    window.addEventListener('dragenter', enter);
    window.addEventListener('dragover', over);
    window.addEventListener('dragleave', leave);
    window.addEventListener('drop', drop);
    return () => {
      window.removeEventListener('dragenter', enter);
      window.removeEventListener('dragover', over);
      window.removeEventListener('dragleave', leave);
      window.removeEventListener('drop', drop);
    };
  }, []);

  if (!active) {
    return null;
  }
  return (
    <div className="pointer-events-none fixed inset-0 z-40 flex items-center justify-center bg-background/80 p-6">
      <div className="flex w-full max-w-md flex-col items-center gap-4 rounded-lg border-2 border-dashed border-primary bg-card p-8 text-center shadow-lg">
        <span className="flex h-12 w-12 items-center justify-center rounded-full bg-primary-container text-primary-on-container">
          <UploadIcon />
        </span>
        <span className="flex min-w-0 max-w-full flex-col gap-1">
          <span className="break-words text-base font-medium" dir="auto">
            {title}
          </span>
          <span className="text-sm text-muted-foreground">{hint}</span>
        </span>
      </div>
    </div>
  );
}
