import { readFile } from 'node:fs/promises';
import { MAX_TITLE_LENGTH } from '@scanova/contracts/documents';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { beforeAll, describe, expect, it } from 'vitest';
import {
  fieldLabel,
  filledTitle,
  hasFieldsToFill,
  isFillable,
  writeFilledForm,
  type PageField,
} from './pdf-form';
import { pdfJsForTests } from './test-pdfjs';
import type { OpenPdf } from './unlock-pdf';

let open: OpenPdf;
beforeAll(async () => {
  open = await pdfJsForTests();
});

async function openFixture(name: string): Promise<PDFDocumentProxy> {
  return open(new Uint8Array(await readFile(new URL(`fixtures/${name}`, import.meta.url))));
}

async function fieldsOf(pdf: PDFDocumentProxy): Promise<PageField[]> {
  const pages = await Promise.all(
    Array.from({ length: pdf.numPages }, async (_, index) =>
      (await pdf.getPage(index + 1)).getAnnotations(),
    ),
  );
  return pages.flat() as PageField[];
}

const field = (change: Partial<PageField>): PageField => ({
  id: '1R',
  subtype: 'Widget',
  fieldType: 'Tx',
  rect: [0, 0, 10, 10],
  ...change,
});

describe('a form in the browser', () => {
  it('knows a PDF with fields from one without', async () => {
    const asked = async (name: string): Promise<boolean> =>
      hasFieldsToFill(await (await openFixture(name)).getFieldObjects());
    expect(await asked('form.pdf')).toBe(true);
    expect(await asked('scan-from-phone.pdf')).toBe(false);
    expect(hasFieldsToFill(new Map([['a', [{ type: 'text', editable: false }]]]))).toBe(false);
    expect(hasFieldsToFill(new Map([['a', [{ type: 'signature' }, { type: 'button' }]]]))).toBe(
      false,
    );
  });

  it('names fields for a screen reader', () => {
    expect(fieldLabel(field({ alternativeText: 'Full name', fieldName: 'f1' }))).toBe('Full name');
    expect(fieldLabel(field({ fieldName: 'form1[0].page1[0].Last_name[0]' }))).toBe('Last name');
    expect(
      fieldLabel(field({ alternativeText: 'Kind', radioButton: true, buttonValue: 'Child' })),
    ).toBe('Kind: Child');
    expect(fieldLabel(field({}))).toBe('Field without a name');
  });

  it('writes what was filled in, and the result is still a form', async () => {
    const form = await openFixture('form.pdf');
    const fields = await fieldsOf(form);
    const find = (name: string, value?: string): PageField =>
      fields.find(
        (one) => one.fieldName === name && (value === undefined || one.buttonValue === value),
      )!;
    form.annotationStorage.setValue(find('name').id, { value: 'Zoë Müller' });
    form.annotationStorage.setValue(find('news').id, { value: true });
    form.annotationStorage.setValue(find('kind', 'Child').id, { value: true });
    form.annotationStorage.setValue(find('branch').id, { value: 'North' });
    form.annotationStorage.setValue(find('contact').id, { value: 'Page two' });

    const again = await open(await writeFilledForm(form, open));

    const values = new Map(
      ((await fieldsOf(again)) as (PageField & { fieldValue?: unknown })[]).map((one) => [
        one.fieldName,
        one.fieldValue,
      ]),
    );
    expect(values.get('name')).toBe('Zoë Müller');
    expect(values.get('news')).not.toBe('Off');
    expect(values.get('kind')).toBe('Child');
    expect(values.get('branch')).toEqual(['North']);
    expect(values.get('contact')).toBe('Page two');
    expect((await fieldsOf(again)).filter(isFillable)).toHaveLength(
      fields.filter(isFillable).length,
    );
  });

  it('gives the new document a title that is not too long', () => {
    expect(filledTitle('Membership')).toBe('Membership – filled in');
    expect(filledTitle('x'.repeat(MAX_TITLE_LENGTH))).toHaveLength(MAX_TITLE_LENGTH);
  });
});
