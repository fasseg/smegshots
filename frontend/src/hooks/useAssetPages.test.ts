import { QueryClient } from '@tanstack/react-query';
import { describe, expect, it } from 'vitest';
import { makeAsset } from '../test/fixtures';
import {
  applyHiddenChange,
  assetPagesKey,
  assetQueryKey,
  canIncludeHidden,
  isAssetListKey,
  removeFromTimelines,
  type PagesData,
} from './useAssetPages';

describe('assetPagesKey', () => {
  it('includes the kind filter after the rating and before the jumped-to day', () => {
    expect(assetPagesKey('assets', '2', 'video')).toEqual(['assets', '2', 'video']);
    expect(assetPagesKey({ album: 'al' }, 'all', 'photo')).toEqual(['album-assets', 'al', 'all', 'photo']);
    expect(assetPagesKey({ shared: 'u' }, 'unrated', 'video', '2026-05-01')).toEqual(['shared', 'u', 'unrated', 'video', { day: '2026-05-01' }]);
    expect(assetPagesKey('trash', 'all')).toEqual(['trash', 'all', 'all']);
  });

  it('ends with the "Show hidden" marker while hidden items are included, under the same source prefix', () => {
    expect(assetPagesKey('assets', 'all', 'all', null, true)).toEqual(['assets', 'all', 'all', 'with-hidden']);
    expect(assetPagesKey({ album: 'al' }, '1', 'video', null, true)).toEqual(['album-assets', 'al', '1', 'video', 'with-hidden']);
    expect(assetPagesKey('assets', 'all', 'all', '2026-05-01', true)).toEqual(['assets', 'all', 'all', { day: '2026-05-01' }, 'with-hidden']);
    expect(assetPagesKey('assets', 'all', 'all', null, true)).not.toEqual(assetPagesKey('assets', 'all', 'all'));
  });

  it('adds the origin filter as its own part, leaving keys without one unchanged', () => {
    expect(assetPagesKey('assets', 'all', 'all', null, false, 'all')).toEqual(['assets', 'all', 'all']);
    expect(assetPagesKey('assets', 'all', 'all', null, false, 'default')).toEqual(['assets', 'all', 'all', { origin: 'default' }]);
    expect(assetPagesKey('assets', '2', 'photo', '2026-05-01', true, 'lib-1')).toEqual([
      'assets',
      '2',
      'photo',
      { day: '2026-05-01' },
      { origin: 'lib-1' },
      'with-hidden',
    ]);
  });

  it('keeps distinct kinds apart under the same source prefix', () => {
    expect(assetPagesKey('assets', 'all', 'photo')).not.toEqual(assetPagesKey('assets', 'all', 'video'));
    for (const kind of ['all', 'photo', 'video'] as const) {
      expect(assetPagesKey('assets', '1', kind, null, true).slice(0, 1)).toEqual([...assetQueryKey('assets')]);
    }
  });
});

describe('a place on the map', () => {
  const area = { west: 11.5, south: 48.1, east: 11.6, north: 48.2 };
  const pages = (...ids: string[]): PagesData => ({
    pages: [{ items: ids.map((id) => makeAsset({ id })), nextCursor: null }],
    pageParams: [{ cursor: null }],
  });
  const ids = (data: PagesData | undefined) => data?.pages.flatMap((page) => page.items.map((asset) => asset.id));

  it('has its own list per area, with hidden items like the timeline', () => {
    expect(assetQueryKey({ place: area })).toEqual(['map-assets', '11.5,48.1,11.6,48.2']);
    expect(assetPagesKey({ place: area }, 'all', 'all', null, true)).toEqual(['map-assets', '11.5,48.1,11.6,48.2', 'all', 'all', 'with-hidden']);
    expect(canIncludeHidden({ place: area })).toBe(true);
    expect(isAssetListKey(assetPagesKey({ place: area }, 'all'))).toBe(true);
  });

  it('loses trashed items together with the timeline', () => {
    const queryClient = new QueryClient();
    const placeKey = assetPagesKey({ place: area }, 'all');
    const timelineKey = assetPagesKey('assets', 'all');
    const albumKey = assetPagesKey({ album: 'al' }, 'all');
    for (const key of [placeKey, timelineKey, albumKey]) queryClient.setQueryData(key, pages('a', 'b'));

    removeFromTimelines(queryClient, ['a']);

    expect(ids(queryClient.getQueryData(placeKey))).toEqual(['b']);
    expect(ids(queryClient.getQueryData(timelineKey))).toEqual(['b']);
    expect(ids(queryClient.getQueryData(albumKey))).toEqual(['a', 'b']);
  });

  it('drops newly hidden items unless hidden items are shown', () => {
    const queryClient = new QueryClient();
    const visibleKey = assetPagesKey({ place: area }, 'all');
    const allKey = assetPagesKey({ place: area }, 'all', 'all', null, true);
    queryClient.setQueryData(visibleKey, pages('a', 'b'));
    queryClient.setQueryData(allKey, pages('a', 'b'));

    applyHiddenChange(queryClient, [makeAsset({ id: 'a', hidden: true })]);

    expect(ids(queryClient.getQueryData(visibleKey))).toEqual(['b']);
    expect(queryClient.getQueryData<PagesData>(allKey)?.pages[0]?.items.map((asset) => asset.hidden)).toEqual([true, false]);
  });
});
