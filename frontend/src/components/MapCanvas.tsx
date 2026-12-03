import { useEffect, useEffectEvent, useLayoutEffect, useRef } from 'react';
import { assetUrl } from '../api/endpoints';
import type { MapCluster } from '../api/types';
import { formatArea, sameView, type MapView } from '../map/geo';
import { createMap, type MapCamera, type MapHandle, type MapStart } from '../map/maplibre';
import { plural } from '../util/format';

interface MapCanvasProps {
  /** MapLibre style of the background. */
  styleUrl: string;
  /** Where the map opens; later changes are ignored. */
  start: MapStart;
  /** The view the address names; the map jumps there when it shows something else. */
  view: MapView | null;
  clusters: readonly MapCluster[];
  /** Called once the map exists and after every pan, zoom and resize. */
  onMoved: (camera: MapCamera) => void;
  onOpen: (cluster: MapCluster) => void;
  /** The browser cannot draw the map, e.g. without WebGL; nothing is shown then. */
  onFailed: (error: unknown) => void;
}

const counts = new Intl.NumberFormat('en-GB', { notation: 'compact', maximumFractionDigits: 1 });

/** "1 item taken here", "12 items taken here". */
const markerLabel = (cluster: MapCluster) => `${plural(cluster.count, 'item')} taken here`;

function markerElement(cluster: MapCluster, onClick: () => void): HTMLButtonElement {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'map-marker';
  button.setAttribute('aria-label', markerLabel(cluster));
  if (cluster.coverId !== null) {
    const image = document.createElement('img');
    image.src = assetUrl.thumbnail(cluster.coverId, cluster.coverVersion ?? undefined);
    image.alt = '';
    image.decoding = 'async';
    image.draggable = false;
    button.append(image);
  }
  if (cluster.count > 1) {
    const count = document.createElement('span');
    count.className = 'map-marker-count';
    count.textContent = counts.format(cluster.count);
    button.append(count);
  }
  button.addEventListener('click', onClick);
  return button;
}

interface Placed {
  /** Everything a marker shows; a change replaces it. */
  shown: string;
  remove: () => void;
}

/** The map with one marker per cluster: its cover's thumbnail and, for several items, their count. */
export function MapCanvas({ styleUrl, start, view, clusters, onMoved, onOpen, onFailed }: MapCanvasProps) {
  const container = useRef<HTMLDivElement>(null);
  const handle = useRef<MapHandle | null>(null);
  const placed = useRef(new Map<string, Placed>());
  const moved = useEffectEvent(onMoved);
  const open = useEffectEvent(onOpen);

  const sync = useEffectEvent((map: MapHandle) => {
    const wanted = new Map(clusters.map((cluster) => [formatArea(cluster), cluster]));
    const shown = (cluster: MapCluster) =>
      [cluster.count, cluster.coverId, cluster.coverVersion, cluster.latitude, cluster.longitude].join('|');
    for (const [key, marker] of placed.current) {
      const cluster = wanted.get(key);
      if (cluster === undefined || shown(cluster) !== marker.shown) {
        marker.remove();
        placed.current.delete(key);
      }
    }
    for (const [key, cluster] of wanted) {
      if (placed.current.has(key)) continue;
      const marker = map.addMarker(markerElement(cluster, () => open(cluster)), cluster.latitude, cluster.longitude);
      placed.current.set(key, { shown: shown(cluster), remove: marker.remove });
    }
  });
  const firstStart = useEffectEvent(() => start);
  const failed = useEffectEvent(onFailed);

  // A layout effect, so the map is gone before the browser reports its removed container as resized: that report
  // arrives ahead of ordinary effect clean-ups and would write the map's view over the address of the next page.
  useLayoutEffect(() => {
    const node = container.current;
    if (node === null) return;
    let map: MapHandle;
    try {
      map = createMap(node, styleUrl, firstStart());
    } catch (error) {
      failed(error);
      return;
    }
    handle.current = map;
    const markers = placed.current;
    let alive = true;
    map.onMoved(() => {
      if (alive && node.isConnected) moved(map.camera());
    });
    return () => {
      alive = false;
      handle.current = null;
      markers.clear();
      map.remove();
    };
  }, [styleUrl]);

  // Reported from an ordinary effect: the router does not take changes of the address before those run.
  useEffect(() => {
    if (handle.current !== null) moved(handle.current.camera());
  }, [styleUrl]);

  useEffect(() => {
    if (handle.current !== null) sync(handle.current);
  }, [clusters, styleUrl]);

  const viewLat = view?.lat;
  const viewLng = view?.lng;
  const viewZoom = view?.zoom;
  useEffect(() => {
    const map = handle.current;
    if (map === null || viewLat === undefined || viewLng === undefined || viewZoom === undefined) return;
    const wanted = { lat: viewLat, lng: viewLng, zoom: viewZoom };
    if (!sameView(wanted, map.camera())) map.jumpTo(wanted);
  }, [viewLat, viewLng, viewZoom]);

  return <div ref={container} className="map-canvas" data-testid="map-canvas" />;
}
