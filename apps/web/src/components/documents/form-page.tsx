'use client';

import type { AnnotationLayer, PDFDocumentProxy } from 'pdfjs-dist';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { loadPdfJs } from '@/lib/pdf';
import { fieldLabel, isFillable, isInput, type PageField } from '@/lib/pdf-form';
import { PageCanvas, type OwnCanvases } from './page-canvas';
import './form-page.css';

/**
 * One page of a form: the paper, and over it the fields as ordinary inputs. What is
 * typed is kept in the PDF's `annotationStorage`, so it is still there when the page is
 * shown again. Give it the page number as its `key`.
 */
export function FormPage({
  form,
  pageNumber,
  cssWidth,
  onFields,
}: {
  form: PDFDocumentProxy;
  pageNumber: number;
  cssWidth: number;
  /** How many fields can be filled in here, and whether some must be. */
  onFields: (fields: { readonly count: number; readonly required: boolean }) => void;
}): ReactNode {
  const holderRef = useRef<HTMLDivElement>(null);
  const layerRef = useRef<AnnotationLayer | null>(null);
  const [ownCanvases] = useState<OwnCanvases>(() => new Map());

  useEffect(() => {
    const div = document.createElement('div');
    div.className = 'form-fields';
    holderRef.current?.append(div);
    let cancelled = false;
    void drawFields(form, pageNumber, div, ownCanvases).then(({ layer, fields }) => {
      if (!cancelled) {
        layerRef.current = layer;
        layer.refreshCanvases();
        const open = fields.filter(isFillable);
        onFields({ count: open.length, required: open.some(({ required }) => required === true) });
      }
    });
    return () => {
      cancelled = true;
      layerRef.current = null;
      div.remove();
    };
  }, [form, pageNumber, ownCanvases, onFields]);

  useEffect(() => {
    let cancelled = false;
    void form.getPage(pageNumber).then((page) => {
      const base = page.getViewport({ scale: 1 });
      if (!cancelled) {
        const style = holderRef.current?.style;
        style?.setProperty('--total-scale-factor', String((cssWidth / base.width) * page.userUnit));
        style?.setProperty('--scale-round-x', '1px');
        style?.setProperty('--scale-round-y', '1px');
      }
    });
    return () => {
      cancelled = true;
    };
  }, [form, pageNumber, cssWidth]);

  return (
    <div ref={holderRef} className="relative w-fit">
      <PageCanvas
        pdf={form}
        pageNumber={pageNumber}
        cssWidth={cssWidth}
        label={`Page ${pageNumber} of the form`}
        ownCanvases={ownCanvases}
        onDrawn={() => {
          layerRef.current?.refreshCanvases();
        }}
      />
    </div>
  );
}

async function drawFields(
  form: PDFDocumentProxy,
  pageNumber: number,
  div: HTMLDivElement,
  ownCanvases: OwnCanvases,
): Promise<{ layer: AnnotationLayer; fields: readonly PageField[] }> {
  const [pdfjs, page, fieldObjects] = await Promise.all([
    loadPdfJs(),
    form.getPage(pageNumber),
    form.getFieldObjects(),
  ]);
  const storage = form.annotationStorage;
  const all = (await page.getAnnotations()) as PageField[];
  const fields = all.filter(isInput).map((field) =>
    // pdf.js prefers the text the PDF came with over what was typed since.
    storage.has(field.id) ? { ...field, textContent: undefined } : field,
  );
  const viewport = page.getViewport({ scale: 1 }).clone({ dontFlip: true });
  const layer = new pdfjs.AnnotationLayer({
    div,
    page,
    viewport,
    annotationStorage: storage,
    annotationCanvasMap: ownCanvases,
    linkService: {},
    accessibilityManager: null,
    annotationEditorUIManager: null,
    structTreeLayer: null,
    commentManager: null,
  });
  await layer.render({
    div,
    page,
    viewport,
    annotations: fields,
    linkService: {} as never,
    renderForms: true,
    enableAnnotationEditing: false,
    // Programs inside a PDF never run here.
    enableScripting: false,
    hasJSActions: false,
    fieldObjects: fieldObjects,
  });
  for (const field of fields) {
    div
      .querySelector(`[data-element-id="${field.id}"]`)
      ?.setAttribute('aria-label', fieldLabel(field));
  }
  // Push buttons do nothing here, but they can carry a picture that belongs to the page.
  const [left, bottom, right, top] = page.view as [number, number, number, number];
  for (const { id, rect, pushButton } of all) {
    if (pushButton === true) {
      const place = document.createElement('section');
      place.dataset.annotationId = id;
      place.style.left = `${(100 * (rect[0] - left)) / (right - left)}%`;
      place.style.top = `${(100 * (top - rect[3])) / (top - bottom)}%`;
      place.style.width = `${(100 * (rect[2] - rect[0])) / (right - left)}%`;
      place.style.height = `${(100 * (rect[3] - rect[1])) / (top - bottom)}%`;
      div.append(place);
    }
  }
  return { layer, fields };
}
