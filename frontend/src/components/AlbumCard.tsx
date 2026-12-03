import { Link } from 'react-router';
import { assetUrl } from '../api/endpoints';
import type { Album } from '../api/types';
import { plural } from '../util/format';
import { EyeOffIcon } from './HideIcon';

/** Cover, name and item count linking to the album page (or [to]); used by the albums and partner pages; hidden albums get a badge. */
export function AlbumCard({ album, to = `/albums/${album.id}` }: { album: Album; to?: string }) {
  return (
    <Link to={to} className="album-card" aria-label={album.name}>
      {album.coverAssetId !== null ? (
        <img className="album-cover" src={assetUrl.thumbnail(album.coverAssetId)} alt="" loading="lazy" decoding="async" />
      ) : (
        <div className="album-cover album-cover-empty">
          <span>EMPTY</span>
        </div>
      )}
      {album.hidden && (
        <span className="album-badge-hidden" aria-label="Hidden" title="Hidden">
          <EyeOffIcon />
        </span>
      )}
      <span className="album-name">{album.name}</span>
      <span className="album-count">{plural(album.assetCount, 'item')}</span>
    </Link>
  );
}
