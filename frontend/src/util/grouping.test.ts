import { describe, expect, it } from 'vitest';
import { groupByDay } from './grouping';
import { makeAsset } from '../test/fixtures';

describe('groupByDay', () => {
  it('returns no groups for an empty list', () => {
    expect(groupByDay([])).toEqual([]);
  });

  it('groups consecutive assets by local calendar day', () => {
    const assets = [
      makeAsset({ id: 'a', takenAtLocal: '2026-05-02T23:59:00' }),
      makeAsset({ id: 'b', takenAtLocal: '2026-05-02T08:00:00' }),
      makeAsset({ id: 'c', takenAtLocal: '2026-05-01T00:00:01' }),
    ];
    const groups = groupByDay(assets);
    expect(groups.map((g) => g.day)).toEqual(['2026-05-02', '2026-05-01']);
    expect(groups[0]?.items.map((a) => a.id)).toEqual(['a', 'b']);
    expect(groups[1]?.items.map((a) => a.id)).toEqual(['c']);
  });

  it('uses the local wall-clock day, not the UTC instant', () => {
    const asset = makeAsset({ takenAt: '2026-05-01T23:30:00Z', takenAtLocal: '2026-05-02T01:30:00' });
    expect(groupByDay([asset])[0]?.day).toBe('2026-05-02');
  });
});
