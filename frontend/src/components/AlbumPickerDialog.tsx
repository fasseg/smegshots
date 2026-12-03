import { useState, type FormEvent } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import type { Album } from '../api/types';
import { invalidateAlbums, storeInAlbumLists, usePickerAlbums, usePickerMembership } from '../hooks/useAlbums';
import { assetQueryKey, markHiddenInPages, removeFromPages } from '../hooks/useAssetPages';
import { errorMessage } from '../util/errors';
import { plural } from '../util/format';
import { Dialog } from './Dialog';
import { EyeOffIcon } from './HideIcon';
import { ErrorBlock, LoadingBlock } from './Status';
import { useToast } from './Toast';

interface AlbumPickerDialogProps {
  open: boolean;
  assetIds: readonly string[];
  /** Preselect the albums the (single) asset is in and let unchecking remove it. */
  reflectMembership?: boolean;
  /** Album left out of the choices: the one the selection comes from. */
  excludeAlbumId?: string;
  onClose: () => void;
  /** Called after membership changes were applied; `hidden` when a hidden album was among the targets, which hid the items. */
  onApplied?: (result: { hidden: boolean }) => void;
}

/**
 * Lists the albums with checkboxes and an inline "create" input; Apply adds (and removes) membership. Hidden albums
 * are always listed, badged, whether "Show hidden" is on or not; items added to one become hidden.
 */
export function AlbumPickerDialog({ open, assetIds, reflectMembership = false, excludeAlbumId, onClose, onApplied }: AlbumPickerDialogProps) {
  return (
    <Dialog open={open} title="Add to album" onClose={onClose}>
      <AlbumPicker
        assetIds={assetIds}
        reflectMembership={reflectMembership && assetIds.length === 1}
        excludeAlbumId={excludeAlbumId}
        onClose={onClose}
        onApplied={onApplied}
      />
    </Dialog>
  );
}

interface AlbumPickerProps {
  assetIds: readonly string[];
  reflectMembership: boolean;
  excludeAlbumId?: string | undefined;
  onClose: () => void;
  onApplied?: ((result: { hidden: boolean }) => void) | undefined;
}

function AlbumPicker({ assetIds, reflectMembership, excludeAlbumId, onClose, onApplied }: AlbumPickerProps) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const albums = usePickerAlbums();
  const membership = usePickerMembership(assetIds[0] ?? '', reflectMembership);
  // User choices on top of the current membership, so the list needs no effect to sync.
  const [overrides, setOverrides] = useState<ReadonlyMap<string, boolean>>(() => new Map());
  const [newName, setNewName] = useState('');
  const [newHidden, setNewHidden] = useState(false);

  const members = new Set((reflectMembership ? membership.data : undefined)?.map((a) => a.id) ?? []);
  const isChecked = (id: string) => overrides.get(id) ?? members.has(id);
  const setChecked = (id: string, value: boolean) => setOverrides((current) => new Map(current).set(id, value));

  const create = useMutation({
    mutationFn: ({ name, hidden }: { name: string; hidden: boolean }) => api.createAlbum(hidden ? { name, hidden } : { name }),
    onSuccess: (album) => {
      storeInAlbumLists(queryClient, album);
      invalidateAlbums(queryClient);
      setChecked(album.id, true);
      setNewName('');
      setNewHidden(false);
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });

  const apply = useMutation({
    mutationFn: async ({ adds, removes }: { adds: Album[]; removes: Album[] }) => {
      const ids = [...assetIds];
      await Promise.all(adds.map((album) => api.addToAlbum(album.id, ids)));
      await Promise.all(removes.map((album) => api.removeFromAlbum(album.id, ids)));
    },
    onSuccess: (_, { adds, removes }) => {
      for (const album of removes) removeFromPages(queryClient, { album: album.id }, assetIds);
      // Photos added to a hidden album become hidden.
      if (adds.some((album) => album.hidden)) markHiddenInPages(queryClient, assetIds);
      for (const album of adds) void queryClient.invalidateQueries({ queryKey: assetQueryKey({ album: album.id }) });
      // Refetches details and counts, which the responses give without hidden members.
      invalidateAlbums(queryClient);
      toast.show(summary(assetIds.length, adds, removes));
      onApplied?.({ hidden: adds.some((album) => album.hidden) });
      onClose();
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });

  const submitCreate = (event: FormEvent) => {
    event.preventDefault();
    const name = newName.trim();
    if (name !== '') create.mutate({ name, hidden: newHidden });
  };

  if (albums.error !== null) return <ErrorBlock error={albums.error} onRetry={albums.refetch} />;
  if (reflectMembership && membership.isError) return <ErrorBlock error={membership.error} onRetry={() => void membership.refetch()} />;
  if (albums.data === undefined || (reflectMembership && membership.isPending)) return <LoadingBlock label="Loading albums" />;

  const choices = excludeAlbumId === undefined ? albums.data : albums.data.filter((album) => album.id !== excludeAlbumId);
  const adds = choices.filter((album) => isChecked(album.id) && !members.has(album.id));
  const removes = choices.filter((album) => !isChecked(album.id) && members.has(album.id));
  const busy = apply.isPending || create.isPending;

  const row = (album: Album) => (
    <li key={album.id}>
      <label className="field field-inline">
        <input type="checkbox" checked={isChecked(album.id)} disabled={busy} onChange={(e) => setChecked(album.id, e.target.checked)} />
        <span>
          {album.hidden && (
            <span role="img" aria-label="Hidden" title="Hidden">
              <EyeOffIcon />
            </span>
          )}
          {album.name}
        </span>
        <span className="hint">{plural(album.assetCount, 'item')}</span>
      </label>
    </li>
  );

  return (
    <>
      {choices.length === 0 ? (
        <p>{excludeAlbumId === undefined ? 'No albums yet. Create one below.' : 'No other albums yet. Create one below.'}</p>
      ) : (
        <ul className="album-picker" aria-label="Albums">
          {choices.map(row)}
        </ul>
      )}
      <form className="album-picker-create" onSubmit={submitCreate}>
        <input
          value={newName}
          onChange={(e) => setNewName(e.target.value)}
          placeholder="New album name"
          aria-label="New album name"
          maxLength={128}
          autoComplete="off"
          disabled={busy}
        />
        <label className="field field-inline album-picker-hidden-toggle" title="Create the album hidden">
          <input type="checkbox" checked={newHidden} disabled={busy} onChange={(e) => setNewHidden(e.target.checked)} />
          <span>hidden</span>
        </label>
        <button type="submit" className="btn" disabled={busy || newName.trim() === ''}>
          Create new album
        </button>
      </form>
      <div className="dialog-actions">
        <button type="button" className="btn" onClick={onClose} disabled={busy}>
          Cancel
        </button>
        <button type="button" className="btn btn-primary" disabled={busy || (adds.length === 0 && removes.length === 0)} onClick={() => apply.mutate({ adds, removes })}>
          {apply.isPending ? 'Applying…' : 'Apply'}
        </button>
      </div>
    </>
  );
}

function summary(count: number, adds: readonly Album[], removes: readonly Album[]): string {
  const target = (list: readonly Album[]) => (list.length === 1 ? list[0]?.name ?? '' : plural(list.length, 'album'));
  const hidden = adds.some((album) => album.hidden);
  if (adds.length > 0 && removes.length > 0) return hidden ? 'Albums updated and hidden' : 'Albums updated';
  if (removes.length > 0) return `Removed from ${target(removes)}`;
  const added = count === 1 ? `Added to ${target(adds)}` : `Added ${plural(count, 'item')} to ${target(adds)}`;
  return hidden ? `${added} and hidden` : added;
}
