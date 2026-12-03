import { isDayKey } from './days';

/** Where the user last was in the timeline, kept per user in localStorage so a reload or restart returns there. */
export interface TimelinePosition {
  assetId: string;
  /** Local day ("YYYY-MM-DD") of that asset: the day the timeline is reopened at. */
  day: string;
  /** The `?day=` of the list it was recorded in, null for the plain timeline. */
  listDay: string | null;
  /** Recorded by the viewer rather than by scrolling; the tile is flashed on return. */
  viewed: boolean;
}

const storageKey = (userId: string) => `smegshots.timelinePosition.${userId}`;

export function readPosition(userId: string | null): TimelinePosition | null {
  if (userId === null) return null;
  try {
    const raw: unknown = JSON.parse(localStorage.getItem(storageKey(userId)) ?? 'null');
    if (typeof raw !== 'object' || raw === null) return null;
    const { assetId, day, listDay, viewed } = raw as Partial<TimelinePosition>;
    if (typeof assetId !== 'string' || assetId === '' || !isDayKey(day)) return null;
    return { assetId, day, listDay: isDayKey(listDay) ? listDay : null, viewed: viewed === true };
  } catch {
    return null;
  }
}

export function writePosition(userId: string | null, position: TimelinePosition): void {
  if (userId === null) return;
  try {
    localStorage.setItem(storageKey(userId), JSON.stringify(position));
  } catch {
    // Storage unavailable (private mode); the position is just not remembered.
  }
}

export function clearPosition(userId: string | null): void {
  if (userId === null) return;
  try {
    localStorage.removeItem(storageKey(userId));
  } catch {
    // Nothing to forget.
  }
}

/**
 * The position to reopen the timeline at, given the `?day=` of the URL: the plain timeline, the list the position was
 * recorded in or its own day resume; a link to another day wins.
 */
export function resumeTarget(position: TimelinePosition | null, urlDay: string | null): TimelinePosition | null {
  if (position === null) return null;
  return urlDay === null || urlDay === position.listDay || urlDay === position.day ? position : null;
}

// Once per page load: later visits of the timeline start where the navigation says.
const resume = { done: false };

export const resumePending = (): boolean => !resume.done;

export function consumeResume(): void {
  resume.done = true;
}

/** Allows a resume again (logout, tests). */
export function resetResume(): void {
  resume.done = false;
}
