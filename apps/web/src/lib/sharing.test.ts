import type { ShareLink } from '@scanova/contracts/sharing';
import { describe, expect, it } from 'vitest';
import { appInvitationHref, linkTitle, openedText, secretFromHash } from './sharing';
import { LinkFormSchema } from './validation';

const SECRET = 'aB3_-'.repeat(5).slice(0, 22);

describe('the secret in an address', () => {
  it('is read with and without the #', () => {
    expect(secretFromHash(`#${SECRET}`)).toBe(SECRET);
    expect(secretFromHash(SECRET)).toBe(SECRET);
  });

  it.each(['', '#', `#${SECRET.slice(1)}`, `#${SECRET}x`, `#${SECRET.slice(1)}.`, `##${SECRET}`])(
    'is not complete in "%s"',
    (hash) => {
      expect(secretFromHash(hash)).toBeNull();
    },
  );

  it('survives the way into the app as one parameter', () => {
    const address = `https://scanova.example.org/app/join/1#${SECRET}`;
    const link = new URL(appInvitationHref(address));
    expect(link.protocol).toBe('scanova:');
    expect(link.hash).toBe('');
    expect(link.searchParams.get('address')).toBe(address);
  });
});

describe('what a link is called', () => {
  const titled = (...titles: string[]): Pick<ShareLink, 'documents'> => ({
    documents: titles.map((title) => ({ id: title, title })),
  });

  it('names one or two documents and counts the rest', () => {
    expect(linkTitle(titled('Lease'))).toBe('Lease');
    expect(linkTitle(titled('Lease', 'Receipt'))).toBe('Lease and Receipt');
    expect(linkTitle(titled('Lease', 'Receipt', 'Passport'))).toBe('Lease and 2 more');
    expect(linkTitle(titled())).toBe('No documents left');
  });

  it('says how often it was opened', () => {
    expect(openedText(0)).toBe('Not opened yet');
    expect(openedText(1)).toBe('Opened 1 time');
    expect(openedText(4)).toBe('Opened 4 times');
  });
});

describe('the form for a link', () => {
  const values = { days: '7', withPassword: true, password: 'blue-tree' };

  it('wants a password that is long enough, but only when the box is ticked', () => {
    expect(LinkFormSchema.safeParse(values).success).toBe(true);
    expect(LinkFormSchema.safeParse({ ...values, password: 'blue' }).success).toBe(false);
    expect(LinkFormSchema.safeParse({ ...values, password: '' }).success).toBe(false);
    expect(
      LinkFormSchema.safeParse({ ...values, withPassword: false, password: 'blue' }).success,
    ).toBe(true);
  });
});
