import { Link } from 'react-router';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import type { Album } from '../api/types';
import { removeAlbumOfAsset, storeAlbum, useAlbumsOfAsset } from '../hooks/useAlbums';
import { removeFromPages } from '../hooks/useAssetPages';
import { errorMessage } from '../util/errors';
import { EyeOffIcon } from './HideIcon';
import { useToast } from './Toast';

interface AssetAlbumsProps {
  assetId: string;
  /** Called once the asset has left [album], while this asset is still the one shown. */
  onRemoved?: (album: Album) => void;
}

/**
 * The caller's albums containing the asset (hidden ones while "Show hidden" is on), each with a button that takes the
 * asset out of it. Mount it with the asset id as key, so a removal that finishes after moving on stays quiet.
 */
export function AssetAlbums({ assetId, onRemoved }: AssetAlbumsProps) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const albums = useAlbumsOfAsset(assetId);
  const remove = useMutation({
    mutationFn: (album: Album) => api.removeFromAlbum(album.id, [assetId]),
    // Cache updates run even when the viewer has moved on meanwhile.
    onSuccess: (updated, album) => {
      removeAlbumOfAsset(queryClient, assetId, album.id);
      removeFromPages(queryClient, { album: album.id }, [assetId]);
      storeAlbum(queryClient, updated);
      toast.show(`Removed from ${updated.name}`);
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });

  if (albums.isPending) return <span className="muted">Loading…</span>;
  if (albums.isError) {
    return (
      <span className="info-albums-failed">
        <span className="muted">Could not load albums</span>
        <button type="button" className="btn btn-ghost btn-small" onClick={() => void albums.refetch()}>
          Retry
        </button>
      </span>
    );
  }
  if (albums.data.length === 0) return <>None</>;
  return (
    <ul className="info-albums">
      {albums.data.map((album) => (
        <li key={album.id}>
          <Link to={`/albums/${album.id}`}>{album.name}</Link>
          {album.hidden && (
            <span role="img" aria-label="Hidden" title="Hidden">
              <EyeOffIcon />
            </span>
          )}
          <button
            type="button"
            className="btn btn-ghost btn-small"
            aria-label={`Remove from ${album.name}`}
            disabled={remove.isPending}
            onClick={() => remove.mutate(album, { onSuccess: () => onRemoved?.(album) })}
          >
            Remove
          </button>
        </li>
      ))}
    </ul>
  );
}
