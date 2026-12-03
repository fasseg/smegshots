import { describe, expect, it } from 'vitest';
import { describeOrigin, effectiveOrigin, isOriginValue, originLabel } from './origin';

const LIB = '11111111-2222-3333-4444-555555555555';
const libraries = [{ id: LIB, name: 'Archive', fileCount: 2 }];

describe('origin filter', () => {
  it('accepts all, default and library ids only', () => {
    expect(isOriginValue('all')).toBe(true);
    expect(isOriginValue('default')).toBe(true);
    expect(isOriginValue(LIB)).toBe(true);
    expect(isOriginValue('elsewhere')).toBe(false);
    expect(isOriginValue(null)).toBe(false);
  });

  it('falls back to all for a library that is gone and when there are no libraries', () => {
    expect(effectiveOrigin(LIB, libraries)).toBe(LIB);
    expect(effectiveOrigin('default', libraries)).toBe('default');
    expect(effectiveOrigin('99999999-2222-3333-4444-555555555555', libraries)).toBe('all');
    expect(effectiveOrigin('default', [])).toBe('all');
  });

  it('labels the options and words the empty state', () => {
    expect(originLabel('all', libraries)).toBe('All origins');
    expect(originLabel('default', libraries)).toBe('Default');
    expect(originLabel(LIB, libraries)).toBe('Archive');
    expect(describeOrigin('all', libraries)).toBe('');
    expect(describeOrigin('default', libraries)).toBe('in the default store');
    expect(describeOrigin(LIB, libraries)).toBe('in Archive');
  });
});
