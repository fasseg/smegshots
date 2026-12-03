import { describe, expect, it } from 'vitest';
import { isDayKey, jumpDayOf, lastDayOfMonth, monthsWithCounts, timelinePath, todayKey } from './days';

describe('days', () => {
  it('accepts only real calendar days', () => {
    expect(isDayKey('2026-05-01')).toBe(true);
    expect(isDayKey('2024-02-29')).toBe(true);
    expect(isDayKey('2026-02-29')).toBe(false);
    expect(isDayKey('2026-5-1')).toBe(false);
    expect(isDayKey(null)).toBe(false);
  });

  it('computes the last day of a month', () => {
    expect(lastDayOfMonth(2026, 2)).toBe('2026-02-28');
    expect(lastDayOfMonth(2024, 2)).toBe('2024-02-29');
    expect(lastDayOfMonth(2026, 12)).toBe('2026-12-31');
  });

  it('round-trips the jumped day through the timeline path', () => {
    expect(timelinePath(null)).toBe('/');
    expect(jumpDayOf(timelinePath('2026-05-01'))).toBe('2026-05-01');
    expect(jumpDayOf('/')).toBeNull();
    expect(jumpDayOf('/?day=nonsense')).toBeNull();
    expect(jumpDayOf(null)).toBeNull();
  });

  it('sums day counts into months grouped by year, newest first', () => {
    const days = [
      { day: '2026-06-10', count: 1 },
      { day: '2025-12-31', count: 2 },
      { day: '2025-12-01', count: 3 },
      { day: '2025-03-12', count: 4 },
    ];
    expect(monthsWithCounts(days)).toEqual([
      { year: 2026, months: [{ month: 6, count: 1 }] },
      {
        year: 2025,
        months: [
          { month: 12, count: 5 },
          { month: 3, count: 4 },
        ],
      },
    ]);
    expect(monthsWithCounts([])).toEqual([]);
  });

  it('formats today in the browser zone', () => {
    expect(todayKey(new Date(2026, 0, 5))).toBe('2026-01-05');
  });
});
