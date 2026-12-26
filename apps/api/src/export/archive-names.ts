/** Longest name before a counter and an extension, in characters and in UTF-8 bytes. */
const MAX_CHARACTERS = 100;
/** File systems stop at 255 bytes; this leaves room for " (1234).pdf". */
const MAX_BYTES = 200;

/**
 * What Windows, macOS, Linux or Android reject in a name, or what would make a
 * name read differently from what it is (line breaks, direction overrides).
 */
const REJECTED =
  /[\p{Cc}\p{Cs}\p{Zl}\p{Zp}\u200e\u200f\u202a-\u202e\u2066-\u2069\ufeff<>:"/\\|?*]/gu;
/** Names Windows keeps for devices, also when an extension follows. */
const RESERVED = /^(?:con|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³])(?:\.|$)/iu;

/** `text` as the name of a file or folder on any computer. Never empty, never `.` or `..`. */
export function safeName(text: string, fallback: string): string {
  const cleaned = trimmed(text.normalize('NFC').replace(REJECTED, ' ').replace(/\s+/gu, ' '));
  const name = trimmed(shortened(cleaned));
  if (name === '') {
    return fallback;
  }
  return RESERVED.test(name) ? `_${name}` : name;
}

/** Windows drops dots and spaces at the end; a dot at the start hides a file elsewhere. */
function trimmed(name: string): string {
  return name.replace(/^[. ]+|[. ]+$/gu, '');
}

function shortened(name: string): string {
  let result = '';
  let bytes = 0;
  let characters = 0;
  for (const character of name) {
    bytes += Buffer.byteLength(character);
    characters += 1;
    if (bytes > MAX_BYTES || characters > MAX_CHARACTERS) {
      break;
    }
    result += character;
  }
  return result;
}

/**
 * Hands out one path per document: `Folder/Title.pdf`, or `Title.pdf` for a
 * document without a folder. Two documents never get the same path, also not on
 * file systems that ignore upper and lower case: the second gets " (2)". The phone
 * builds the same archive (`ArchiveNames.kt`); keep the two in step.
 */
export class ArchiveNames {
  private readonly root = new UniqueNames();
  private readonly folders = new Map<
    string,
    { readonly path: string; readonly names: UniqueNames }
  >();

  /** `taken`: names at the top level that the archive needs for itself. */
  public constructor(taken: readonly string[]) {
    for (const name of taken) {
      this.root.next(name, '');
    }
  }

  public pdf(folder: string | null, title: string): string {
    const name = safeName(title, 'Document');
    if (folder === null) {
      return this.root.next(name, '.pdf');
    }
    let directory = this.folders.get(folder);
    if (directory === undefined) {
      directory = {
        path: this.root.next(safeName(folder, 'Folder'), ''),
        names: new UniqueNames(),
      };
      this.folders.set(folder, directory);
    }
    return `${directory.path}/${directory.names.next(name, '.pdf')}`;
  }
}

class UniqueNames {
  private readonly taken = new Set<string>();

  public next(base: string, extension: string): string {
    let candidate = `${base}${extension}`;
    for (let counter = 2; this.taken.has(candidate.toLowerCase()); counter += 1) {
      candidate = `${base} (${counter})${extension}`;
    }
    this.taken.add(candidate.toLowerCase());
    return candidate;
  }
}
