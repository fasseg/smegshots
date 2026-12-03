import { useEffect } from 'react';
import { clearPosition, writePosition } from '../util/timelinePosition';
import { topVisibleTile } from '../util/visibleTile';

const THROTTLE_MS = 400;
// Scrolled this close to the top of the plain timeline counts as "at the newest items".
const TOP_PX = 8;

/**
 * While [active], remembers the topmost visible tile of the timeline for [userId] as the user scrolls ([listDay] is
 * the jumped-to day of the list, null for the plain timeline). The top of the plain timeline forgets the position;
 * hidden items are never recorded.
 */
export function useTrackPosition(userId: string | null, listDay: string | null, active: boolean): void {
  useEffect(() => {
    if (userId === null || !active) return;
    let timer: number | undefined;
    const record = () => {
      timer = undefined;
      if (listDay === null && window.scrollY <= TOP_PX) {
        clearPosition(userId);
        return;
      }
      const tile = topVisibleTile();
      if (tile !== null && !tile.hidden) writePosition(userId, { assetId: tile.assetId, day: tile.day, listDay, viewed: false });
    };
    const onScroll = () => {
      timer ??= window.setTimeout(record, THROTTLE_MS);
    };
    // A quick reload must not lose the last scroll.
    const flush = () => {
      if (timer === undefined) return;
      window.clearTimeout(timer);
      record();
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('pagehide', flush);
    return () => {
      window.removeEventListener('scroll', onScroll);
      window.removeEventListener('pagehide', flush);
      if (timer !== undefined) window.clearTimeout(timer);
    };
  }, [userId, listDay, active]);
}
