import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, type RefObject } from 'react';
import type { Asset } from '../api/types';
import type { ToggleOptions } from '../hooks/useSelection';
import { groupByDay } from '../util/grouping';
import { formatDayHeader } from '../util/format';
import { AssetTile } from './AssetTile';
import { LoadingBlock } from './Status';

interface AssetGridProps {
  assets: readonly Asset[];
  /** False for a list without selection: no checkboxes, no "Select day", every click opens. */
  selectable?: boolean;
  selected?: ReadonlySet<string>;
  onToggle?: (id: string, options?: ToggleOptions) => void;
  onSelectDay?: (ids: string[]) => void;
  onOpen?: (asset: Asset) => void;
  hasMore: boolean;
  loadingMore: boolean;
  onLoadMore: () => void;
  /** Newer items exist above the loaded ones (a list opened in the middle). */
  hasPrevious?: boolean;
  loadingPrevious?: boolean;
  onLoadPrevious?: () => void;
}

const SENTINEL_MARGIN = '800px';
const NONE: ReadonlySet<string> = new Set();
const ignore = () => undefined;

/** Document offset of a tile, independent of the scroll position; null when it is not rendered. */
function tileTop(id: string): number | null {
  // Asset ids are UUIDs, safe inside the attribute selector.
  const tile = document.querySelector(`[data-asset-id="${id}"]`);
  return tile === null ? null : tile.getBoundingClientRect().top + window.scrollY;
}

/** Calls [onVisible] whenever [node] comes within the sentinel margin of the viewport. */
function useSentinel(node: RefObject<HTMLDivElement | null>, active: boolean, onVisible: () => void) {
  useEffect(() => {
    const target = node.current;
    if (target === null || !active) return;
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((e) => e.isIntersecting)) onVisible();
    }, { rootMargin: SENTINEL_MARGIN });
    observer.observe(target);
    return () => observer.disconnect();
  }, [node, active, onVisible]);
}

export function AssetGrid({
  assets,
  selectable = true,
  selected = NONE,
  onToggle = ignore,
  onSelectDay = ignore,
  onOpen,
  hasMore,
  loadingMore,
  onLoadMore,
  hasPrevious = false,
  loadingPrevious = false,
  onLoadPrevious,
}: AssetGridProps) {
  const sentinel = useRef<HTMLDivElement>(null);
  const topSentinel = useRef<HTMLDivElement>(null);
  const selectionMode = selected.size > 0;
  // Shared items cannot be selected, so ranges and "Select day" skip them.
  const order = useMemo(() => assets.filter((a) => !a.shared).map((a) => a.id), [assets]);
  const toggleTile = useCallback((id: string, shift: boolean) => onToggle(id, { shift, order }), [onToggle, order]);

  // First tile and its document offset after the last commit; set while newer items are being prepended.
  const anchor = useRef<{ id: string; top: number } | null>(null);
  const prepending = useRef(false);

  const loadMore = useCallback(() => {
    if (!loadingMore && !loadingPrevious) onLoadMore();
  }, [loadingMore, loadingPrevious, onLoadMore]);
  const loadPrevious = useCallback(() => {
    if (loadingMore || loadingPrevious || onLoadPrevious === undefined) return;
    prepending.current = true;
    onLoadPrevious();
  }, [loadingMore, loadingPrevious, onLoadPrevious]);

  useSentinel(sentinel, hasMore, loadMore);
  useSentinel(topSentinel, hasPrevious, loadPrevious);

  // Items added above push the old first tile down; scroll by the same amount so the view stays put.
  useLayoutEffect(() => {
    const previous = anchor.current;
    const first = assets[0];
    if (prepending.current && previous !== null && first !== undefined && first.id !== previous.id) {
      prepending.current = false;
      const moved = tileTop(previous.id);
      if (moved !== null && moved !== previous.top) window.scrollTo(0, window.scrollY + moved - previous.top);
    }
    anchor.current = first === undefined ? null : { id: first.id, top: tileTop(first.id) ?? 0 };
  }, [assets]);
  useLayoutEffect(() => {
    if (!loadingPrevious) prepending.current = false;
  }, [loadingPrevious]);

  return (
    <div className="grid-root">
      {hasPrevious && <div ref={topSentinel} className="grid-sentinel" />}
      {loadingPrevious && <LoadingBlock label="Loading newer" />}
      {hasPrevious && !loadingPrevious && (
        <button type="button" className="btn btn-ghost" onClick={loadPrevious}>
          Load newer
        </button>
      )}
      {groupByDay(assets).map((group) => {
        const ids = group.items.filter((a) => !a.shared).map((a) => a.id);
        const allSelected = ids.every((id) => selected.has(id));
        return (
          <section key={group.day} className="day-group" data-day={group.day} aria-label={formatDayHeader(group.day)}>
            <header className="day-header">
              <h2>{formatDayHeader(group.day)}</h2>
              {selectable && ids.length > 0 && (
                <button type="button" className="btn btn-ghost btn-small" onClick={() => onSelectDay(ids)}>
                  {allSelected ? 'Deselect day' : 'Select day'}
                </button>
              )}
            </header>
            <div className="tile-grid">
              {group.items.map((asset) => (
                <AssetTile
                  key={asset.id}
                  asset={asset}
                  selectable={selectable}
                  selected={selected.has(asset.id)}
                  selectionMode={selectionMode}
                  onToggle={toggleTile}
                  onOpen={onOpen}
                />
              ))}
            </div>
          </section>
        );
      })}
      <div ref={sentinel} className="grid-sentinel" />
      {loadingMore && <LoadingBlock label="Loading more" />}
      {hasMore && !loadingMore && (
        <button type="button" className="btn btn-ghost" onClick={loadMore}>
          Load more
        </button>
      )}
    </div>
  );
}
