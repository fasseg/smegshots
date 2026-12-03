import { describe, expect, it } from 'vitest';
import { formatDayHeader, formatDuration, formatLocalDateTime, humanSize } from './format';

describe('humanSize', () => {
  it('formats bytes, kilobytes and megabytes', () => {
    expect(humanSize(0)).toBe('0 B');
    expect(humanSize(999)).toBe('999 B');
    expect(humanSize(1024)).toBe('1.0 KB');
    expect(humanSize(1536)).toBe('1.5 KB');
    expect(humanSize(10 * 1024)).toBe('10 KB');
    expect(humanSize(1234567)).toBe('1.2 MB');
    expect(humanSize(5 * 1024 ** 3)).toBe('5.0 GB');
  });

  it('returns a dash for invalid input', () => {
    expect(humanSize(-1)).toBe('-');
    expect(humanSize(Number.NaN)).toBe('-');
  });
});

describe('formatDuration', () => {
  it('formats seconds, minutes and hours', () => {
    expect(formatDuration(0)).toBe('0:00');
    expect(formatDuration(7_499)).toBe('0:07');
    expect(formatDuration(754_000)).toBe('12:34');
    expect(formatDuration(3_661_000)).toBe('1:01:01');
  });
});

describe('date formatting', () => {
  it('formats a day header from the local date key', () => {
    expect(formatDayHeader('2026-05-01')).toBe('Friday, 1 May 2026');
  });

  it('formats a local date-time without zone conversion', () => {
    expect(formatLocalDateTime('2026-05-01T12:15:30')).toBe('1 May 2026, 12:15:30');
  });
});
