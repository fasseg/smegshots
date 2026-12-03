import { useInfiniteQuery, type InfiniteData, type QueryClient } from '@tanstack/react-query';
import { api, type AssetScope, type KindFilter, type OriginFilter, type PagePosition, type RatingFilter } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Asset, Page } from '../api/types';
import { isWithHiddenKey, withHiddenKey } from '../auth/hiddenKeys';
import { useShowHidden } from '../auth/ShowHiddenContext';
import { formatArea, type Area } from '../map/geo';

/**
 * The timeline, the trash, one album's members (`partner` for another user's album, which never includes hidden
 * items), another user's library shared with the caller, or the timeline's items located within an area of the map.
 */
export type AssetSource = 'assets' | 'trash' | { album: string; partner?: boolean } | { shared: string } | { place: Area };

export const ALBUM_ASSETS_KEY = 'album-assets';
export const SHARED_ASSETS_KEY = 'shared';
export const MAP_ASSETS_KEY = 'map-assets';
/** Prefix of every "days with photos" query (jump to month). */
export const ASSET_DAYS_KEY = 'asset-days';

/** Prefix covering every rating/kind filter, jumped-to day and "Show hidden" state of a source; use it to invalidate or remove. */
export const assetQueryKey = (source: AssetSource) =>
  typeof source === 'string'
    ? ([source] as const)
    : 'album' in source
      ? ([ALBUM_ASSETS_KEY, source.album] as const)
      : 'place' in source
        ? ([MAP_ASSETS_KEY, formatArea(source.place)] as const)
        : ([SHARED_ASSETS_KEY, source.shared] as const);

/**
 * Full key of one filtered list; a jump to a local day ("YYYY-MM-DD") gets its own entry so the top-of-list cache
 * stays intact, an origin filter adds its own part, and lists including hidden items end with the WITH_HIDDEN marker.
 */
export const assetPagesKey = (
  source: AssetSource,
  rating: RatingFilter,
  kind: KindFilter = 'all',
  day: string | null = null,
  withHidden = false,
  origin: OriginFilter = 'all',
) =>
  withHiddenKey(
    [...assetQueryKey(source), rating, kind, ...(day === null ? [] : [{ day }]), ...(origin === 'all' ? [] : [{ origin }])],
    withHidden,
  );

/** True when the source can include the caller's hidden items (not a partner's library or album). */
export const canIncludeHidden = (source: AssetSource) =>
  typeof source === 'string' || 'place' in source || ('album' in source && source.partner !== true);

const LIST_ROOTS: readonly unknown[] = ['assets', 'trash', ALBUM_ASSETS_KEY, SHARED_ASSETS_KEY, MAP_ASSETS_KEY];

/** Matches every cached asset list (all sources and filters). */
export const isAssetListKey = (key: readonly unknown[]) => LIST_ROOTS.includes(key[0]);

export type PagesData = InfiniteData<Page<Asset>, PagePosition>;

function fetchPage(
  source: AssetSource,
  position: PagePosition,
  rating: RatingFilter,
  kind: KindFilter,
  scope: AssetScope,
  origin: OriginFilter,
): Promise<Page<Asset>> {
  if (source === 'assets') return api.assets(position, scope, rating, kind, origin);
  if (typeof source === 'object' && 'shared' in source) return api.sharedAssets(source.shared, position, rating, kind);
  // Trash, albums and places only page by cursor.
  const cursor = 'cursor' in position ? position.cursor : null;
  if (source === 'trash') return api.trash(cursor, scope);
  // A place lists everything located there, whatever the timeline's filters.
  if ('place' in source) return api.mapAssets(source.place, cursor, scope);
  return api.albumAssets(source.album, cursor, rating, kind, scope);
}

/**
 * Cursor-paginated asset list shared between the timeline, viewer, trash, album, partner and map pages; includes hidden
 * items while "Show hidden" is on. With a `day` (timeline and shared sources only) the list starts at that local day
 * and also pages towards newer items (previous pages). The origin filter applies to the timeline only.
 */
