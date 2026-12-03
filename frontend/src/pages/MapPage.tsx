import { useCallback, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import type { Asset, MapCluster } from '../api/types';
import { MapCanvas } from '../components/MapCanvas';
import { PlacePanel } from '../components/PlacePanel';
import { EmptyBlock, ErrorBlock, LoadingBlock } from '../components/Status';
import type { ViewerState } from '../hooks/useListScroll';
import { useMapClusters, type ClusterRequest } from '../hooks/useMapClusters';
import { useServerConfig } from '../hooks/useServerConfig';
import { formatArea, gridFor, parseArea, parseView, placeViewerPath, requestBox, unionBounds, viewParams, type Area } from '../map/geo';
import { DEFAULT_STYLE_URL, type MapCamera, type MapStart } from '../map/maplibre';

// Coarse cells over the whole world; their bounds together are where the items are.
const OVERVIEW: ClusterRequest = { grid: gridFor(0, 0), box: null };
const VIEWER_STATE: ViewerState = { from: '/map' };

/**
 * The timeline's items with a location on a map, including hidden ones while "Show hidden" is on. Nearby items share
 * a marker; a marker opens the panel with its items, or the viewer when it stands for a single one. View and open
 * place are kept in the address, so coming back from the viewer restores them.
 */
export function MapPage() {
  const config = useServerConfig();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const view = parseView(params);
  const place = parseArea(params.get('place'));
  // Opened without a view: around everything that has a location.
  const [start, setStart] = useState<MapStart | null>(() => (view === null ? null : { view }));
  const overview = useMapClusters(start === null ? OVERVIEW : null);
  const everything = start === null && overview.data !== undefined ? unionBounds(overview.data) : null;
  if (everything !== null) setStart({ bounds: everything });

  const [camera, setCamera] = useState<MapCamera | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const grid = camera === null ? null : gridFor(camera.zoom, camera.lat);
  const clusters = useMapClusters(camera === null || grid === null ? null : { grid, box: requestBox(camera.bounds, grid) });

  const onMoved = useCallback(
    (moved: MapCamera) => {
      setCamera(moved);
      setParams(
        (previous) => {
          const next = new URLSearchParams(previous);
          for (const [name, value] of Object.entries(viewParams(moved))) next.set(name, value);
          return next;
        },
        { replace: true },
      );
    },
    [setParams],
  );
  const setPlace = useCallback(
    (area: Area | null) => {
      setParams(
        (previous) => {
          const next = new URLSearchParams(previous);
          if (area === null) next.delete('place');
          else next.set('place', formatArea(area));
          return next;
        },
        { replace: true },
      );
    },
    [setParams],
  );
  const openViewer = useCallback((assetId: string, area: Area) => void navigate(placeViewerPath(assetId, area), { state: VIEWER_STATE }), [navigate]);
  const onMarker = useCallback(
    (cluster: MapCluster) => {
      // Without a cover there is no id to open; the panel lists the item.
      if (cluster.count === 1 && cluster.coverId !== null) openViewer(cluster.coverId, cluster);
      else setPlace(cluster);
    },
    [openViewer, setPlace],
  );

  if (config.isPending || (start === null && overview.isPending)) return <LoadingBlock label="Loading map" />;
  if (start === null) {
    if (overview.isError) return <ErrorBlock error={overview.error} onRetry={() => void overview.refetch()} />;
    return <EmptyBlock>No photos with a location yet.</EmptyBlock>;
  }
  if (failure !== null) return <ErrorBlock error={failure} />;
  return (
    <div className="map-page">
      <div className="map-area">
        <MapCanvas
          styleUrl={config.data?.map.styleUrl ?? DEFAULT_STYLE_URL}
          start={start}
          view={view}
          clusters={clusters.data ?? []}
          onMoved={onMoved}
          onOpen={onMarker}
          onFailed={setFailure}
        />
        {clusters.isError && (
          <div className="map-notice" role="alert">
            The photos of this area could not be loaded.{' '}
            <button type="button" className="btn btn-small" onClick={() => void clusters.refetch()}>
              Retry
            </button>
          </div>
        )}
      </div>
      {place !== null && <PlacePanel area={place} onOpen={(asset: Asset) => openViewer(asset.id, place)} onClose={() => setPlace(null)} />}
    </div>
  );
}
