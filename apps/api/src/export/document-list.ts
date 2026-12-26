import type { Document } from '@scanova/contracts/documents';
import type { ReminderKind } from '@scanova/contracts/enums';

/** Why a document is not, or not completely, in the archive. */
export type ExportProblem = 'NOT_UPLOADED' | 'UNREADABLE' | 'DAMAGED';

export interface ExportedDocument {
  readonly document: Document;
  /** Its path in the archive; null when it has no file there. */
  readonly file: string | null;
  problem: ExportProblem | null;
}

export const LIST_FILE_NAME = 'Documents.csv';
export const PROBLEMS_FILE_NAME = 'Not everything is here.txt';

const PROBLEM_TEXT: Readonly<Record<ExportProblem, string>> = {
  NOT_UPLOADED: 'Not on the server yet. It is on the phone it was scanned with.',
  UNREADABLE: 'The server could not read the file.',
  DAMAGED: 'The file is damaged. Only the first part of it is here.',
};

const REMINDER_TEXT: Readonly<Record<ReminderKind, string>> = {
  DUE: 'Due',
  EXPIRY: 'Expires',
  OTHER: 'Reminder',
};

const COLUMNS = [
  'File',
  'Title',
  'Folder',
  'Tags',
  'Favourite',
  'Scanned (UTC)',
  'Pages',
  'Note',
  'Reminder date',
  'Reminder about',
  'Remind days before',
  'Problem',
] as const;

/**
 * What a PDF cannot carry (folder, tags, note, reminder), as a table every
 * spreadsheet program opens. The byte order mark makes Excel read it as UTF-8.
 */
export function documentList(documents: readonly ExportedDocument[]): Buffer {
  const rows = documents.map(({ document, file, problem }) => [
    file ?? '',
    document.title,
    document.folder ?? '',
    document.tags.join(', '),
    document.favorite ? 'Yes' : '',
    document.capturedAt.slice(0, 16).replace('T', ' '),
    String(document.pageCount),
    document.note,
    document.reminder?.date ?? '',
    document.reminder === null ? '' : REMINDER_TEXT[document.reminder.kind],
    document.reminder === null ? '' : String(document.reminder.daysBefore),
    problem === null ? '' : PROBLEM_TEXT[problem],
  ]);
  const lines = [COLUMNS, ...rows].map((cells) => cells.map(csvCell).join(','));
  return Buffer.from(`\ufeff${lines.join('\r\n')}\r\n`, 'utf8');
}

/** Says in plain words what is missing; null when everything is there. */
export function problemList(documents: readonly ExportedDocument[]): Buffer | null {
  const lines = documents.flatMap(({ document, problem }) =>
    problem === null ? [] : [`- ${oneLine(document.title)}: ${PROBLEM_TEXT[problem]}`],
  );
  if (lines.length === 0) {
    return null;
  }
  const text = [
    'These documents are missing here, or not complete:',
    '',
    ...lines,
    '',
    'Everything else was saved.',
    '',
  ].join('\r\n');
  return Buffer.from(`\ufeff${text}`, 'utf8');
}

/**
 * A cell that starts like a formula would be run by a spreadsheet program; an
 * apostrophe in front makes it text again.
 */
function csvCell(value: string): string {
  const text = /^[=+\-@\t\r]/u.test(value) ? `'${value}` : value;
  return /[",;\r\n]/u.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
}

function oneLine(text: string): string {
  return text.replace(/\s+/gu, ' ');
}
