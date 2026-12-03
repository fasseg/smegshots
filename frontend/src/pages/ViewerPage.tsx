import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, assetUrl } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Asset, Rating } from '../api/types';
import { AlbumPickerDialog } from '../components/AlbumPickerDialog';
import { AssetAlbums } from '../components/AssetAlbums';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { MetadataDialog } from '../components/MetadataDialog';
import { ErrorBlock, LoadingBlock } from '../components/Status';
import { StarRating } from '../components/StarRating';
import { EyeIcon, EyeOffIcon } from '../components/HideIcon';
import { errorMessage } from '../util/errors';
import { useToast } from '../components/Toast';
import { invalidateAlbums, storeAlbum, useAlbum } from '../hooks/useAlbums';
import { useHideAssets, useUnhideAssets } from '../hooks/useHidden';
import { useAuth } from '../auth/AuthContext';
import { useShowHidden } from '../auth/ShowHiddenContext';
import {
  isAssetListKey,
  removeFromAllAlbumPages,
  removeFromPages,
  removeFromTimelines,
  replaceInAllPages,
  useAssetPages,
  type AssetSource,
} from '../hooks/useAssetPages';
import { noteViewed, viewerOrigin } from '../hooks/useListScroll';
import { useRateAssets } from '../hooks/useRating';
import { readRatingFilter } from '../hooks/useRatingFilter';
import { readKindFilter } from '../hooks/useKindFilter';
import { readOriginFilter } from '../hooks/useOriginFilter';
import type { FilterPage } from '../hooks/useStoredFilter';
import { ITEM_ZOOM, WORLD, mapPath, parseArea } from '../map/geo';
import { jumpDayOf } from '../util/days';
import { stars } from '../util/rating';
import { writePosition } from '../util/timelinePosition';
import { formatCoordinates, formatDuration, formatInstant, formatLocalDateTime, humanSize, osmLink } from '../util/format';
import { trashMessage } from '../util/trash';

type Pending = 'trash' | 'remove' | 'albums' | 'revert';

