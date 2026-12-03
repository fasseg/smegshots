import { useFileDrop } from '../upload/useFileDrop';

/** Makes the whole page a drop target and shows a full-screen hint while files are dragged over it. */
export function DropOverlay({ albumId = null }: { albumId?: string | null }) {
  const dragging = useFileDrop(albumId);
  if (!dragging) return null;
  return (
    <div className="drop-overlay" role="presentation" data-testid="drop-overlay">
      <div className="drop-overlay-box">{albumId === null ? 'Drop photos and videos to upload' : 'Drop photos and videos to upload into this album'}</div>
    </div>
  );
}
