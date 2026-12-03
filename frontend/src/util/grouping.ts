import type { Asset } from '../api/types';

export interface DayGroup {
  /** "YYYY-MM-DD" from takenAtLocal. */
  day: string;
  items: Asset[];
}

/** Groups assets into consecutive runs sharing the same local calendar day, preserving order. */
export function groupByDay(assets: readonly Asset[]): DayGroup[] {
  const groups: DayGroup[] = [];
  for (const asset of assets) {
    const day = asset.takenAtLocal.slice(0, 10);
    const last = groups[groups.length - 1];
    if (last !== undefined && last.day === day) {
      last.items.push(asset);
    } else {
      groups.push({ day, items: [asset] });
    }
  }
  return groups;
}
