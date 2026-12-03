import { describe, expect, it, vi } from 'vitest';
import { api, assetUrl } from './endpoints';
import { jsonResponse, makeAsset } from '../test/fixtures';
import { mockFetch } from '../test/render';

describe('assetUrl', () => {
  it('appends the content version to derivatives and the edited image', () => {
    expect(assetUrl.thumbnail('a', 0)).toBe('/api/v1/assets/a/thumbnail?v=0');
    expect(assetUrl.thumbnail('a', 3)).toBe('/api/v1/assets/a/thumbnail?v=3');
    expect(assetUrl.preview('a', 3)).toBe('/api/v1/assets/a/preview?v=3');
    expect(assetUrl.editedImage('a', 3)).toBe('/api/v1/assets/a/edit/image?v=3');
  });

  it('leaves URLs without a known version unversioned and the original never versioned', () => {
    expect(assetUrl.thumbnail('a')).toBe('/api/v1/assets/a/thumbnail');
    expect(assetUrl.preview('a')).toBe('/api/v1/assets/a/preview');
    expect(assetUrl.original('a')).toBe('/api/v1/assets/a/original');
  });
});

describe('api.revertEdit', () => {
  it('sends DELETE /assets/{id}/edit and returns the updated asset', async () => {
    const reverted = makeAsset({ id: 'a', edited: false, contentVersion: 2 });
    const methods: string[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/assets/a/edit': (init) => {
            methods.push(init?.method ?? 'GET');
            return jsonResponse(reverted);
          },
        }),
      ),
    );

    await expect(api.revertEdit('a')).resolves.toEqual(reverted);
    expect(methods).toEqual(['DELETE']);
  });
});

describe('kind filter param', () => {
  function stubUrls(): () => string[] {
    const fetchMock = vi.fn(async () => jsonResponse({ items: [], nextCursor: null }));
    vi.stubGlobal('fetch', fetchMock);
    return () => fetchMock.mock.calls.map((call: unknown[]) => String(call[0]));
  }

  it('adds kind= to every filtered list and days endpoint, after rating and position', async () => {
    const urls = stubUrls();
    await api.assets({ cursor: 'c1' }, 'visible', '2', 'video');
    await api.assets({ day: '2026-05-01' }, 'all', 'all', 'photo');
    await api.assetDays('visible', 'unrated', 'video');
    await api.albumAssets('al', null, '3', 'photo');
    await api.sharedAssets('u', { newerThan: 'n1' }, 'all', 'video');
    await api.sharedAssetDays('u', '1', 'photo');
    expect(urls()).toEqual([
      '/api/v1/assets?limit=200&cursor=c1&rating=2&kind=video',
      '/api/v1/assets?limit=200&day=2026-05-01&includeHidden=true&kind=photo',
      '/api/v1/assets/days?rating=unrated&kind=video',
      '/api/v1/albums/al/assets?limit=200&rating=3&kind=photo',
      '/api/v1/shared/u/assets?limit=200&newerThan=n1&kind=video',
      '/api/v1/shared/u/assets/days?rating=1&kind=photo',
    ]);
  });

  it('adds origin= to the own timeline and its days only', async () => {
    const urls = stubUrls();
    await api.assets({ cursor: null }, 'visible', 'all', 'all', 'default');
    await api.assets({ day: '2026-05-01' }, 'all', '2', 'photo', 'lib-1');
    await api.assetDays('visible', 'all', 'video', 'lib-1');
    await api.assets({ cursor: null }, 'visible', 'all', 'all', 'all');
    await api.sharedAssetDays('u', '1', 'photo');
    await api.myLibraries();
    expect(urls()).toEqual([
      '/api/v1/assets?limit=200&origin=default',
      '/api/v1/assets?limit=200&day=2026-05-01&includeHidden=true&rating=2&kind=photo&origin=lib-1',
      '/api/v1/assets/days?kind=video&origin=lib-1',
      '/api/v1/assets?limit=200',
      '/api/v1/shared/u/assets/days?rating=1&kind=photo',
      '/api/v1/me/libraries',
    ]);
  });

  it('omits kind for "all"', async () => {
    const urls = stubUrls();
    await api.assets({ cursor: null });
    await api.assetDays('visible', 'all', 'all');
    await api.albumAssets('al', null, 'all', 'all');
    await api.sharedAssetDays('u');
    expect(urls()).toEqual(['/api/v1/assets?limit=200', '/api/v1/assets/days', '/api/v1/albums/al/assets?limit=200', '/api/v1/shared/u/assets/days']);
  });
});

