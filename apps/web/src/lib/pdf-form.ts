import { MAX_TITLE_LENGTH } from '@scanova/contracts/documents';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import type { OpenPdf } from './unlock-pdf';

/** What pdf.js says about something on a page, as far as fields go. */
export interface PageField {
  readonly id: string;
  readonly subtype: string;
  /** `Tx` text, `Btn` box, radio button or push button, `Ch` list, `Sig` signature. */
  readonly fieldType?: string | null;
  readonly fieldName?: string;
  /** The name its author gave it for people. */
  readonly alternativeText?: string;
  readonly readOnly?: boolean;
  readonly required?: boolean;
  readonly hidden?: boolean;
  readonly pushButton?: boolean;
  readonly radioButton?: boolean;
  readonly buttonValue?: string | null;
  /** Left, bottom, right, top, in the page's own units. */
  readonly rect: readonly [number, number, number, number];
}

const FILLABLE = new Set(['text', 'checkbox', 'radiobutton', 'combobox', 'listbox']);

/** Whether a PDF has anything to fill in. `fields` is what pdf.js's `getFieldObjects` gives. */
export function hasFieldsToFill(fields: ReadonlyMap<string, readonly object[]> | null): boolean {
  return [...(fields?.values() ?? [])]
    .flat()
    .some((field: { type?: string; editable?: boolean }) => {
      return field.type !== undefined && FILLABLE.has(field.type) && field.editable !== false;
    });
}

/** Text, boxes and lists: what is laid over the page as something to fill in. */
export function isInput(field: PageField): boolean {
  return field.subtype === 'Widget' && field.fieldType !== 'Sig' && field.pushButton !== true;
}

export function isFillable(field: PageField): boolean {
  return isInput(field) && field.readOnly !== true && field.hidden !== true;
}

/** What a screen reader calls a field: its author's words, or the best that can be made of its name. */
export function fieldLabel(field: PageField): string {
  const named =
    field.alternativeText?.trim() ||
    // "form1[0].page1[0].Full_name[0]"
    (field.fieldName?.split('.').at(-1) ?? '')
      .replace(/\[\d+\]$/u, '')
      .replace(/[_-]+/gu, ' ')
      .trim() ||
    'Field without a name';
  return field.radioButton === true && field.buttonValue ? `${named}: ${field.buttonValue}` : named;
}

/** Like the phone's: the empty form stays, the filled one is a document of its own. */
export function filledTitle(title: string): string {
  const suffix = ' – filled in';
  return `${title.slice(0, MAX_TITLE_LENGTH - suffix.length).trimEnd()}${suffix}`;
}

/** The PDF with what was filled in, still a form. Opened once more, to be sure that it is whole. */
export async function writeFilledForm(
  form: PDFDocumentProxy,
  open: OpenPdf,
): Promise<Uint8Array<ArrayBuffer>> {
  const bytes = Uint8Array.from(await form.saveDocument());
  // A copy, because pdf.js moves the bytes it is given to its worker.
  const written = await open(bytes.slice());
  try {
    if (written.numPages !== form.numPages) {
      throw new Error('The filled-in PDF is not complete.');
    }
  } finally {
    await written.loadingTask.destroy();
  }
  return bytes;
}
