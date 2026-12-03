import { useRef, useState } from 'react';
import { Link, Navigate, useNavigate, useParams } from 'react-router';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Album, Asset } from '../api/types';
import { AlbumFormDialog, type AlbumFormValues } from '../components/AlbumFormDialog';
import { AlbumPickerDialog } from '../components/AlbumPickerDialog';
import { AssetGrid } from '../components/AssetGrid';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { DropOverlay } from '../components/DropOverlay';
import { SelectionBar } from '../components/SelectionBar';
import { EmptyBlock, ErrorBlock, FilteredEmptyBlock, LoadingBlock } from '../components/Status';
import { RateMenu } from '../components/RateMenu';
import { RatingFilterControl } from '../components/RatingFilterControl';
import { KindFilterControl } from '../components/KindFilterControl';
import { EyeIcon, EyeOffIcon } from '../components/HideIcon';
import { useToast } from '../components/Toast';
import { useShowHidden } from '../auth/ShowHiddenContext';
import { albumKeys, invalidateAlbums, removeFromAlbumLists, storeAlbum as storeAlbumData, useAlbum } from '../hooks/useAlbums';
import { useHideAlbum, useHideAssets, useUnhideAlbum, useUnhideAssets } from '../hooks/useHidden';
import { removeFromAllAlbumPages, removeFromPages, removeFromTimelines, useAssetPages } from '../hooks/useAssetPages';
import { listScrollKey, useListScroll, useRevealTile } from '../hooks/useListScroll';
import { useSelection } from '../hooks/useSelection';
import { useRateAssets } from '../hooks/useRating';
import { useRatingFilter } from '../hooks/useRatingFilter';
import { useKindFilter } from '../hooks/useKindFilter';
import { errorMessage } from '../util/errors';
import { plural } from '../util/format';
import { trashMessage } from '../util/trash';
import { rateToast } from '../util/rating';
import { filteredEmptyMessage, isFiltered } from '../util/kind';
import { nextAfter } from '../util/listOrder';

type PendingAction = { kind: 'delete-album' } | { kind: 'remove'; ids: string[] } | { kind: 'trash'; assets: Asset[] };