describe('"Show hidden" requests', () => {
  function stub() {
    const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse([]));
    vi.stubGlobal('fetch', fetchMock);
    return fetchMock;
  }

  it('passes includeHidden=true to timeline, days, album lists, details, members, memberships and the trash, never hidden=true', async () => {
    const fetchMock = stub();
    await api.assets({ cursor: null }, 'all');
    await api.assetDays('all');
    await api.listAlbums(true);
    await api.listAlbums();
    await api.getAlbum('al', true);
    await api.albumAssets('al', 'c1', '2', 'all', 'all');
    await api.albumsOfAsset('a', true);
    await api.albumsOfAsset('a');
    await api.trash(null, 'all');
    await api.trash(null);
    expect(fetchMock.mock.calls.map(([url]) => String(url))).toEqual([
      '/api/v1/assets?limit=200&includeHidden=true',
      '/api/v1/assets/days?includeHidden=true',
      '/api/v1/albums?includeHidden=true',
      '/api/v1/albums',
      '/api/v1/albums/al?includeHidden=true',
      '/api/v1/albums/al/assets?limit=200&cursor=c1&includeHidden=true&rating=2',
      '/api/v1/assets/a/albums?includeHidden=true',
      '/api/v1/assets/a/albums',
      '/api/v1/trash?limit=200&includeHidden=true',
      '/api/v1/trash?limit=200',
    ]);
  });

  it('creates a hidden album in one POST', async () => {
    const fetchMock = stub();
    await api.createAlbum({ name: 'Vault', hidden: true });
    expect(fetchMock).toHaveBeenCalledWith('/api/v1/albums', expect.objectContaining({ method: 'POST', body: JSON.stringify({ name: 'Vault', hidden: true }) }));
  });

  it('never sends X-Show-Hidden', async () => {
    const fetchMock = stub();
    await api.me();
    await api.assets({ cursor: null }, 'all');
    await api.listAlbums(true);
    expect(fetchMock.mock.calls.every(([, init]) => !('X-Show-Hidden' in (init?.headers as Record<string, string>)))).toBe(true);
  });
});

describe('map endpoints', () => {
  function recordRequests(): string[] {
    const urls: string[] = [];
    const record = (_: RequestInit | undefined, url?: string) => {
      urls.push(url ?? '');
      return jsonResponse([]);
    };
    vi.stubGlobal('fetch', vi.fn(mockFetch({ '/api/v1/assets/map': record, '/api/v1/assets/map/items': record })));
    return urls;
  }

  it('asks for clusters with the grid, the box only when there is one, and hidden items only on request', async () => {
    const urls = recordRequests();
    const grid = { cellLon: 1.58203125, cellLat: 0.791015625 };

    await api.mapClusters(grid, null);
    await api.mapClusters(grid, { west: 179, south: -18.5, east: -177, north: -15 }, 'all');

    expect(urls[0]).toBe('/api/v1/assets/map?cellLon=1.58203125&cellLat=0.791015625');
    expect(urls[1]).toBe('/api/v1/assets/map?cellLon=1.58203125&cellLat=0.791015625&west=179&south=-18.5&east=-177&north=-15&includeHidden=true');
  });

  it('lists the items of an area page by page', async () => {
    const urls = recordRequests();
    const area = { west: 11.5, south: 48.1, east: 11.6, north: 48.2 };

    await api.mapAssets(area, null);
    await api.mapAssets(area, 'c1', 'all');

    expect(urls[0]).toBe('/api/v1/assets/map/items?limit=200&west=11.5&south=48.1&east=11.6&north=48.2');
    expect(urls[1]).toBe('/api/v1/assets/map/items?limit=200&west=11.5&south=48.1&east=11.6&north=48.2&cursor=c1&includeHidden=true');
  });
});
