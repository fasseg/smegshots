import { useMutation, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import type { Album, Asset } from '../api/types';
import { useToast } from '../components/Toast';
import { errorMessage } from '../util/errors';
import { plural } from '../util/format';
import { invalidateAlbums, invalidateAlbumsAndMembers, storeAlbum } from './useAlbums';
import { applyHiddenChange } from './useAssetPages';

/** Flips (un)hidden assets in the lists that show hidden items, drops or refetches them elsewhere; counts and covers change too. */
function afterHiddenChange(queryClient: QueryClient, assets: readonly Asset[]): void {
  applyHiddenChange(queryClient, assets);
  const fresh = new Map(assets.map((a) => [a.id, a]));
  queryClient.setQueriesData<Asset>({ queryKey: ['asset'] }, (old) => (old === undefined ? old : (fresh.get(old.id) ?? old)));
  invalidateAlbums(queryClient);
}

/** Stores a hidden or unhidden album; member lists change with it. */
function storeFlippedAlbum(queryClient: QueryClient, album: Album): void {
  storeAlbum(queryClient, album);
  invalidateAlbumsAndMembers(queryClient);
}

/** Hides assets in one click; the toast offers Undo. */
export function useHideAssets(onDone?: () => void) {
  const queryClient = useQueryClient();
  const toast = useToast();

  const undo = async (ids: string[]) => {
    try {
      afterHiddenChange(queryClient, await api.unhideAssets(ids));
      toast.show(`${plural(ids.length, 'item')} visible again`);
    } catch (error) {
      toast.show(errorMessage(error), 'error');
    }
  };

  return useMutation({
    mutationFn: (ids: string[]) => api.hideAssets(ids),
    onSuccess: (result) => {
      const hidden = result.filter((a) => a.hidden);
      const ids = hidden.map((a) => a.id);
      afterHiddenChange(queryClient, hidden);
      toast.show(`${plural(ids.length, 'item')} hidden`, 'info', { label: 'Undo', onClick: () => void undo(ids) });
      onDone?.();
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}

export function useUnhideAssets(onDone?: () => void) {
  const queryClient = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: (ids: string[]) => api.unhideAssets(ids),
    onSuccess: (result) => {
      afterHiddenChange(queryClient, result);
      toast.show(`${plural(result.length, 'item')} visible again`);
      onDone?.();
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}

/** Hides an album in one click; the toast offers Undo. */
export function useHideAlbum(onDone?: (album: Album) => void) {
  const queryClient = useQueryClient();
  const toast = useToast();

  const undo = async (id: string) => {
    try {
      storeFlippedAlbum(queryClient, await api.unhideAlbum(id));
      toast.show('Album visible again');
    } catch (error) {
      toast.show(errorMessage(error), 'error');
    }
  };

  return useMutation({
    mutationFn: (id: string) => api.hideAlbum(id),
    onSuccess: (album) => {
      storeFlippedAlbum(queryClient, album);
      toast.show(`Album ${album.name} hidden`, 'info', { label: 'Undo', onClick: () => void undo(album.id) });
      onDone?.(album);
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}

export function useUnhideAlbum(onDone?: (album: Album) => void) {
  const queryClient = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: (id: string) => api.unhideAlbum(id),
    onSuccess: (album) => {
      storeFlippedAlbum(queryClient, album);
      toast.show(`Album ${album.name} visible again`);
      onDone?.(album);
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}
