import { describe, expect, it } from 'vitest';
import { tabAfterKey } from './tab-list';

describe('the keys of a tab list', () => {
  it('go round in both directions, and to both ends', () => {
    expect(tabAfterKey('ArrowRight', 0, 3)).toBe(1);
    expect(tabAfterKey('ArrowRight', 2, 3)).toBe(0);
    expect(tabAfterKey('ArrowLeft', 0, 3)).toBe(2);
    expect(tabAfterKey('Home', 2, 3)).toBe(0);
    expect(tabAfterKey('End', 0, 3)).toBe(2);
  });

  it('leave every other key alone', () => {
    expect(tabAfterKey('Tab', 0, 3)).toBeNull();
    expect(tabAfterKey('ArrowDown', 0, 3)).toBeNull();
  });
});
