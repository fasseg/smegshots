export interface VisibleTile {
  assetId: string;
  /** Local day ("YYYY-MM-DD") of the tile's group. */
  day: string;
  /** The tile carries the hidden badge ("Show hidden"). */
  hidden: boolean;
}

/** The first tile of the asset grid that is not fully above the sticky top bar; null without a rendered grid. */
export function topVisibleTile(): VisibleTile | null {
  const top = document.querySelector('.topbar')?.getBoundingClientRect().bottom ?? 0;
  const below = (el: Element) => el.getBoundingClientRect().bottom > top;
  const sections = Array.from(document.querySelectorAll<HTMLElement>('section.day-group'));
  // Day groups follow each other down the page: binary search for the first one reaching below the bar.
  let low = 0;
  let high = sections.length;
  while (low < high) {
    const mid = (low + high) >> 1;
    const section = sections[mid];
    if (section !== undefined && below(section)) high = mid;
    else low = mid + 1;
  }
  const section = sections[low];
  const day = section?.dataset.day;
  if (section === undefined || day === undefined) return null;
  const tile = Array.from(section.querySelectorAll<HTMLElement>('[data-asset-id]')).find(below);
  const assetId = tile?.dataset.assetId;
  if (tile === undefined || assetId === undefined) return null;
  return { assetId, day, hidden: tile.querySelector('.tile-badge-hidden') !== null };
}
