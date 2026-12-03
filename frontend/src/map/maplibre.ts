import { GPUInitializationError, Map as MapLibreMap, Marker, NavigationControl, setWorkerUrl } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
// The library looks for its worker next to its own module, which is not where the bundler puts it. Bundled as a
// worker it also gets a .js name, which every web server delivers as JavaScript (.mjs is not known to all of them).
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url';
import type { Area, MapView } from './geo';

setWorkerUrl(workerUrl);

/** Built-in map background, used when the server names none. */
export const DEFAULT_STYLE_URL = 'https://tiles.openfreemap.org/styles/dark';

/** Where the map opens: at a view, or fitted around an area. */
export type MapStart = { view: MapView } | { bounds: Area };

/** What the map shows right now. `bounds` may run past ±180 where the world repeats. */
export interface MapCamera extends MapView {
  bounds: Area;
}

/** The part of the map library the app uses; this module is the only one importing the library. */
export interface MapHandle {
  camera(): MapCamera;
  /** Called after every pan, zoom and resize. */
  onMoved(listener: () => void): void;
  jumpTo(view: MapView): void;
  /** Puts an element on the map, centred on the position. */
  addMarker(element: HTMLElement, latitude: number, longitude: number): { remove(): void };
  remove(): void;
}

const FIT_PADDING_PX = 64;

/** Creates a map in `container`. Throws when the browser cannot draw it. */
export function createMap(container: HTMLElement, styleUrl: string, start: MapStart): MapHandle {
  let map: MapLibreMap;
  try {
    map = new MapLibreMap({
      container,
      style: styleUrl,
      ...('view' in start
        ? { center: [start.view.lng, start.view.lat], zoom: start.view.zoom }
        : {
            bounds: [start.bounds.west, start.bounds.south, start.bounds.east, start.bounds.north],
            fitBoundsOptions: { padding: FIT_PADDING_PX, maxZoom: 15 },
          }),
      // The map stays flat and north-up.
      dragRotate: false,
      pitchWithRotate: false,
      touchPitch: false,
      // The map provider gets no Referer; the browser still tells it this site's address in the Origin header.
      transformRequest: (url) => ({ url, referrerPolicy: 'no-referrer' }),
    });
  } catch (error) {
    if (error instanceof GPUInitializationError) {
      throw new Error('The map needs WebGL, which this browser does not provide or has switched off.', { cause: error });
    }
    throw error;
  }
  map.touchZoomRotate.disableRotation();
  map.keyboard.disableRotation();
  map.addControl(new NavigationControl({ showCompass: false }), 'top-left');
  return {
    camera: () => {
      const center = map.getCenter();
      const bounds = map.getBounds();
      return {
        lat: center.lat,
        lng: center.lng,
        zoom: map.getZoom(),
        bounds: { west: bounds.getWest(), south: bounds.getSouth(), east: bounds.getEast(), north: bounds.getNorth() },
      };
    },
    onMoved: (listener) => {
      map.on('moveend', listener);
    },
    jumpTo: (view) => {
      map.jumpTo({ center: [view.lng, view.lat], zoom: view.zoom });
    },
    addMarker: (element, latitude, longitude) => {
      const marker = new Marker({ element }).setLngLat([longitude, latitude]).addTo(map);
      return { remove: () => void marker.remove() };
    },
    remove: () => map.remove(),
  };
}
