import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { AssetGrid } from '../components/AssetGrid';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { SelectionBar } from '../components/SelectionBar';
import { EmptyBlock, ErrorBlock, LoadingBlock } from '../components/Status';
import { errorMessage } from '../util/errors';
import { plural } from '../util/format';
import { permanentlyDeletable } from '../util/trash';
import { useToast } from '../components/Toast';
import { invalidateAlbumsAndMembers } from '../hooks/useAlbums';
import { assetQueryKey, removeFromPages, useAssetPages, type PagesData } from '../hooks/useAssetPages';
import { useSelection } from '../hooks/useSelection';

type PendingAction = { kind: 'delete'; ids: string[] } | { kind: 'empty' };

/**
 * Trashed items; hidden ones only (badged) while "Show hidden" is on. Read-only library items carry a warning badge:
 * they can be restored, but "Delete permanently" and "Empty trash" leave them, as their files cannot be deleted.
 */
export function TrashPage() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const pages = useAssetPages('trash');
  const selection = useSelection();
  const [pending, setPending] = useState<PendingAction | null>(null);

  const finish = (message: string) => {
    toast.show(message);
    selection.clear();
    setPending(null);
    void queryClient.invalidateQueries({ queryKey: assetQueryKey('assets') });
    invalidateAlbumsAndMembers(queryClient);
  };
  const onError = (error: unknown) => toast.show(errorMessage(error), 'error');

  const restore = useMutation({
    mutationFn: (ids: string[]) => api.restoreAssets(ids),
    onSuccess: (restored) => {
      removeFromPages(queryClient, 'trash', restored.map((a) => a.id));
      finish(`Restored ${restored.length} item${restored.length === 1 ? '' : 's'}`);
    },
    onError,
  });
  const remove = useMutation({
    mutationFn: (ids: string[]) => api.deleteAssets(ids),
    onSuccess: (_, ids) => {
      removeFromPages(queryClient, 'trash', ids);
      finish(`Deleted ${ids.length} item${ids.length === 1 ? '' : 's'} permanently`);
    },
    onError,
  });
  const empty = useMutation({
    mutationFn: () => api.emptyTrash(),
    onSuccess: () => {
      // Read-only library items stay; the refetch brings back those on pages not loaded yet.
      queryClient.setQueriesData<PagesData>({ queryKey: assetQueryKey('trash') }, (data) =>
        data === undefined ? data : { pages: [{ items: [], nextCursor: null }], pageParams: [{ cursor: null }] },
      );
      void queryClient.invalidateQueries({ queryKey: assetQueryKey('trash') });
      finish(readOnlyCount > 0 ? 'Trash emptied; read-only library items stay' : 'Trash emptied');
    },
    onError,
  });

  const busy = restore.isPending || remove.isPending || empty.isPending;
  const readOnlyCount = pages.items.filter((a) => !permanentlyDeletable(a)).length;
  const selectedAssets = pages.items.filter((a) => selection.selected.has(a.id));
  const deletableIds = selectedAssets.filter(permanentlyDeletable).map((a) => a.id);
  const undeletable = selectedAssets.length - deletableIds.length;

  return (
    <>
      <div className="page-header">
        <h1>Trash</h1>
        <p className="muted">
          Items are deleted permanently after 30 days.
          {readOnlyCount > 0 && ' Items from a read-only library (marked with a warning sign) stay until you restore them: their files cannot be deleted from here.'}
        </p>
        <span className="spacer" />
        <button
          type="button"
          className="btn btn-danger"
          disabled={busy || pages.items.length === 0}
          onClick={() => setPending({ kind: 'empty' })}
        >
          Empty trash
        </button>
      </div>
      <SelectionBar count={selection.selected.size} onClear={selection.clear}>
        <button type="button" className="btn" disabled={busy} onClick={() => restore.mutate(selection.ids)}>
          Restore
        </button>
        {undeletable > 0 && (
          <span className="hint">
            {deletableIds.length === 0 ? 'Read-only library items cannot be deleted' : `${plural(undeletable, 'read-only item')} will be skipped`}
          </span>
        )}
        <button
          type="button"
          className="btn btn-danger"
          disabled={busy || deletableIds.length === 0}
          onClick={() => setPending({ kind: 'delete', ids: deletableIds })}
        >
          Delete permanently
        </button>
      </SelectionBar>
      {pages.isPending && <LoadingBlock label="Loading trash" />}
      {pages.isError && <ErrorBlock error={pages.error} onRetry={() => void pages.refetch()} />}
      {pages.isSuccess && pages.items.length === 0 && <EmptyBlock>The trash is empty.</EmptyBlock>}
      {pages.isSuccess && pages.items.length > 0 && (
        <AssetGrid
          assets={pages.items}
          selected={selection.selected}
          onToggle={selection.toggle}
          onSelectDay={selection.addAll}
          hasMore={pages.hasNextPage}
          loadingMore={pages.isFetchingNextPage}
          onLoadMore={() => void pages.fetchNextPage()}
        />
      )}
      <ConfirmDialog
        open={pending !== null}
        title={pending?.kind === 'empty' ? 'Empty trash?' : 'Delete permanently?'}
        message={
          pending?.kind === 'empty'
            ? `Every item in the trash will be deleted permanently. This cannot be undone.${
                readOnlyCount > 0 ? ' Items from a read-only library stay in the trash.' : ''
              }`
            : `${pending?.kind === 'delete' ? pending.ids.length : 0} item(s) will be deleted permanently. This cannot be undone.${
                undeletable > 0 ? ` ${plural(undeletable, 'read-only library item')} will stay in the trash.` : ''
              }`
        }
        confirmLabel={pending?.kind === 'empty' ? 'Empty trash' : 'Delete permanently'}
        busy={busy}
        onConfirm={() => {
          if (pending?.kind === 'empty') empty.mutate();
          else if (pending?.kind === 'delete') remove.mutate(pending.ids);
        }}
        onCancel={() => setPending(null)}
      />
    </>
  );
}