/** One album; read-only when it is another user's album shared with the caller (/shared/:ownerId/albums/:albumId). */
export function AlbumPage() {
  const params = useParams();
  const id = params.albumId ?? params.id ?? '';
  const ownerId = params.ownerId;
  const albumPath = ownerId === undefined ? `/albums/${id}` : `/shared/${ownerId}/albums/${id}`;
  const albumsPath = ownerId === undefined ? '/albums' : `/shared/${ownerId}?tab=albums`;
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const toast = useToast();
  const { showHidden } = useShowHidden();
  const partner = ownerId !== undefined;
  const album = useAlbum(id, true, partner);
  const [rating, setRating] = useRatingFilter('album');
  const [kind, setKind] = useKindFilter('album');
  const pages = useAssetPages({ album: id, partner }, rating, kind);
  const openViewer = useListScroll(listScrollKey(albumPath, rating, kind), albumPath, album.isSuccess && pages.isSuccess);
  const selection = useSelection();
  const [editing, setEditing] = useState(false);
  const [pending, setPending] = useState<PendingAction | null>(null);
  const [albumsOpen, setAlbumsOpen] = useState(false);
  const revealAfterChange = useRevealTile(pages.items);

  const selectedAssets = pages.items.filter((a) => selection.selected.has(a.id));
  // Hidden members ("Show hidden") get "Unhide" instead of "Hide".
  const hideIds = selectedAssets.filter((a) => !a.hidden).map((a) => a.id);
  const unhideIds = selectedAssets.filter((a) => a.hidden).map((a) => a.id);

  const onError = (error: unknown) => toast.show(errorMessage(error), 'error');
  const storeAlbum = (updated: Album) => storeAlbumData(queryClient, updated);

  const update = useMutation({
    mutationFn: (values: AlbumFormValues) => api.updateAlbum(id, { name: values.name, description: values.description === '' ? null : values.description }),
    onSuccess: (updated) => {
      storeAlbum(updated);
      toast.show('Album saved');
      setEditing(false);
    },
  });
  const remove = useMutation({
    mutationFn: (ids: string[]) => api.removeFromAlbum(id, ids),
    onSuccess: (updated, ids) => {
      removeFromPages(queryClient, { album: id }, ids);
      storeAlbum(updated);
      toast.show(`Removed ${plural(ids.length, 'item')} from album`);
      selection.clear();
      setPending(null);
    },
    onError,
  });
  const trash = useMutation({
    mutationFn: (ids: string[]) => api.trashAssets(ids),
    onSuccess: (result) => {
      const moved = result.filter((a) => a.status === 'TRASHED').map((a) => a.id);
      removeFromTimelines(queryClient, moved);
      removeFromAllAlbumPages(queryClient, moved);
      void queryClient.invalidateQueries({ queryKey: ['trash'] });
      invalidateAlbums(queryClient);
      toast.show(`Moved ${plural(moved.length, 'item')} to trash`);
      selection.clear();
      setPending(null);
    },
    onError,
  });
  // After hiding, the first photo after the last hidden one comes into view.
  const hideTarget = useRef<string | null>(null);
  const hide = useHideAssets(() => {
    selection.clear();
    revealAfterChange(hideTarget.current);
  });
  const hideSelection = () => {
    hideTarget.current = nextAfter(pages.items.map((a) => a.id), new Set(hideIds));
    hide.mutate(hideIds);
  };
  const unhide = useUnhideAssets(selection.clear);
  const rate = useRateAssets((assets, { rating: stars }) => {
    toast.show(rateToast(assets.length, stars));
    selection.clear();
  });
  const hideAlbum = useHideAlbum();
  const unhideAlbum = useUnhideAlbum();
  const deleteAlbum = useMutation({
    mutationFn: () => api.deleteAlbum(id),
    onSuccess: () => {
      removeFromAlbumLists(queryClient, id);
      queryClient.removeQueries({ queryKey: albumKeys.detail(id) });
      invalidateAlbums(queryClient);
      toast.show('Album deleted');
      void navigate('/albums', { replace: true });
    },
    onError,
  });

  // A hidden album is only shown while "Show hidden" is on.
  const hiddenAway = !partner && !showHidden && album.data?.hidden === true;
  if (hiddenAway) return <Navigate to="/albums" replace />;
  if (album.isPending) return <LoadingBlock label="Loading album" />;
  if (album.isError) {
    return (
      <>
        <ErrorBlock error={isApiError(album.error, 404) ? new Error('Album not found') : album.error} onRetry={() => void album.refetch()} />
        <p className="status-block">
          <Link to={albumsPath} className="btn">Back to albums</Link>
        </p>
      </>
    );
  }

  const busy = remove.isPending || trash.isPending || deleteAlbum.isPending || hide.isPending || unhide.isPending;
  const albumBusy = hideAlbum.isPending || unhideAlbum.isPending;
  const confirm = confirmProps(pending, album.data);
  const hidden = album.data.hidden;
  const readOnly = album.data.shared;

  return (
    <>
      {!readOnly && <DropOverlay albumId={id} />}
      <div className="page-header">
        <div>
          <p className="muted">
            {readOnly ? (
              <Link to={`/shared/${album.data.ownerId}?tab=albums`}>{`Shared by ${album.data.ownerName ?? 'another user'}`}</Link>
            ) : (
              <Link to="/albums">Albums</Link>
            )}
          </p>
          <h1>
            {album.data.name}
            {hidden && <span className="tag">Hidden</span>}
          </h1>
          {album.data.description !== null && album.data.description !== '' && <p className="muted">{album.data.description}</p>}
          <p className="hint">{plural(album.data.assetCount, 'item')}</p>
        </div>
        <span className="spacer" />
        {!readOnly && (
          <>
            <button type="button" className="btn" onClick={() => { update.reset(); setEditing(true); }}>
              Edit
            </button>
            {hidden ? (
              <button type="button" className="btn" disabled={albumBusy} onClick={() => unhideAlbum.mutate(id)}>
                <EyeIcon /> Unhide album
              </button>
            ) : (
              <button type="button" className="btn" disabled={albumBusy} onClick={() => hideAlbum.mutate(id)}>
                <EyeOffIcon /> Hide album
              </button>
            )}
            <button type="button" className="btn btn-danger" disabled={busy} onClick={() => setPending({ kind: 'delete-album' })}>
              Delete album
            </button>
          </>
        )}
      </div>
      {!readOnly && <SelectionBar count={selection.selected.size} onClear={selection.clear}>
        <RateMenu disabled={busy || rate.isPending} onRate={(stars) => rate.mutate({ ids: selection.ids, rating: stars })} />
        <button type="button" className="btn" disabled={busy} onClick={() => setAlbumsOpen(true)}>
          Add to album
        </button>
        <button type="button" className="btn" disabled={busy} onClick={() => setPending({ kind: 'remove', ids: selection.ids })}>
          Remove from album
        </button>
        {hideIds.length > 0 && (
          <button type="button" className="btn" disabled={busy} onClick={hideSelection}>
            <EyeOffIcon /> Hide
          </button>
        )}
        {unhideIds.length > 0 && (
          <button type="button" className="btn" disabled={busy} onClick={() => unhide.mutate(unhideIds)}>
            <EyeIcon /> Unhide
          </button>
        )}
        <button
          type="button"
          className="btn btn-danger"
          disabled={busy}
          onClick={() => setPending({ kind: 'trash', assets: selectedAssets })}
        >
          Move to trash
        </button>
      </SelectionBar>}
      <div className="list-toolbar">
        <KindFilterControl value={kind} onChange={setKind} />
        <RatingFilterControl value={rating} onChange={setRating} />
      </div>
      {pages.isPending && <LoadingBlock label="Loading photos" />}
      {pages.isError && <ErrorBlock error={pages.error} onRetry={() => void pages.refetch()} />}
      {pages.isSuccess && pages.items.length === 0 && isFiltered(rating, kind) && (
        <FilteredEmptyBlock
          message={filteredEmptyMessage(rating, kind, '', 'in this album')}
          onShowAll={() => {
            setRating('all');
            setKind('all');
          }}
        />
      )}
      {pages.isSuccess && pages.items.length === 0 && !isFiltered(rating, kind) && (
        <EmptyBlock>{readOnly ? 'This album is empty.' : 'This album is empty. Drop files here or add photos from the timeline or the viewer.'}</EmptyBlock>
      )}
      {pages.isSuccess && pages.items.length > 0 && (
        <AssetGrid
          assets={pages.items}
          selected={selection.selected}
          onToggle={selection.toggle}
          onSelectDay={selection.addAll}
          onOpen={(asset) => openViewer(`${albumPath}/photos/${asset.id}`, asset.id)}
          hasMore={pages.hasNextPage}
          loadingMore={pages.isFetchingNextPage}
          onLoadMore={() => void pages.fetchNextPage()}
        />
      )}
      <AlbumFormDialog
        open={editing}
        title="Edit album"
        submitLabel="Save"
        initial={{ name: album.data.name, description: album.data.description ?? '' }}
        busy={update.isPending}
        error={update.isError ? errorMessage(update.error) : null}
        onSubmit={(values) => update.mutate(values)}
        onCancel={() => setEditing(false)}
      />
      {!readOnly && (
        <AlbumPickerDialog open={albumsOpen} assetIds={selection.ids} excludeAlbumId={id} onClose={() => setAlbumsOpen(false)} onApplied={selection.clear} />
      )}
      <ConfirmDialog
        open={pending !== null}
        title={confirm.title}
        message={confirm.message}
        confirmLabel={confirm.confirmLabel}
        busy={busy}
        onConfirm={() => {
          if (pending?.kind === 'delete-album') deleteAlbum.mutate();
          else if (pending?.kind === 'remove') remove.mutate(pending.ids);
          else if (pending?.kind === 'trash') trash.mutate(pending.assets.map((a) => a.id));
        }}
        onCancel={() => setPending(null)}
      />
    </>
  );
}

function confirmProps(pending: PendingAction | null, album: Album): { title: string; message: string; confirmLabel: string } {
  switch (pending?.kind) {
    case 'delete-album':
      return {
        title: `Delete album ${album.name}?`,
        message: 'Only the album is deleted. The photos and videos in it stay in your library.',
        confirmLabel: 'Delete album',
      };
    case 'remove':
      return {
        title: 'Remove from album?',
        message: `${plural(pending.ids.length, 'item')} will be removed from ${album.name}. They stay in your library.`,
        confirmLabel: 'Remove',
      };
    case 'trash':
      return {
        title: 'Move to trash?',
        message: trashMessage(pending.assets),
        confirmLabel: 'Move to trash',
      };
    default:
      return { title: '', message: '', confirmLabel: '' };
  }
}
