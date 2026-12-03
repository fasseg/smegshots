import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { AlbumCard } from '../components/AlbumCard';
import { AlbumFormDialog, type AlbumFormValues } from '../components/AlbumFormDialog';
import { EmptyBlock, ErrorBlock, LoadingBlock } from '../components/Status';
import { useToast } from '../components/Toast';
import { invalidateAlbums, storeInAlbumLists, useAlbums } from '../hooks/useAlbums';
import { errorMessage } from '../util/errors';

/** Own albums; hidden ones are mixed in (badged) while "Show hidden" is on. */
export function AlbumsPage() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const albums = useAlbums();
  const [creating, setCreating] = useState(false);

  const create = useMutation({
    mutationFn: (values: AlbumFormValues) => api.createAlbum({ name: values.name, description: values.description === '' ? null : values.description }),
    onSuccess: (album) => {
      storeInAlbumLists(queryClient, album);
      invalidateAlbums(queryClient);
      toast.show(`Album ${album.name} created`);
      setCreating(false);
    },
  });

  return (
    <>
      <div className="page-header">
        <h1>Albums</h1>
        <span className="spacer" />
        <button type="button" className="btn btn-primary" onClick={() => { create.reset(); setCreating(true); }}>
          New album
        </button>
      </div>
      {albums.isPending && <LoadingBlock label="Loading albums" />}
      {albums.isError && <ErrorBlock error={albums.error} onRetry={() => void albums.refetch()} />}
      {albums.isSuccess && albums.data.length === 0 && <EmptyBlock>No albums yet. Create one to group your photos.</EmptyBlock>}
      {albums.isSuccess && albums.data.length > 0 && (
        <ul className="album-grid" aria-label="Albums">
          {albums.data.map((album) => (
            <li key={album.id}>
              <AlbumCard album={album} />
            </li>
          ))}
        </ul>
      )}
      <AlbumFormDialog
        open={creating}
        title="New album"
        submitLabel="Create album"
        busy={create.isPending}
        error={create.isError ? errorMessage(create.error) : null}
        onSubmit={(values) => create.mutate(values)}
        onCancel={() => setCreating(false)}
      />
    </>
  );
}
