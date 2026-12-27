'use client';

import type { PDFDocumentProxy, RenderTask } from 'pdfjs-dist';
import { useEffect, useEffectEvent, useRef, type ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { loadPdfJs } from '@/lib/pdf';

/** By the field's id: the pictures of a form's boxes and buttons, each on a canvas of its own. */
export type OwnCanvases = Map<string, HTMLCanvasElement>;

/**
 * Draws one PDF page into a canvas at `cssWidth` CSS pixels (sharp on high-DPI
 * screens). The size is applied through the CSSOM, which the strict CSP allows.
 */
export function PageCanvas({
  pdf,
  pageNumber,
  cssWidth,
  maxHeight = Number.POSITIVE_INFINITY,
  turn = 0,
  label,
  className,
  ownCanvases,
  onDrawn,
}: {
  pdf: PDFDocumentProxy;
  pageNumber: number;
  cssWidth: number;
  /** Where the page must fit into a box: narrower than `cssWidth` when it would be higher. */
  maxHeight?: number;
  /** Turned further than the PDF says, in clockwise degrees. */
  turn?: number;
  /** Empty for a decorative copy (thumbnails, whose button is labelled). */
  label: string;
  className?: string;
  /** For a form that is being filled in: leaves its fields off the page, and puts their pictures here. */
  ownCanvases?: OwnCanvases;
  onDrawn?: () => void;
}): ReactNode {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const drawn = useEffectEvent(() => {
    onDrawn?.();
  });

  useEffect(() => {
    const canvas = canvasRef.current;
    if (canvas === null || cssWidth <= 0) {
      return;
    }
    let cancelled = false;
    let task: RenderTask | null = null;
    void (async () => {
      try {
        const [{ AnnotationMode }, page] = await Promise.all([
          loadPdfJs(),
          pdf.getPage(pageNumber),
        ]);
        if (cancelled) {
          return;
        }
        const rotation = (page.rotate + turn) % 360;
        const base = page.getViewport({ scale: 1, rotation });
        const viewport = page.getViewport({
          scale: Math.min(cssWidth / base.width, maxHeight / base.height),
          rotation,
        });
        const ratio = Math.min(window.devicePixelRatio || 1, 3);
        canvas.width = Math.max(1, Math.floor(viewport.width * ratio));
        canvas.height = Math.max(1, Math.floor(viewport.height * ratio));
        canvas.style.width = `${Math.floor(viewport.width)}px`;
        canvas.style.height = `${Math.floor(viewport.height)}px`;
        task = page.render({
          canvas,
          viewport,
          background: '#ffffff',
          ...(ownCanvases === undefined
            ? {}
            : {
                annotationMode: AnnotationMode.ENABLE_FORMS,
                annotationCanvasMap: ownCanvases,
              }),
          ...(ratio === 1 ? {} : { transform: [ratio, 0, 0, ratio, 0, 0] }),
        });
        await task.promise;
        drawn();
      } catch {
        // Cancelled by a newer render (resize, zoom, page change), or the document closed.
      }
    })();
    return () => {
      cancelled = true;
      task?.cancel();
    };
  }, [pdf, pageNumber, cssWidth, maxHeight, turn, ownCanvases]);

  return (
    <canvas
      ref={canvasRef}
      {...(label === '' ? { 'aria-hidden': true } : { role: 'img', 'aria-label': label })}
      className={cn('block max-w-none bg-white', className)}
    />
  );
}
