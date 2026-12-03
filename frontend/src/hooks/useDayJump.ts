import { useCallback, useLayoutEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { isDayKey, timelinePath } from '../util/days';
import type { PagesData } from './useAssetPages';
import { pendingRestore, revealTile } from './useListScroll';

// Breathing room between the sticky top bar and the day header.
const DAY_GAP_PX = 8;

/** The jumped-to day in the URL (`<base>?day=YYYY-MM-DD`) with actions to jump and to return to the newest items. */
export function useDayJump(base = '/') {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const raw = params.get('day');
  const day = isDayKey(raw) ? raw : null;
  // Counts jumps so jumping to the shown day again scrolls back to it.
  const [jumps, setJumps] = useState(0);

  const jump = useCallback(
    (target: string) => {
      setJumps((n) => n + 1);
      void navigate(timelinePath(target, base));
    },
    [navigate, base],
  );
  // Already on the plain list: only the scroll position is left to reset.
  const backToNewest = useCallback(() => {
    if (day === null) window.scrollTo(0, 0);
    else void navigate(timelinePath(null, base));
  }, [navigate, base, day]);

  // Leaving a jumped view (button or browser Back) starts at the top.
  const previousDay = useRef(day);
  useLayoutEffect(() => {
    if (previousDay.current !== null && day === null) window.scrollTo(0, 0);
    previousDay.current = day;
  }, [day]);

  return { day, jumps, jump, backToNewest };
}

/** Local day of the first item of the page the jump started with, i.e. the target day or the closest earlier one. */
function startDay(data: PagesData | undefined): string | null {
  if (data === undefined) return null;
  const index = data.pageParams.findIndex((param) => 'day' in param);
  return data.pages[index]?.items[0]?.takenAtLocal.slice(0, 10) ?? null;
}

/** Scrolls so the header of [day] sits right below the sticky top bar. */
function scrollToDay(day: string): void {
  const section = document.querySelector(`[data-day="${day}"]`);
  if (section === null) return;
  const top = document.querySelector('.topbar')?.getBoundingClientRect().bottom ?? 0;
  window.scrollTo(0, Math.max(0, Math.round(window.scrollY + section.getBoundingClientRect().top - top - DAY_GAP_PX)));
}

/** The tile a resumed timeline scrolls to after its day; flashed when the viewer showed it last. */
export interface ResumeTile {
  assetId: string;
  flash: boolean;
}

/**
 * Once the jumped list has loaded, scrolls its start day to the top; again for every new [target] (a new jump, filter
 * or feed). Skipped when the list gets its position back from the viewer.
 */
export function useScrollToJumpedDay(target: string | null, scrollKey: string, data: PagesData | undefined, resume: ResumeTile | null = null): void {
  const [restoring] = useState(() => pendingRestore(scrollKey));
  const scrolled = useRef<string | null>(restoring ? target : null);
  const resumed = useRef(restoring);
  const day = startDay(data);
  useLayoutEffect(() => {
    if (target === null || day === null || scrolled.current === target) return;
    scrolled.current = target;
    scrollToDay(day);
    // A resumed timeline goes on to the remembered tile, once; without it the day header stays.
    if (resume !== null && !resumed.current) revealTile(resume.assetId, 'top', resume.flash);
    resumed.current = true;
  }, [target, day, resume]);
}
