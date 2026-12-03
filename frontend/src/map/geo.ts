/** A box in degrees. `west > east` means it crosses the antimeridian. */
export interface Area {
  west: number;
  south: number;
  east: number;
  north: number;
}

/** Size in degrees of the cells nearby items are grouped by; the lattice starts at -180/-90. */
export interface Grid {
  cellLon: number;
  cellLat: number;
}

export interface MapView {
  lat: number;
  lng: number;
  zoom: number;
}

export const WORLD: Area = { west: -180, south: -90, east: 180, north: 90 };

/** Zoom of a link that shows one item's surroundings. */
export const ITEM_ZOOM = 15;

// A cell is about this many pixels wide; the map draws the world 512 px wide at zoom 0.
const CELL_PX = 72;
const WORLD_PX = 512;

/**
 * Cell size for a zoom level and the latitude at the centre of the view. Longitude steps halve per whole zoom level;
 * the latitude step is the longitude step times a power of two, so cells are roughly square on screen. The Android
 * app uses the same function.
 */
export function gridFor(zoom: number, centreLat: number): Grid {
  const cellLon = (360 * CELL_PX) / (WORLD_PX * 2 ** Math.max(0, Math.floor(zoom)));
  const cos = Math.cos((Math.min(Math.abs(centreLat), 89.9) * Math.PI) / 180);
  const factor = Math.min(1, Math.max(1 / 8, 2 ** Math.round(Math.log2(cos))));
  return { cellLon, cellLat: cellLon * factor };
}

/** Into [-180, 180); 180 itself becomes -180. */
function wrapLon(lon: number): number {
  return ((((lon + 180) % 360) + 360) % 360) - 180;
}

/**
 * The box to ask clusters for: the visible bounds grown to whole cells plus one ring, so markers at the edge keep
 * their count while panning. `bounds` may run past ±180 (the map repeats the world). Null for the whole world.
 */
export function requestBox(bounds: Area, grid: Grid): Area | null {
  const rows = Math.ceil(180 / grid.cellLat);
  const bottom = Math.max(0, Math.floor((Math.max(bounds.south, -90) + 90) / grid.cellLat) - 1);
  const top = Math.min(rows - 1, Math.floor((Math.min(bounds.north, 90) + 90) / grid.cellLat) + 1);
  const south = -90 + bottom * grid.cellLat;
  const north = Math.min(90, -90 + (top + 1) * grid.cellLat);

  const columns = Math.ceil(360 / grid.cellLon);
  let west = -180;
  let east = 180;
  if (bounds.east - bounds.west < 360) {
    const first = Math.floor((wrapLon(bounds.west) + 180) / grid.cellLon);
    const last = Math.floor((wrapLon(bounds.east) + 180) / grid.cellLon);
    const visible = first <= last ? last - first + 1 : columns - first + last + 1;
    if (visible + 2 < columns) {
      west = -180 + ((first - 1 + columns) % columns) * grid.cellLon;
      east = Math.min(180, -180 + (((last + 1) % columns) + 1) * grid.cellLon);
    }
  }
  if (west === -180 && east === 180 && south === -90 && north === 90) return null;
  return { west, south, east, north };
}

/** The smallest box around all of them, or null for none. Does not look for a shorter way across the antimeridian. */
export function unionBounds(areas: readonly Area[]): Area | null {
  const first = areas[0];
  if (first === undefined) return null;
  return areas.reduce<Area>(
    (all, area) => ({
      west: Math.min(all.west, area.west),
      south: Math.min(all.south, area.south),
      east: Math.max(all.east, area.east),
      north: Math.max(all.north, area.north),
    }),
    { west: first.west, south: first.south, east: first.east, north: first.north },
  );
}

/** "west,south,east,north"; numbers survive the round trip exactly. */
export function formatArea(area: Area): string {
  return `${area.west},${area.south},${area.east},${area.north}`;
}

export function parseArea(text: string | null): Area | null {
  if (text === null) return null;
  const parts = text.split(',');
  if (parts.length !== 4 || parts.some((part) => part.trim() === '')) return null;
  const [west, south, east, north] = parts.map(Number) as [number, number, number, number];
  if (![west, south, east, north].every(Number.isFinite)) return null;
  if (Math.abs(west) > 180 || Math.abs(east) > 180 || south < -90 || north > 90 || south > north) return null;
  return { west, south, east, north };
}

/** The view as it is written to the address: five decimals of a degree are about a metre. */
export function viewParams(view: MapView): { lat: string; lng: string; z: string } {
  return { lat: view.lat.toFixed(5), lng: wrapLon(view.lng).toFixed(5), z: view.zoom.toFixed(2) };
}

export function sameView(a: MapView, b: MapView): boolean {
  const left = viewParams(a);
  const right = viewParams(b);
  return left.lat === right.lat && left.lng === right.lng && left.z === right.z;
}

export function parseView(params: URLSearchParams): MapView | null {
  const [lat, lng, zoom] = ['lat', 'lng', 'z'].map((name) => {
    const value = params.get(name);
    return value === null || value.trim() === '' ? Number.NaN : Number(value);
  }) as [number, number, number];
  if (![lat, lng, zoom].every(Number.isFinite)) return null;
  if (Math.abs(lat) > 90 || Math.abs(lng) > 180 || zoom < 0 || zoom > 24) return null;
  return { lat, lng, zoom };
}

/** Address of the map at a view, optionally with the panel of a place open. */
export function mapPath(view: MapView | null, place: Area | null = null): string {
  const params = new URLSearchParams(view === null ? {} : viewParams(view));
  if (place !== null) params.set('place', formatArea(place));
  const query = params.toString();
  return query === '' ? '/map' : `/map?${query}`;
}

/** Address of the viewer for an item of a place; previous and next stay within `area`. */
export function placeViewerPath(assetId: string, area: Area): string {
  return `/map/photos/${assetId}?${new URLSearchParams({ area: formatArea(area) }).toString()}`;
}
