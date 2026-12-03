import { describe, expect, it } from 'vitest';
import { WORLD, formatArea, gridFor, mapPath, parseArea, parseView, placeViewerPath, requestBox, sameView, unionBounds, viewParams } from './geo';

describe('gridFor', () => {
  // The Android app checks the same vectors (MapGridTest).
  it('halves the longitude step per whole zoom level and scales the latitude step by a power of two', () => {
    expect(gridFor(0, 0)).toEqual({ cellLon: 50.625, cellLat: 50.625 });
    expect(gridFor(5.7, 48)).toEqual({ cellLon: 1.58203125, cellLat: 0.791015625 });
    expect(gridFor(10, 70)).toEqual({ cellLon: 0.0494384765625, cellLat: 0.012359619140625 });
  });

  it('keeps the latitude step between an eighth of the longitude step and all of it', () => {
    const polar = gridFor(3, -89);
    expect(polar.cellLat / polar.cellLon).toBe(1 / 8);
    const pole = gridFor(3, 90);
    expect(pole.cellLat / pole.cellLon).toBe(1 / 8);
    const equator = gridFor(3, 10);
    expect(equator.cellLat).toBe(equator.cellLon);
  });

  it('depends only on the whole zoom level and treats north and south alike', () => {
    expect(gridFor(7.01, 52)).toEqual(gridFor(7.99, 52));
    expect(gridFor(7, -52)).toEqual(gridFor(7, 52));
    expect(gridFor(-1, 0)).toEqual(gridFor(0, 0));
  });
});

describe('requestBox', () => {
  const grid = { cellLon: 1, cellLat: 0.5 };

  it('grows the view to whole cells plus one ring', () => {
    expect(requestBox({ west: 10.2, south: 47.1, east: 12.7, north: 48.3 }, grid)).toEqual({ west: 9, south: 46.5, east: 14, north: 49 });
  });

  it('crosses the antimeridian with west greater than east', () => {
    expect(requestBox({ west: 178.5, south: -18, east: 181.5, north: -16 }, grid)).toEqual({ west: 177, south: -18.5, east: -177, north: -15 });
    // The same view named by a repeated world.
    expect(requestBox({ west: -181.5, south: -18, east: -178.5, north: -16 }, grid)).toEqual({ west: 177, south: -18.5, east: -177, north: -15 });
  });

  it('wraps a view lying wholly in a repeated world', () => {
    expect(requestBox({ west: 370.2, south: 0.1, east: 372.7, north: 1.3 }, grid)).toEqual({ west: 9, south: -0.5, east: 14, north: 2 });
  });

  it('lets the ring reach across the antimeridian', () => {
    expect(requestBox({ west: -179.5, south: 0.1, east: -178.5, north: 0.2 }, grid)).toEqual({ west: 179, south: -0.5, east: -177, north: 1 });
  });

  it('stays within the poles', () => {
    expect(requestBox({ west: 0.5, south: -89.9, east: 1.5, north: 89.9 }, grid)).toEqual({ west: -1, south: -90, east: 3, north: 90 });
  });

  it('asks for all longitudes once the view is as wide as the world, and for the whole world as null', () => {
    expect(requestBox({ west: -200, south: 10.1, east: 200, north: 10.2 }, grid)).toEqual({ west: -180, south: 9.5, east: 180, north: 11 });
    expect(requestBox({ west: -179.9, south: -80, east: 179.9, north: 80 }, gridFor(0, 0))).toBeNull();
    expect(requestBox({ west: -300, south: -85, east: 300, north: 85 }, gridFor(1, 0))).toBeNull();
  });

  it('ends at 180 where the cells do not divide the world evenly', () => {
    const coarse = gridFor(2, 0); // 12.65625° wide: 28 whole cells and a narrower last one
    const box = requestBox({ west: 150, south: 0, east: 170, north: 1 }, coarse);
    expect(box?.east).toBe(180);
    expect(box?.west).toBe(-180 + 25 * coarse.cellLon);
  });
});

describe('unionBounds', () => {
  it('spans all areas, and is null for none', () => {
    expect(unionBounds([])).toBeNull();
    expect(
      unionBounds([
        { west: 11, south: 48, east: 11.6, north: 48.2 },
        { west: -3, south: 40, east: -2, north: 41 },
      ]),
    ).toEqual({ west: -3, south: 40, east: 11.6, north: 48.2 });
    const single = { west: 11.5, south: 48.1, east: 11.5, north: 48.1 };
    expect(unionBounds([single])).toEqual(single);
  });
});

describe('areas in addresses', () => {
  it('round-trips exactly', () => {
    const area = { west: 11.576123456789, south: 48.137, east: 11.6000000000001, north: 48.2 };
    expect(parseArea(formatArea(area))).toEqual(area);
    expect(formatArea(WORLD)).toBe('-180,-90,180,90');
    // West of east: across the antimeridian.
    expect(parseArea('179,-18,-179,-16')).toEqual({ west: 179, south: -18, east: -179, north: -16 });
  });

  it('rejects anything that is not four coordinates in range', () => {
    for (const text of [null, '', '1,2,3', '1,2,3,4,5', 'a,2,3,4', '1,,3,4', '181,0,1,1', '0,-91,1,1', '0,5,1,4', '0,0,1,NaN']) {
      expect(parseArea(text)).toBeNull();
    }
  });
});

describe('views in addresses', () => {
  it('writes five decimals of a degree and two of the zoom', () => {
    expect(viewParams({ lat: 48.137154321, lng: 11.576124321, zoom: 12.3456 })).toEqual({ lat: '48.13715', lng: '11.57612', z: '12.35' });
    // A centre in a repeated world is the same place.
    expect(viewParams({ lat: 0, lng: 190, zoom: 3 }).lng).toBe('-170.00000');
  });

  it('reads them back, and nothing from an incomplete or impossible view', () => {
    expect(parseView(new URLSearchParams('lat=48.13715&lng=11.57612&z=12.35'))).toEqual({ lat: 48.13715, lng: 11.57612, zoom: 12.35 });
    for (const query of ['', 'lat=48&lng=11', 'lat=91&lng=11&z=3', 'lat=48&lng=181&z=3', 'lat=48&lng=11&z=-1', 'lat=x&lng=11&z=3', 'lat=&lng=11&z=3']) {
      expect(parseView(new URLSearchParams(query))).toBeNull();
    }
  });

  it('compares views as written', () => {
    expect(sameView({ lat: 48.137151, lng: 11.5, zoom: 12.001 }, { lat: 48.137149, lng: 11.5, zoom: 12 })).toBe(true);
    expect(sameView({ lat: 48.1372, lng: 11.5, zoom: 12 }, { lat: 48.1371, lng: 11.5, zoom: 12 })).toBe(false);
  });

  it('builds the map and viewer addresses', () => {
    expect(mapPath(null)).toBe('/map');
    expect(mapPath({ lat: 48.1, lng: 11.5, zoom: 15 })).toBe('/map?lat=48.10000&lng=11.50000&z=15.00');
    const place = { west: 11, south: 48, east: 12, north: 49 };
    expect(mapPath({ lat: 48.1, lng: 11.5, zoom: 15 }, place)).toBe('/map?lat=48.10000&lng=11.50000&z=15.00&place=11%2C48%2C12%2C49');
    expect(placeViewerPath('a', place)).toBe('/map/photos/a?area=11%2C48%2C12%2C49');
  });
});