export function useAssetPages(
  source: AssetSource,
  rating: RatingFilter = 'all',
  kind: KindFilter = 'all',
  enabled = true,
  day: string | null = null,
  origin: OriginFilter = 'all',
) {
  const { showHidden } = useShowHidden();
  const withHidden = showHidden && canIncludeHidden(source);
  const query = useInfiniteQuery<Page<Asset>, Error, PagesData, readonly unknown[], PagePosition>({
    queryKey: assetPagesKey(source, rating, kind, day, withHidden, source === 'assets' ? origin : 'all'),
    queryFn: ({ pageParam }) => fetchPage(source, pageParam, rating, kind, withHidden ? 'all' : 'visible', origin),
    initialPageParam: day === null ? { cursor: null } : { day },
    getNextPageParam: (lastPage) => (lastPage.nextCursor === null ? null : { cursor: lastPage.nextCursor }),
    getPreviousPageParam: (firstPage) => (firstPage.prevCursor == null ? null : { newerThan: firstPage.prevCursor }),
    retry: (count, error) => !isApiError(error) && count < 2,
    staleTime: 60_000,
    enabled,
  });
  const items: Asset[] = query.data?.pages.flatMap((page) => page.items) ?? [];
  return { ...query, items };
}

const without = (remove: ReadonlySet<string>) => (data: PagesData | undefined) =>
  data === undefined
    ? data
    : { ...data, pages: data.pages.map((page) => ({ ...page, items: page.items.filter((a) => !remove.has(a.id)) })) };

/** Drops the given ids from a cached asset list (every filter) without refetching. */
export function removeFromPages(queryClient: QueryClient, source: AssetSource, ids: readonly string[]): void {
  queryClient.setQueriesData<PagesData>({ queryKey: assetQueryKey(source) }, without(new Set(ids)));
}

/** Drops the given ids from the timeline (with and without hidden items) and from the map's places, e.g. after trashing. */
export function removeFromTimelines(queryClient: QueryClient, ids: readonly string[]): void {
  removeFromPages(queryClient, 'assets', ids);
  queryClient.setQueriesData<PagesData>({ queryKey: [MAP_ASSETS_KEY] }, without(new Set(ids)));
}

const replacing = (assets: readonly Asset[]) => {
  const fresh = new Map(assets.map((a) => [a.id, a]));
  return (data: PagesData | undefined) =>
    data === undefined
      ? data
      : { ...data, pages: data.pages.map((page) => ({ ...page, items: page.items.map((a) => fresh.get(a.id) ?? a) })) };
};

/** Swaps the given fresh copies into every cached asset list; items stay put even if a filter no longer matches. */
export function replaceInAllPages(queryClient: QueryClient, assets: readonly Asset[]): void {
  queryClient.setQueriesData<PagesData>({ predicate: (query) => isAssetListKey(query.queryKey) }, replacing(assets));
}

/** Matches the asset lists that include hidden items (true) or not (false). */
const listsWithHidden = (withHidden: boolean) => (query: { queryKey: readonly unknown[] }) =>
  isAssetListKey(query.queryKey) && query.queryKey[0] !== SHARED_ASSETS_KEY && isWithHiddenKey(query.queryKey) === withHidden;

/**
 * After hiding (or unhiding) assets: lists including hidden items flip them in place; the others drop newly hidden
 * items and refetch to show unhidden ones again.
 */
export function applyHiddenChange(queryClient: QueryClient, assets: readonly Asset[]): void {
  queryClient.setQueriesData<PagesData>({ predicate: listsWithHidden(true) }, replacing(assets));
  const hidden = assets.filter((a) => a.hidden).map((a) => a.id);
  if (hidden.length > 0) queryClient.setQueriesData<PagesData>({ predicate: listsWithHidden(false) }, without(new Set(hidden)));
  if (hidden.length < assets.length) void queryClient.invalidateQueries({ predicate: listsWithHidden(false) });
}

/** Assets that became hidden server-side (added to a hidden album): flagged where hidden items show, dropped elsewhere. */
export function markHiddenInPages(queryClient: QueryClient, ids: readonly string[]): void {
  const targets = new Set(ids);
  queryClient.setQueriesData<PagesData>({ predicate: listsWithHidden(true) }, (data) =>
    data === undefined
      ? data
      : { ...data, pages: data.pages.map((page) => ({ ...page, items: page.items.map((a) => (targets.has(a.id) ? { ...a, hidden: true } : a)) })) },
  );
  queryClient.setQueriesData<PagesData>({ predicate: listsWithHidden(false) }, without(targets));
}

/** Drops the given ids from every cached album member list, e.g. after trashing. */
export function removeFromAllAlbumPages(queryClient: QueryClient, ids: readonly string[]): void {
  queryClient.setQueriesData<PagesData>({ queryKey: [ALBUM_ASSETS_KEY] }, without(new Set(ids)));
}
