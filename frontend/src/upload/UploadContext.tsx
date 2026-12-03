import { createContext, useContext, useEffect, useMemo, useSyncExternalStore, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { useToast } from '../components/Toast';
import { invalidateAlbumsAndMembers } from '../hooks/useAlbums';
import { assetQueryKey } from '../hooks/useAssetPages';
import { errorMessage } from '../util/errors';
import { plural } from '../util/format';
import { isActive, UploadQueue, type UploadItem } from './queue';

export interface UploadsApi {
  items: readonly UploadItem[];
  /** True while anything is queued, hashing or uploading. */
  active: boolean;
  add: (files: Iterable<File>, albumId?: string | null) => void;
  cancel: (id: number) => void;
  clearFinished: () => void;
}

const UploadContext = createContext<UploadsApi | null>(null);

function summary(settled: readonly UploadItem[]): string {
  const count = (pred: (item: UploadItem) => boolean) => settled.filter(pred).length;
  const parts = [`${count((i) => i.status.kind === 'done' && i.status.outcome === 'created')} uploaded`];
  const duplicates = count((i) => i.status.kind === 'done' && i.status.outcome === 'duplicate');
  const tombstoned = count((i) => i.status.kind === 'done' && i.status.outcome === 'tombstoned');
  const failed = count((i) => i.status.kind === 'failed');
  if (duplicates > 0) parts.push(`${duplicates} already present`);
  if (tombstoned > 0) parts.push(`${tombstoned} deleted earlier`);
  if (failed > 0) parts.push(`${failed} failed`);
  return parts.join(', ');
}

/** Holds the upload queue for the whole app so uploads outlive the dialog and page changes. */
export function UploadProvider({ children, queue }: { children: ReactNode; queue?: UploadQueue }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const store = useMemo(() => queue ?? new UploadQueue(), [queue]);

  // Callbacks are swapped in from an effect so the queue (and its state) survives re-renders.
  useEffect(() => {
    store.setHooks({
      onSettled: (item) => {
        if (item.status.kind !== 'done') return;
        void queryClient.invalidateQueries({ queryKey: assetQueryKey('assets') });
        if (item.albumId !== null) void queryClient.invalidateQueries({ queryKey: assetQueryKey({ album: item.albumId }) });
      },
      onDrained: (settled) => {
        toast.show(summary(settled), settled.some((i) => i.status.kind === 'failed') ? 'error' : 'info');
        const byAlbum = new Map<string, string[]>();
        for (const item of settled) {
          if (item.albumId === null || item.status.kind !== 'done' || item.status.outcome === 'tombstoned') continue;
          byAlbum.set(item.albumId, [...(byAlbum.get(item.albumId) ?? []), item.status.asset.id]);
        }
        for (const [albumId, ids] of byAlbum) {
          api
            .addToAlbum(albumId, ids)
            .then(() => invalidateAlbumsAndMembers(queryClient))
            .catch((error: unknown) => toast.show(`Could not add ${plural(ids.length, 'upload')} to the album: ${errorMessage(error)}`, 'error'));
        }
      },
    });
    return () => store.setHooks({});
  }, [store, queryClient, toast]);

  const items = useSyncExternalStore(store.subscribe, store.getSnapshot, store.getSnapshot);
  // Stable actions so effects (e.g. the page drop listener) do not re-register on every progress tick.
  const actions = useMemo(
    () => ({
      add: (files: Iterable<File>, albumId: string | null = null) => store.add(files, albumId),
      cancel: (id: number) => store.cancel(id),
      clearFinished: () => store.clearFinished(),
    }),
    [store],
  );
  const value = useMemo<UploadsApi>(() => ({ items, active: items.some(isActive), ...actions }), [items, actions]);
  return <UploadContext value={value}>{children}</UploadContext>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useUploads(): UploadsApi {
  const ctx = useContext(UploadContext);
  if (ctx === null) {
    throw new Error('useUploads must be used inside UploadProvider');
  }
  return ctx;
}
