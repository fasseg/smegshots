import { useQuery, type QueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Album } from '../api/types';
import { withHiddenKey } from '../auth/hiddenKeys';
import { useShowHidden } from '../auth/ShowHiddenContext';
import { ALBUM_ASSETS_KEY } from './useAssetPages';

export const albumKeys = {
  /** Prefix of every album list and detail. */
  all: ['albums'] as const,
  /** Own albums; with hidden ones mixed in while "Show hidden" is on. */
  list: (withHidden: boolean) => withHiddenKey(['albums', 'list'] as const, withHidden),
  detail: (id: string, withHidden = false) => withHiddenKey(['albums', id] as const, withHidden),
  ofAsset: (assetId: string, withHidden = false) => withHiddenKey(['asset-albums', assetId] as const, withHidden),
};

const retry = (count: number, error: unknown) => !isApiError(error) && count < 2;

/** Own albums by name; includes hidden albums (and hidden members in counts) while "Show hidden" is on. */
export function useAlbums(enabled = true) {
  const { showHidden } = useShowHidden();
  return useQuery({ queryKey: albumKeys.list(showHidden), queryFn: () => api.listAlbums(showHidden), retry, enabled });
}

/** One album; a partner's album never includes hidden members. */
export function useAlbum(id: string, enabled = true, partner = false) {
  const { showHidden } = useShowHidden();
  const withHidden = showHidden && !partner;
  return useQuery({ queryKey: albumKeys.detail(id, withHidden), queryFn: () => api.getAlbum(id, withHidden), retry, enabled });
}

export function useAlbumsOfAsset(assetId: string, enabled = true) {
  const { showHidden } = useShowHidden();
  return useQuery({ queryKey: albumKeys.ofAsset(assetId, showHidden), queryFn: () => api.albumsOfAsset(assetId, showHidden), retry, enabled });
}

const byName = (a: Album, b: Album) => a.name.localeCompare(b.name);

/** Hidden albums for the "Add to album" dialog while "Show hidden" is off; never kept once the dialog is closed. */
const PICKER_HIDDEN_KEY = ['albums', 'picker-hidden'] as const;

/**
 * Albums offered by the "Add to album" dialog: hidden ones are always among them. While "Show hidden" is off the
 * visible albums still come from the plain list, so their counts leave hidden members out, and only the hidden albums
 * are taken from the list that includes them.
 */
export function usePickerAlbums(): { data: Album[] | undefined; error: unknown; refetch: () => void } {
  const { showHidden } = useShowHidden();
  const listed = useAlbums();
  const hidden = useQuery({
    queryKey: PICKER_HIDDEN_KEY,
    queryFn: async () => (await api.listAlbums(true)).filter((album) => album.hidden),
    retry,
    enabled: !showHidden,
    gcTime: 0,
  });
  if (showHidden) return { data: listed.data, error: listed.error, refetch: () => void listed.refetch() };
  return {
    data: listed.data !== undefined && hidden.data !== undefined ? [...listed.data, ...hidden.data].sort(byName) : undefined,
    error: listed.error ?? hidden.error,
    refetch: () => {
      void listed.refetch();
      void hidden.refetch();
    },
  };
}

/** The albums an asset is in, for the dialog's checkboxes: hidden albums always count, like in {@link usePickerAlbums}. */
export function usePickerMembership(assetId: string, enabled: boolean) {
  const { showHidden } = useShowHidden();
  const shown = useAlbumsOfAsset(assetId, enabled && showHidden);
  const all = useQuery({
    queryKey: [...albumKeys.ofAsset(assetId), 'picker'] as const,
    queryFn: () => api.albumsOfAsset(assetId, true),
    retry,
    enabled: enabled && !showHidden,
    gcTime: 0,
  });
  return showHidden ? shown : all;
}

/** Mutation responses count without hidden members; caches that include them keep their count until the refetch. */
const keepHiddenCounts = (album: Album, cached: Album | undefined): Album => (cached === undefined ? album : { ...album, assetCount: cached.assetCount });

/** Puts a new or changed album into the cached lists without waiting for the refetch; the plain list drops hidden ones. */
export function storeInAlbumLists(queryClient: QueryClient, album: Album): void {
  const upsert = (list: Album[] | undefined, withHidden: boolean) => {
    if (list === undefined) return list;
    const stored = withHidden ? keepHiddenCounts(album, list.find((a) => a.id === album.id)) : album;
    return [...list.filter((a) => a.id !== album.id), stored].sort(byName);
  };
  queryClient.setQueryData<Album[]>(albumKeys.list(true), (list) => upsert(list, true));
  queryClient.setQueryData<Album[]>(albumKeys.list(false), (list) => (album.hidden ? list?.filter((a) => a.id !== album.id) : upsert(list, false)));
  queryClient.setQueryData<Album[]>(PICKER_HIDDEN_KEY, (list) => (album.hidden ? upsert(list, false) : list?.filter((a) => a.id !== album.id)));
}

export function removeFromAlbumLists(queryClient: QueryClient, id: string): void {
  for (const withHidden of [false, true]) {
    queryClient.setQueryData<Album[]>(albumKeys.list(withHidden), (list) => list?.filter((a) => a.id !== id));
  }
}

/** Stores a changed album in its cached details and lists, then refetches (also for the counts with hidden members). */
export function storeAlbum(queryClient: QueryClient, album: Album): void {
  queryClient.setQueryData<Album>(albumKeys.detail(album.id), (cached) => (cached === undefined ? cached : album));
  queryClient.setQueryData<Album>(albumKeys.detail(album.id, true), (cached) => (cached === undefined ? cached : keepHiddenCounts(album, cached)));
  storeInAlbumLists(queryClient, album);
  invalidateAlbums(queryClient);
}

/** Takes an album out of the cached memberships of an asset (with and without hidden albums) ahead of the refetch. */
export function removeAlbumOfAsset(queryClient: QueryClient, assetId: string, albumId: string): void {
  queryClient.setQueriesData<Album[]>({ queryKey: albumKeys.ofAsset(assetId) }, (list) => list?.filter((a) => a.id !== albumId));
}

/** Refreshes album list, details and per-asset membership after any album mutation. */
export function invalidateAlbums(queryClient: QueryClient): void {
  void queryClient.invalidateQueries({ queryKey: albumKeys.all });
  void queryClient.invalidateQueries({ queryKey: ['asset-albums'] });
}

/** Refreshes member lists too, e.g. after restoring from the trash. */
export function invalidateAlbumsAndMembers(queryClient: QueryClient): void {
  invalidateAlbums(queryClient);
  void queryClient.invalidateQueries({ queryKey: [ALBUM_ASSETS_KEY] });
}