const RATING_KEYS: Record<string, Rating> = { '0': 0, '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 };

/** True while focus sits in a text field, where digit keys must not rate. */
function typingTarget(target: EventTarget | null): boolean {
  const element = target instanceof HTMLElement ? target : document.activeElement;
  if (!(element instanceof HTMLElement)) return false;
  return element.isContentEditable || element instanceof HTMLInputElement || element instanceof HTMLTextAreaElement || element instanceof HTMLSelectElement;
}

/** "IMG_1.HEIC" -> "IMG_1-edited.jpg", the name the server gives the edited JPEG. */
function editedFileName(fileName: string): string {
  const dot = fileName.lastIndexOf('.');
  return `${dot > 0 ? fileName.slice(0, dot) : fileName}-edited.jpg`;
}

/**
 * Shows one asset from the timeline (including hidden items while "Show hidden" is on) or, when opened via
 * /albums/:albumId/photos/:id, from that album. Under /shared/:ownerId it pages through that owner's shared library or
 * album. With `place` (/map/photos/:id?area=west,south,east,north) it pages through the items located in that area of
 * the map. Shared assets are read-only: no rating, album, hide or trash actions.
 */
export function ViewerPage({ place = false }: { place?: boolean }) {
  const { id = '', albumId, ownerId } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const viewerState: unknown = location.state;
  const origin = viewerOrigin(viewerState);
  const queryClient = useQueryClient();
  const toast = useToast();
  const { showHidden } = useShowHidden();
  const { user } = useAuth();
  // The area a map marker stands for; an address without one pages through everything on the map.
  const areaText = place ? new URLSearchParams(location.search).get('area') : null;
  const area = place ? (parseArea(areaText) ?? WORLD) : null;
  const source: AssetSource =
    area !== null
      ? { place: area }
      : albumId !== undefined
        ? { album: albumId, partner: ownerId !== undefined }
        : ownerId !== undefined
          ? { shared: ownerId }
          : 'assets';
  // Prev/next stay within the list as filtered on the page the viewer was opened from; the map has no filters.
  const filterPage: FilterPage = albumId !== undefined ? 'album' : ownerId !== undefined ? 'shared' : 'timeline';
  const [ratingFilter] = useState(() => (place ? 'all' : readRatingFilter(filterPage)));
  const [kindFilter] = useState(() => (place ? 'all' : readKindFilter(filterPage)));
  const [originFilter] = useState(() => (filterPage === 'timeline' && !place ? readOriginFilter(filterPage) : 'all'));
  // Opened from a timeline jumped to a day: the same list, so prev/next follow its loaded pages.
  const jumpDay = albumId !== undefined || place ? null : jumpDayOf(origin);
  // Deep link or reload to an asset outside the newest page: page the list around its own day instead.
  const [coldDay, setColdDay] = useState<string | null>(null);
  const day = coldDay ?? jumpDay;
  const timeline = useAssetPages(source, ratingFilter, kindFilter, true, day, originFilter);
  const album = useAlbum(albumId ?? '', albumId !== undefined, ownerId !== undefined);
  const [infoOpen, setInfoOpen] = useState(true);
  const [pending, setPending] = useState<Pending | null>(null);
  const [metadataOpen, setMetadataOpen] = useState(false);
  // Any open dialog owns the keyboard.
  const confirmOpen = pending !== null || metadataOpen;
  const sharedBase = ownerId === undefined ? '' : `/shared/${ownerId}`;
  const basePath = place ? '/map' : albumId === undefined ? sharedBase : `${sharedBase}/albums/${albumId}`;
  const backLabel = place ? 'Back to map' : albumId === undefined ? (ownerId === undefined ? 'Back to photos' : 'Back to shared photos') : 'Back to album';

  const index = timeline.items.findIndex((a) => a.id === id);
  const inTimeline = index >= 0;
  const single = useQuery({
    queryKey: ['asset', id],
    queryFn: () => api.asset(id),
    // Stays on while the list around its day loads, so it is fetched once.
    enabled: !inTimeline && (timeline.isSuccess || coldDay !== null),
    retry: (count, error) => !isApiError(error) && count < 2,
  });
  const asset: Asset | undefined = inTimeline ? timeline.items[index] : single.data;
  // Albums and places only page from the top: an asset further down is shown on its own.
  if (albumId === undefined && !place && coldDay === null && timeline.isSuccess && !inTimeline && single.data !== undefined) {
    setColdDay(single.data.takenAtLocal.slice(0, 10));
  }
  // Where a deep link closes to: the list, or the map around the asset with its place open.
  const listPath = !place
    ? basePath === ''
      ? '/'
      : basePath
    : asset === undefined || asset.latitude === null || asset.longitude === null
      ? '/map'
      : mapPath({ lat: asset.latitude, lng: asset.longitude, zoom: ITEM_ZOOM }, parseArea(areaText));
  const readOnly = asset?.shared === true;
  const prev = inTimeline && index > 0 ? timeline.items[index - 1] : undefined;
  const next = inTimeline && index < timeline.items.length - 1 ? timeline.items[index + 1] : undefined;

  // Prefetch the next page when the viewer reaches the end of the loaded timeline, and the newer one at its start
  // (jumped timelines only). One direction at a time: starting a fetch cancels one in flight.
  const { hasNextPage, isFetchingNextPage, fetchNextPage, hasPreviousPage, isFetchingPreviousPage, fetchPreviousPage } = timeline;
  const fetchingPage = isFetchingNextPage || isFetchingPreviousPage;
  useEffect(() => {
    if (inTimeline && next === undefined && hasNextPage && !fetchingPage) {
      void fetchNextPage();
    }
  }, [inTimeline, next, hasNextPage, fetchingPage, fetchNextPage]);
  useEffect(() => {
    if (inTimeline && prev === undefined && hasPreviousPage && !fetchingPage) {
      void fetchPreviousPage();
    }
  }, [inTimeline, prev, hasPreviousPage, fetchingPage, fetchPreviousPage]);

  // Opened from a list in this tab: step back like the browser's Back. Deep link: replace, leaving no viewer entry.
  const closing = useRef(false);
  const close = useCallback(() => {
    if (closing.current) return;
    closing.current = true;
    if (origin !== null) void navigate(-1);
    else void navigate(listPath, { replace: true });
  }, [navigate, origin, listPath]);
  // Keeps the origin state so closing still goes back after prev/next, and the query that names a map area.
  const search = location.search;
  const goTo = useCallback((target: Asset | undefined) => {
    if (target !== undefined) void navigate(`${basePath}/photos/${target.id}${search}`, { replace: true, state: viewerState });
  }, [navigate, basePath, search, viewerState]);

  // Lets the list reveal the asset viewed last.
  useEffect(() => {
    if (origin !== null) noteViewed(id);
  }, [origin, id]);

  // Remembers the photo for the timeline, so a reload or restart reopens the library there. Hidden items are left out.
  const userId = user?.id ?? null;
  const viewedId = source === 'assets' && asset !== undefined && !asset.hidden ? asset.id : null;
  const viewedDay = asset?.takenAtLocal.slice(0, 10) ?? null;
  // The list the viewer returns to: the one it was opened from, or for a deep link the one around the asset.
  const listDay = origin !== null ? jumpDay : day;
  useEffect(() => {
    if (viewedId !== null && viewedDay !== null) writePosition(userId, { assetId: viewedId, day: viewedDay, listDay, viewed: true });
  }, [userId, viewedId, viewedDay, listDay]);

  // Rated items keep their place in the (maybe filtered) list while the viewer is open; refetch once it closes.
  const rated = useRef(false);
  const { mutate: rate } = useRateAssets();
  useEffect(
    () => () => {
      if (rated.current) void queryClient.invalidateQueries({ predicate: (query) => isAssetListKey(query.queryKey) });
    },
    [queryClient],
  );
  const currentRating = asset?.rating;
  const setRating = useCallback(
    (rating: Rating) => {
      if (readOnly || currentRating === undefined || currentRating === rating) return;
      rated.current = true;
      rate({ ids: [id], rating });
    },
    [readOnly, currentRating, id, rate],
  );

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (confirmOpen) return;
      const rating = RATING_KEYS[event.key];
      if (rating !== undefined) {
        if (!event.ctrlKey && !event.metaKey && !event.altKey && !typingTarget(event.target)) setRating(rating);
        return;
      }
      if (event.key === 'Escape') close();
      else if (event.key === 'ArrowLeft') goTo(prev);
      else if (event.key === 'ArrowRight') goTo(next);
      else if (event.key === 'i') setInfoOpen((v) => !v);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [close, goTo, prev, next, confirmOpen, setRating]);

  const onError = (error: unknown) => toast.show(errorMessage(error), 'error');
  /** Leaves the current asset for its neighbour, or closes when it was the last one. */
  const moveOn = () => {
    const target = next ?? prev;
    setPending(null);
    if (target !== undefined) goTo(target);
    else close();
  };

  // With "Show hidden" on the lists keep (un)hidden items, so the viewer stays and the action flips.
  const hide = useHideAssets(showHidden ? undefined : moveOn);
  const unhide = useUnhideAssets(showHidden ? undefined : moveOn);

  // A hidden asset closes once "Show hidden" goes off; while its list reloads, the last loaded asset decides.
  const assetHidden = asset?.hidden;
  const lastHidden = useRef(false);
  useEffect(() => {
    if (assetHidden !== undefined) lastHidden.current = assetHidden;
    if (!showHidden && lastHidden.current) close();
  }, [showHidden, assetHidden, close]);
  const trash = useMutation({
    mutationFn: (assetId: string) => api.trashAssets([assetId]),
    onSuccess: (_, assetId) => {
      removeFromTimelines(queryClient, [assetId]);
      removeFromAllAlbumPages(queryClient, [assetId]);
      void queryClient.invalidateQueries({ queryKey: ['trash'] });
      invalidateAlbums(queryClient);
      toast.show('Moved to trash');
      moveOn();
    },
    onError,
  });
  const removeFromAlbum = useMutation({
    mutationFn: (assetId: string) => api.removeFromAlbum(albumId ?? '', [assetId]),
    onSuccess: (updated, assetId) => {
      removeFromPages(queryClient, source, [assetId]);
      storeAlbum(queryClient, updated);
      toast.show(`Removed from ${updated.name}`);
      moveOn();
    },
    onError,
  });
  const revert = useMutation({
    mutationFn: (assetId: string) => api.revertEdit(assetId),
    onSuccess: (updated) => {
      replaceInAllPages(queryClient, [updated]);
      queryClient.setQueryData(['asset', updated.id], updated);
      // Album covers may show this asset.
      invalidateAlbums(queryClient);
      setPending(null);
      toast.show('Reverted to original');
    },
    onError,
  });
  const setCover = useMutation({
    mutationFn: (assetId: string) => {
      const current = album.data;
      if (current === undefined) throw new Error('Album not loaded');
      return api.updateAlbum(current.id, { name: current.name, description: current.description, coverAssetId: assetId });
    },
    onSuccess: (updated) => {
      storeAlbum(queryClient, updated);
      toast.show('Album cover set');
    },
    onError,
  });

  // The single asset stays on screen while the list around its day loads.
  if (asset === undefined && (timeline.isPending || (single.isPending && single.isEnabled))) {
    return <div className="viewer"><LoadingBlock /></div>;
  }
  if (asset === undefined) {
    return (
      <div className="viewer viewer-message">
        <ErrorBlock error={single.error ?? timeline.error ?? new Error('Asset not found')} />
        <Link
          to={listPath}
          className="btn"
          onClick={(event) => {
            event.preventDefault();
            close();
          }}
        >
          {backLabel}
        </Link>
      </div>
    );
  }

  const isVideo = asset.mediaKind === 'VIDEO';
  // Remounts the image when the content changes, dropping the stale frame.
  const mediaKey = `${asset.id}@${asset.contentVersion}`;

  return (
    <div className={`viewer${infoOpen ? ' viewer-info-open' : ''}`}>
      <div className="viewer-toolbar">
        <button type="button" className="btn btn-ghost" onClick={close} aria-label="Close viewer">
          ✕
        </button>
        <span className="viewer-title">{asset.fileName}</span>
        {asset.edited && <span className="tag">Edited</span>}
        <span className="spacer" />
        <StarRating value={asset.rating} onChange={readOnly ? undefined : setRating} />
        {asset.edited ? (
          <>
            <a className="btn btn-ghost" href={assetUrl.editedImage(asset.id, asset.contentVersion)} download={editedFileName(asset.fileName)}>
              Download
            </a>
            <a className="btn btn-ghost" href={assetUrl.original(asset.id)} download={asset.fileName}>
              Download original
            </a>
          </>
        ) : (
          <a className="btn btn-ghost" href={assetUrl.original(asset.id)} download={asset.fileName}>
            Download
          </a>
        )}
        {asset.edited && !readOnly && (
          <button type="button" className="btn btn-ghost" onClick={() => setPending('revert')}>
            Revert to original
          </button>
        )}
        {!readOnly && (
          <button type="button" className="btn btn-ghost" onClick={() => setPending('albums')}>
            Add to album
          </button>
        )}
        {albumId !== undefined && !readOnly && (
          <>
            <button
              type="button"
              className="btn btn-ghost"
              disabled={album.data === undefined || album.data.coverAssetId === asset.id || setCover.isPending}
              onClick={() => setCover.mutate(asset.id)}
            >
              Set as album cover
            </button>
            <button type="button" className="btn btn-ghost" onClick={() => setPending('remove')}>
              Remove from album
            </button>
          </>
        )}
        {readOnly ? null : asset.hidden ? (
          <button type="button" className="btn btn-ghost" disabled={unhide.isPending} onClick={() => unhide.mutate([asset.id])}>
            <EyeIcon /> Unhide
          </button>
        ) : (
          <button type="button" className="btn btn-ghost" disabled={hide.isPending} onClick={() => hide.mutate([asset.id])}>
            <EyeOffIcon /> Hide
          </button>
        )}
        {!asset.shared && !readOnly && (
          <button type="button" className="btn btn-ghost" onClick={() => setPending('trash')}>
            Move to trash
          </button>
        )}
        <button type="button" className="btn btn-ghost" onClick={() => setInfoOpen((v) => !v)} aria-pressed={infoOpen}>
          Info
        </button>
      </div>
      <div className="viewer-stage">
        <button type="button" className="viewer-nav viewer-nav-prev" onClick={() => goTo(prev)} disabled={prev === undefined} aria-label="Previous">
          ‹
        </button>
        <div className="viewer-media">
          {isVideo ? (
            <video key={asset.id} src={assetUrl.original(asset.id)} controls autoPlay playsInline />
          ) : asset.hasThumbnail ? (
            <img key={mediaKey} src={assetUrl.preview(asset.id, asset.contentVersion)} alt={asset.fileName} />
          ) : asset.edited ? (
            <img key={mediaKey} src={assetUrl.editedImage(asset.id, asset.contentVersion)} alt={asset.fileName} />
          ) : (
            <div className="viewer-placeholder">
              <span>No preview available</span>
              <a className="btn" href={assetUrl.original(asset.id)} download={asset.fileName}>Download original</a>
            </div>
          )}
        </div>
        <button type="button" className="viewer-nav viewer-nav-next" onClick={() => goTo(next)} disabled={next === undefined} aria-label="Next">
          ›
        </button>
      </div>
      {infoOpen && (
        <InfoPanel
          asset={asset}
          onShowMetadata={() => setMetadataOpen(true)}
          // Out of the album being paged through: its viewer moves on, like "Remove from album" above.
          onRemovedFromAlbum={(removedFrom) => {
            if (removedFrom === albumId) moveOn();
          }}
        />
      )}
      <MetadataDialog open={metadataOpen} assetId={asset.id} fileName={asset.fileName} onClose={() => setMetadataOpen(false)} />
      <ConfirmDialog
        open={pending === 'trash'}
        title="Move to trash?"
        message={trashMessage([asset], asset.fileName)}
        confirmLabel="Move to trash"
        busy={trash.isPending}
        onConfirm={() => trash.mutate(asset.id)}
        onCancel={() => setPending(null)}
      />
      <ConfirmDialog
        open={pending === 'remove'}
        title="Remove from album?"
        message={`${asset.fileName} will be removed from ${album.data?.name ?? 'this album'}. It stays in your library.`}
        confirmLabel="Remove"
        busy={removeFromAlbum.isPending}
        onConfirm={() => removeFromAlbum.mutate(asset.id)}
        onCancel={() => setPending(null)}
      />
      <ConfirmDialog
        open={pending === 'revert'}
        title="Revert to original?"
        message={`Your edits to ${asset.fileName} will be discarded and the original shown again.`}
        confirmLabel="Revert"
        busy={revert.isPending}
        onConfirm={() => revert.mutate(asset.id)}
        onCancel={() => setPending(null)}
      />
      {!readOnly && (
        <AlbumPickerDialog
          open={pending === 'albums'}
          assetIds={[asset.id]}
          reflectMembership
          onClose={() => setPending(null)}
          // In a hidden album the photo is hidden itself: unless hidden items show, the viewer leaves it like after "Hide".
          onApplied={({ hidden }) => {
            if (hidden && !showHidden) moveOn();
          }}
        />
      )}
    </div>
  );
}

