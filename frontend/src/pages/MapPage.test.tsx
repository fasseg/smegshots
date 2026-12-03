import { beforeEach, describe, expect, it, vi } from 'vitest';
import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useLocation } from 'react-router';
import { MapPage } from './MapPage';
import type { MapCluster } from '../api/types';
import type { MapView } from '../map/geo';
import type { MapCamera, MapStart } from '../map/maplibre';
import { jsonResponse, makeAsset, makeUser } from '../test/fixtures';
import { mockFetch, renderRoutes } from '../test/render';

interface FakeMap {
  container: HTMLElement;
  styleUrl: string;
  start: MapStart;
  view: MapCamera;
  jumps: MapView[];
  removed: boolean;
  /** Stands for the user panning or zooming. */
  move: (camera: MapCamera) => void;
}

// jsdom has no WebGL; the page talks to the map through this stand-in of the app's own map module.
const fake = vi.hoisted(() => ({ maps: [] as FakeMap[], failure: null as Error | null }));

vi.mock('../map/maplibre', () => ({
  DEFAULT_STYLE_URL: 'https://tiles.openfreemap.org/styles/dark',
  createMap: (container: HTMLElement, styleUrl: string, start: MapStart) => {
    if (fake.failure !== null) throw fake.failure;
    const listeners: (() => void)[] = [];
    const centre = 'view' in start ? start.view : { lat: (start.bounds.south + start.bounds.north) / 2, lng: (start.bounds.west + start.bounds.east) / 2, zoom: 5 };
    const map: FakeMap = {
      container,
      styleUrl,
      start,
      view: { ...centre, bounds: { west: centre.lng - 1, south: centre.lat - 1, east: centre.lng + 1, north: centre.lat + 1 } },
      jumps: [],
      removed: false,
      move: (camera) => {
        map.view = camera;
        listeners.forEach((listener) => listener());
      },
    };
    fake.maps.push(map);
    return {
      camera: () => map.view,
      onMoved: (listener: () => void) => listeners.push(listener),
      jumpTo: (view: MapView) => map.jumps.push(view),
      addMarker: (element: HTMLElement) => {
        container.append(element);
        return { remove: () => element.remove() };
      },
      remove: () => {
        map.removed = true;
      },
    };
  },
}));

const makeCluster = (overrides: Partial<MapCluster> = {}): MapCluster => ({
  count: 12,
  latitude: 48.14,
  longitude: 11.58,
  west: 11.5,
  south: 48.1,
  east: 11.6,
  north: 48.2,
  coverId: 'cover',
  coverVersion: 2,
  ...overrides,
});

const munich = makeCluster();
const madrid = makeCluster({ count: 1, latitude: 40.4, longitude: -3.7, west: -3.7, south: 40.4, east: -3.7, north: 40.4, coverId: 'solo', coverVersion: 0 });

function Viewer() {
  const location = useLocation();
  return <p data-testid="viewer">{`${location.pathname}${location.search}`}</p>;
}

const routes = [
  { path: '/start', element: <p>Start</p> },
  { path: '/map', element: <MapPage /> },
  { path: '/map/photos/:id', element: <Viewer /> },
];

/** Serves `clusters` for every view and records the cluster requests. */
function stubServer(clusters: MapCluster[], extra: Parameters<typeof mockFetch>[0] = {}): string[] {
  const asked: string[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/config': () => jsonResponse({ map: { styleUrl: null } }),
        '/api/v1/assets/map': (_, url) => {
          asked.push(url ?? '');
          return jsonResponse(clusters);
        },
        ...extra,
      }),
    ),
  );
  return asked;
}

const query = (url: string) => new URL(url, 'http://localhost').searchParams;
const marker = (name: string) => screen.findByRole('button', { name });

beforeEach(() => {
  fake.maps.length = 0;
  fake.failure = null;
});

