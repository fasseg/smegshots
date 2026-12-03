import { useCallback, useLayoutEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router';

/** Location state a list page hands to the viewer; its presence means "opened from that list in this tab". */
export interface ViewerState {
  from: string;
}

/** The list path the viewer was opened from, or null for a deep link or reload without state. */
export function viewerOrigin(state: unknown): string | null {
  if (typeof state !== 'object' || state === null) return null;
  const from = (state as Partial<ViewerState>).from;
  return typeof from === 'string' ? from : null;
}

/** Identity of a list as shown: its path plus filters and feed. */
export const listScrollKey = (path: string, ...parts: string[]) => [path, ...parts].join('|');

export const HIGHLIGHT_CLASS = 'tile-highlight';
export const HIGHLIGHT_MS = 1500;
const RESTORE_TIMEOUT_MS = 1000;

interface ScrollEntry {
  key: string;
  y: number;
  openedId: string;
  lastId: string;
}

// One slot: only the list the viewer was last opened from gets its position back.
const store: { entry: ScrollEntry | null } = { entry: null };

/** Records the asset the viewer shows, so the list can reveal it on return. */
export function noteViewed(id: string): void {
  if (store.entry !== null && store.entry.lastId !== id) store.entry = { ...store.entry, lastId: id };
}

/** True when the list with this key will get its position back from the viewer, so it must not scroll elsewhere. */
export function pendingRestore(key: string): boolean {
  return store.entry?.key === key;
}

/** Forgets the stored position (tests). */
export function resetListScroll(): void {
  store.entry = null;
}

// Breathing room between the sticky top bar and a tile scrolled to the top.
const TILE_GAP_PX = 8;

/**
 * Brings the tile of [id] into view and flashes it; false when it is not rendered. 'center' only scrolls when the
 * tile is off screen, 'top' always puts it right below the sticky top bar.
 */
export function revealTile(id: string, align: 'center' | 'top' = 'center', flash = true): boolean {
  const tile = Array.from(document.querySelectorAll<HTMLElement>('[data-asset-id]')).find((el) => el.dataset.assetId === id);
  if (tile === undefined) return false;
  const rect = tile.getBoundingClientRect();
  // The sticky top bar covers the top of the viewport.
  const top = document.querySelector('.topbar')?.getBoundingClientRect().bottom ?? 0;
  if (align === 'top') window.scrollTo(0, Math.max(0, Math.round(window.scrollY + rect.top - top - TILE_GAP_PX)));
  else if (rect.top < top || rect.bottom > window.innerHeight) tile.scrollIntoView({ block: 'center' });
  if (flash) {
    tile.classList.add(HIGHLIGHT_CLASS);
    window.setTimeout(() => tile.classList.remove(HIGHLIGHT_CLASS), HIGHLIGHT_MS);
  }
  return true;
}

/** Reveals the last viewed tile when it differs from the one opened. */
function reveal({ openedId, lastId }: ScrollEntry): void {
  if (lastId !== openedId) revealTile(lastId);
}

/**
 * Returns a function that reveals a tile once the list has rendered its next change, e.g. after hidden tiles left;
 * [items] is the list as rendered.
 */
export function useRevealTile(items: readonly unknown[]): (id: string | null) => void {
  const pending = useRef<string | null>(null);
  useLayoutEffect(() => {
    const id = pending.current;
    if (id === null) return;
    pending.current = null;
    revealTile(id);
  }, [items]);
  return useCallback((id: string | null) => {
    pending.current = id;
  }, []);
}

/**
 * Remembers the window scroll position when a tile opens the viewer and restores it once the list is back with its
 * cached pages (`ready`). Returns the function that opens the viewer.
 */
export function useListScroll(key: string, listPath: string, ready: boolean): (viewerPath: string, assetId: string) => void {
  const navigate = useNavigate();
  const [restore] = useState(() => (store.entry?.key === key ? store.entry : null));
  const done = useRef(false);

  useLayoutEffect(() => {
    if (restore === null || restore.key !== key || !ready || done.current) return;
    const started = performance.now();
    let frame = 0;
    const attempt = () => {
      // Wait briefly until the content is tall enough to scroll that far.
      const room = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
      if (room < restore.y && performance.now() - started < RESTORE_TIMEOUT_MS) {
        frame = requestAnimationFrame(attempt);
        return;
      }
      done.current = true;
      if (store.entry === restore) store.entry = null;
      window.scrollTo(0, restore.y);
      reveal(restore);
    };
    attempt();
    return () => cancelAnimationFrame(frame);
  }, [restore, key, ready]);

  return useCallback(
    (viewerPath: string, assetId: string) => {
      store.entry = { key, y: window.scrollY, openedId: assetId, lastId: assetId };
      const state: ViewerState = { from: listPath };
      void navigate(viewerPath, { state });
    },
    [key, listPath, navigate],
  );
}