interface InfoPanelProps {
  asset: Asset;
  onShowMetadata: () => void;
  /** The asset left the album with this id through the panel's "Remove" button. */
  onRemovedFromAlbum: (albumId: string) => void;
}

function InfoPanel({ asset, onShowMetadata, onRemovedFromAlbum }: InfoPanelProps) {
  const camera = [asset.cameraMake, asset.cameraModel].filter((v) => v !== null && v !== '').join(' ');
  const rows: [string, ReactNode][] = [
    ...(asset.shared ? ([['Owner', asset.ownerName ?? '-']] satisfies [string, ReactNode][]) : []),
    ['File name', asset.fileName],
    ['Taken', formatLocalDateTime(asset.takenAtLocal)],
    ['Camera', camera === '' ? '-' : camera],
    ['Dimensions', asset.width !== null && asset.height !== null ? `${asset.width} × ${asset.height}` : '-'],
    ...(asset.edited
      ? ([
          ['Edited', asset.editedAt !== null ? formatInstant(asset.editedAt) : 'Yes'],
          ['Original dimensions', asset.originalWidth !== null && asset.originalHeight !== null ? `${asset.originalWidth} × ${asset.originalHeight}` : '-'],
        ] satisfies [string, ReactNode][])
      : []),
    ['Duration', asset.durationMs !== null ? formatDuration(asset.durationMs) : '-'],
    ['Size', humanSize(asset.sizeBytes)],
    ['Type', asset.mimeType],
    [
      'Location',
      asset.latitude !== null && asset.longitude !== null ? (
        <>
          <Link to={mapPath({ lat: asset.latitude, lng: asset.longitude, zoom: ITEM_ZOOM })} title="Show on the map">
            {formatCoordinates(asset.latitude, asset.longitude)}
          </Link>{' '}
          <a className="info-extern" href={osmLink(asset.latitude, asset.longitude)} target="_blank" rel="noreferrer">
            OpenStreetMap
          </a>
        </>
      ) : (
        '-'
      ),
    ],
    ['Rating', asset.rating > 0 ? stars(asset.rating) : 'None'],
    ['Status', asset.hidden ? `${asset.status} (hidden)` : asset.status],
    [
      'Source',
      asset.source === 'EXTERNAL' ? (
        <>
          {asset.source} <span className="tag">Read-only library</span>
        </>
      ) : (
        asset.source
      ),
    ],
    // Album membership is the owner's; the server lists none for a partner's asset.
    ...(asset.shared
      ? []
      : ([['Albums', <AssetAlbums key={asset.id} assetId={asset.id} onRemoved={(album) => onRemovedFromAlbum(album.id)} />]] satisfies [string, ReactNode][])),
  ];
  return (
    <aside className="info-panel" aria-label="Asset details">
      <h2>Details</h2>
      <dl>
        {rows.map(([label, value]) => (
          <div key={label} className="info-row">
            <dt>{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
      </dl>
      <button type="button" className="btn btn-small" onClick={onShowMetadata}>
        Show all metadata
      </button>
    </aside>
  );
}