describe('MapPage', () => {
  it('opens around everything with a location and shows one marker per cluster', async () => {
    const asked = stubServer([munich, madrid]);
    renderRoutes(routes, ['/map']);

    const many = await marker('12 items taken here');
    expect(within(many).getByText('12')).toBeInTheDocument();
    expect(many.querySelector('img')).toHaveAttribute('src', '/api/v1/assets/cover/thumbnail?v=2');
    const one = await marker('1 item taken here');
    expect(one.querySelector('.map-marker-count')).toBeNull();

    // First the whole world in coarse cells, then the visible part in the cells of its zoom.
    expect(Object.fromEntries(query(asked[0] ?? ''))).toEqual({ cellLon: '50.625', cellLat: '50.625' });
    expect(fake.maps).toHaveLength(1);
    expect(fake.maps[0]?.start).toEqual({ bounds: { west: -3.7, south: 40.4, east: 11.6, north: 48.2 } });
    expect(fake.maps[0]?.styleUrl).toBe('https://tiles.openfreemap.org/styles/dark');
    const visible = query(asked[asked.length - 1] ?? '');
    expect(visible.get('cellLon')).toBe('1.58203125');
    expect(Number(visible.get('west'))).toBeLessThan(fake.maps[0]?.view.bounds.west ?? 0);
    expect(Number(visible.get('north'))).toBeGreaterThan(fake.maps[0]?.view.bounds.north ?? 0);
    expect(visible.has('includeHidden')).toBe(false);
  });

  it('says so when nothing has a location', async () => {
    stubServer([]);
    renderRoutes(routes, ['/map']);

    expect(await screen.findByText('No photos with a location yet.')).toBeInTheDocument();
    expect(fake.maps).toHaveLength(0);
  });

  it('starts at the view named in the address without asking for the whole world', async () => {
    const asked = stubServer([munich]);
    renderRoutes(routes, ['/map?lat=48.13715&lng=11.57612&z=12.00']);

    await marker('12 items taken here');
    expect(fake.maps[0]?.start).toEqual({ view: { lat: 48.13715, lng: 11.57612, zoom: 12 } });
    expect(asked.every((url) => query(url).has('west'))).toBe(true);
    expect(fake.maps[0]?.jumps).toEqual([]);
  });

  it('writes the view to the address after every move, replacing the entry', async () => {
    stubServer([munich]);
    const router = renderRoutes(routes, ['/start', '/map']);
    await marker('12 items taken here');

    act(() => fake.maps[0]?.move({ lat: 52.52, lng: 13.405, zoom: 9.5, bounds: { west: 12.9, south: 52.3, east: 13.9, north: 52.7 } }));

    await waitFor(() => expect(router.state.location.search).toBe('?lat=52.52000&lng=13.40500&z=9.50'));
    expect(router.state.historyAction).toBe('REPLACE');
    // The map is where the address says; nothing to jump to.
    expect(fake.maps[0]?.jumps).toEqual([]);
    await act(() => router.navigate(-1));
    expect(await screen.findByText('Start')).toBeInTheDocument();
  });

  it('moves the map when the address names another view', async () => {
    stubServer([munich]);
    const router = renderRoutes(routes, ['/map?lat=48.13715&lng=11.57612&z=12.00']);
    await marker('12 items taken here');

    await act(() => router.navigate('/map?lat=40.40000&lng=-3.70000&z=15.00'));

    await waitFor(() => expect(fake.maps[0]?.jumps).toEqual([{ lat: 40.4, lng: -3.7, zoom: 15 }]));
    expect(fake.maps).toHaveLength(1);
  });

  it('opens the panel with the items of a marker that stands for several', async () => {
    const listed: string[] = [];
    stubServer([munich, madrid], {
      '/api/v1/assets/map/items': (_, url) => {
        listed.push(url ?? '');
        return jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg' })], nextCursor: null });
      },
    });
    const router = renderRoutes(routes, ['/map']);

    await userEvent.click(await marker('12 items taken here'));

    const panel = await screen.findByRole('complementary', { name: 'Taken here' });
    expect(await within(panel).findAllByTestId('asset-tile')).toHaveLength(2);
    expect(within(panel).getByText('2 items')).toBeInTheDocument();
    // A list to look at, not to select from.
    expect(within(panel).queryByRole('checkbox')).toBeNull();
    expect(within(panel).queryByRole('button', { name: /Select day/ })).toBeNull();
    expect(Object.fromEntries(query(listed[0] ?? ''))).toEqual({ limit: '200', west: '11.5', south: '48.1', east: '11.6', north: '48.2' });
    expect(new URLSearchParams(router.state.location.search).get('place')).toBe('11.5,48.1,11.6,48.2');

    await userEvent.click(within(panel).getByRole('button', { name: 'b.jpg' }));
    expect(await screen.findByTestId('viewer')).toHaveTextContent('/map/photos/b?area=11.5%2C48.1%2C11.6%2C48.2');
    expect(router.state.location.state).toEqual({ from: '/map' });

    // Back from the viewer: the same view with the panel open again.
    await act(() => router.navigate(-1));
    expect(await screen.findByRole('complementary', { name: 'Taken here' })).toBeInTheDocument();
    expect(fake.maps[fake.maps.length - 1]?.start).toHaveProperty('view');

    await userEvent.click(screen.getByRole('button', { name: 'Close' }));
    expect(screen.queryByRole('complementary', { name: 'Taken here' })).toBeNull();
    expect(new URLSearchParams(router.state.location.search).has('place')).toBe(false);
  });

  it('opens the viewer directly for a marker that stands for one item', async () => {
    stubServer([munich, madrid]);
    const router = renderRoutes(routes, ['/map']);

    await userEvent.click(await marker('1 item taken here'));

    expect(await screen.findByTestId('viewer')).toHaveTextContent('/map/photos/solo?area=-3.7%2C40.4%2C-3.7%2C40.4');
    expect(router.state.historyAction).toBe('PUSH');
  });

  it('opens the panel for a single item without a thumbnail', async () => {
    stubServer([makeCluster({ count: 1, coverId: null, coverVersion: null })], {
      '/api/v1/assets/map/items': () => jsonResponse({ items: [makeAsset({ id: 'v', fileName: 'v.mp4', hasThumbnail: false })], nextCursor: null }),
    });
    renderRoutes(routes, ['/map']);

    const lone = await marker('1 item taken here');
    expect(lone.querySelector('img')).toBeNull();
    await userEvent.click(lone);

    expect(await screen.findByRole('button', { name: 'v.mp4' })).toBeInTheDocument();
    expect(screen.queryByTestId('viewer')).toBeNull();
  });

  it('replaces a marker whose cluster changed and drops the ones that left the view', async () => {
    let clusters = [munich, madrid];
    stubServer([], { '/api/v1/assets/map': () => jsonResponse(clusters) });
    renderRoutes(routes, ['/map']);
    await marker('12 items taken here');

    clusters = [makeCluster({ count: 13 })];
    act(() => fake.maps[0]?.move({ lat: 48.1, lng: 11.5, zoom: 11, bounds: { west: 11.2, south: 48, east: 11.8, north: 48.3 } }));

    expect(await marker('13 items taken here')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '12 items taken here' })).toBeNull();
    expect(screen.queryByRole('button', { name: '1 item taken here' })).toBeNull();
  });

  it('includes hidden items while "Show hidden" is on', async () => {
    localStorage.setItem('smegshots.showHidden.user-1', 'true');
    const listed: string[] = [];
    const asked = stubServer([munich], {
      '/api/v1/assets/map/items': (_, url) => {
        listed.push(url ?? '');
        return jsonResponse({ items: [makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true })], nextCursor: null });
      },
    });
    renderRoutes(routes, ['/map']);

    await userEvent.click(await marker('12 items taken here'));
    await screen.findByRole('button', { name: 'h.jpg' });

    expect(asked.length).toBeGreaterThan(1);
    expect(asked.every((url) => query(url).get('includeHidden') === 'true')).toBe(true);
    expect(query(listed[0] ?? '').get('includeHidden')).toBe('true');
  });

  it('uses the map style the server names', async () => {
    stubServer([munich], { '/api/v1/config': () => jsonResponse({ map: { styleUrl: 'https://maps.example/style.json' } }) });
    renderRoutes(routes, ['/map']);

    await marker('12 items taken here');
    expect(fake.maps[0]?.styleUrl).toBe('https://maps.example/style.json');
  });

  it('falls back to the built-in style when the server settings cannot be read', async () => {
    stubServer([munich], { '/api/v1/config': () => jsonResponse({ error: 'NOT_FOUND', message: 'No such thing' }, 404) });
    renderRoutes(routes, ['/map']);

    await marker('12 items taken here');
    expect(fake.maps[0]?.styleUrl).toBe('https://tiles.openfreemap.org/styles/dark');
  });

  it('explains when the browser cannot draw the map', async () => {
    fake.failure = new Error('The map needs WebGL, which this browser does not provide or has switched off.');
    stubServer([munich]);
    renderRoutes(routes, ['/map']);

    expect(await screen.findByRole('alert')).toHaveTextContent('The map needs WebGL');
  });

  it('leaves the address of the next page alone when the removed map still reports a move', async () => {
    stubServer([munich, madrid]);
    const router = renderRoutes(routes, ['/map']);
    await userEvent.click(await marker('1 item taken here'));
    await screen.findByTestId('viewer');

    // The browser reports the removed container as resized, which the map library turns into a move.
    act(() => fake.maps[0]?.move({ lat: 1, lng: 2, zoom: 3, bounds: { west: 1, south: 0, east: 3, north: 2 } }));

    expect(router.state.location.pathname).toBe('/map/photos/solo');
    expect(screen.getByTestId('viewer')).toBeInTheDocument();
  });

  it('removes the map when the page is left', async () => {
    stubServer([munich]);
    const router = renderRoutes(routes, ['/start', '/map']);
    await marker('12 items taken here');

    await act(() => router.navigate('/start'));

    expect(fake.maps.every((map) => map.removed)).toBe(true);
  });
});
