import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { TimelinePage } from './TimelinePage';
import { ViewerPage } from './ViewerPage';
import { ShowHiddenToggle } from '../components/ShowHiddenToggle';
import type { Asset, DayCount, IdsRequest, Page, RatingRequest } from '../api/types';
import { jsonResponse, makeAsset, makeSharedAsset, makeUser } from '../test/fixtures';
import { mockFetch, renderPage, renderRoutes } from '../test/render';
import { stubWindowScroll } from '../test/scroll';
import { resetResume, type TimelinePosition } from '../util/timelinePosition';

describe('TimelinePage', () => {
  it('renders day groups, video badges and placeholders from the assets feed', async () => {
    const assets = [
      makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' }),
      makeAsset({ id: 'b', fileName: 'b.mp4', mediaKind: 'VIDEO', durationMs: 65_000, takenAtLocal: '2026-05-02T09:00:00' }),
      makeAsset({ id: 'c', fileName: 'c.heic', hasThumbnail: false, takenAtLocal: '2026-05-01T20:00:00' }),
    ];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
        }),
      ),
    );

    renderPage(<TimelinePage />);

    const saturday = await screen.findByRole('region', { name: 'Saturday, 2 May 2026' });
    const friday = screen.getByRole('region', { name: 'Friday, 1 May 2026' });
    expect(within(saturday).getAllByTestId('asset-tile')).toHaveLength(2);
    expect(within(friday).getAllByTestId('asset-tile')).toHaveLength(1);

    expect(within(saturday).getByLabelText('Video')).toHaveTextContent('1:05');
    expect(within(friday).getByText('PHOTO')).toBeInTheDocument();
    expect(within(saturday).getByRole('button', { name: 'a.jpg' }).querySelector('img')).toHaveAttribute('src', '/api/v1/assets/a/thumbnail?v=0');
    expect(screen.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument();
  });

  it('hides the selection in one click, removes the tiles and offers Undo', async () => {
    const assets = [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg' }), makeAsset({ id: 'c', fileName: 'c.jpg' })];
    const hidden: string[][] = [];
    const unhidden: string[][] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
          '/api/v1/assets/hide': (init) => {
            const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
            hidden.push(ids);
            return jsonResponse(assets.filter((a) => ids.includes(a.id)).map((a) => ({ ...a, hidden: true })));
          },
          '/api/v1/assets/unhide': (init) => {
            const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
            unhidden.push(ids);
            return jsonResponse(assets.filter((a) => ids.includes(a.id)));
          },
        }),
      ),
    );

    renderPage(<TimelinePage />);
    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(3);

    await userEvent.click(screen.getByLabelText('Select a.jpg'));
    await userEvent.click(screen.getByLabelText('Select c.jpg'));
    await userEvent.click(screen.getByRole('button', { name: 'Hide' }));

    await waitFor(() => expect(hidden).toEqual([['a', 'c']]));
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
    expect(screen.getByRole('button', { name: 'b.jpg' })).toBeInTheDocument();
    expect(screen.queryByText('2 selected')).not.toBeInTheDocument();
    expect(screen.getByText('2 items hidden')).toBeInTheDocument();
    // Nothing follows the last hidden photo, so the nearest one before it is shown.
    await waitFor(() => expect(document.querySelector('.tile-highlight')).toHaveAttribute('data-asset-id', 'b'));

    await userEvent.click(screen.getByRole('button', { name: 'Undo' }));
    await waitFor(() => expect(unhidden).toEqual([['a', 'c']]));
    expect(await screen.findByText('2 items visible again')).toBeInTheDocument();
  });

  it('after hiding, brings the first photo after the last hidden one into view and highlights it', async () => {
    const assets = ['a', 'b', 'c', 'd', 'e'].map((id) => makeAsset({ id, fileName: `${id}.jpg` }));
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
          '/api/v1/assets/hide': (init) => {
            const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
            return jsonResponse(assets.filter((x) => ids.includes(x.id)).map((x) => ({ ...x, hidden: true })));
          },
        }),
      ),
    );
    const scroll = stubWindowScroll(5000);
    // Every tile sits below the fold, so revealing one has to scroll.
    vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(() => ({ top: 2000, bottom: 2200, left: 0, right: 200, width: 200, height: 200, x: 0, y: 2000, toJSON: () => ({}) }));
    try {
      renderPage(<TimelinePage />);
      await screen.findAllByTestId('asset-tile');

      await userEvent.click(screen.getByLabelText('Select b.jpg'));
      await userEvent.click(screen.getByLabelText('Select c.jpg'));
      await userEvent.click(screen.getByRole('button', { name: 'Hide' }));

      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(3));
      await waitFor(() => expect(document.querySelector('.tile-highlight')).toHaveAttribute('data-asset-id', 'd'));
      expect(scroll.scrollIntoView).toHaveBeenCalledExactlyOnceWith({ block: 'center' });
      expect(scroll.scrollIntoView.mock.contexts[0]).toBe(screen.getByRole('button', { name: 'd.jpg' }).closest('[data-asset-id]'));
    } finally {
      scroll.restore();
    }
  });

  it("mixes partners' shared items in read-only: badged, never selected or trashed", async () => {
    const assets = [
      makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' }),
      makeSharedAsset({ id: 's', fileName: 's.jpg', takenAtLocal: '2026-05-02T09:00:00' }),
      makeAsset({ id: 'b', fileName: 'b.jpg', takenAtLocal: '2026-05-02T08:00:00' }),
    ];
    const trashed: string[][] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
          '/api/v1/assets/trash': (init) => {
            const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
            trashed.push(ids);
            return jsonResponse(assets.filter((x) => ids.includes(x.id)).map((x) => ({ ...x, status: 'TRASHED' })));
          },
        }),
      ),
    );

    renderPage(<TimelinePage />);
    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(3);
    expect(within(screen.getByRole('button', { name: 's.jpg' })).getByLabelText('Shared by Bob')).toBeInTheDocument();
    expect(screen.queryByLabelText('Select s.jpg')).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Select day' }));
    expect(screen.getByText('2 selected')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Move to trash' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Move to trash?' })).getByRole('button', { name: 'Move to trash' }));
    await waitFor(() => expect(trashed).toEqual([['a', 'b']]));
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
    expect(screen.getByRole('button', { name: 's.jpg' })).toBeInTheDocument();
  });

  it('moves read-only library items to the trash too and says that they stay there', async () => {
    const assets = [
      makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' }),
      makeAsset({ id: 'x', fileName: 'x.jpg', takenAtLocal: '2026-05-02T09:00:00', source: 'EXTERNAL', libraryId: 'lib-1', deletable: false }),
    ];
    const trashed: string[][] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
          '/api/v1/assets/trash': (init) => {
            const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
            trashed.push(ids);
            return jsonResponse(assets.filter((x) => ids.includes(x.id)).map((x) => ({ ...x, status: 'TRASHED' })));
          },
        }),
      ),
    );

    renderPage(<TimelinePage />);
    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
    // Outside the trash a library item has no warning sign.
    expect(screen.queryByRole('img', { name: /cannot be deleted/ })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Select day' }));
    await userEvent.click(screen.getByRole('button', { name: 'Move to trash' }));
    const dialog = screen.getByRole('dialog', { name: 'Move to trash?' });
    expect(dialog).toHaveTextContent('2 items will be moved to the trash. 1 read-only library item will stay there until restored');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Move to trash' }));

    await waitFor(() => expect(trashed).toEqual([['a', 'x']]));
    expect(await screen.findByText('Moved 2 items to trash')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryAllByTestId('asset-tile')).toHaveLength(0));
  });

  it('shows an error state when the feed fails', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ error: 'INTERNAL', message: 'database down' }, 500),
        }),
      ),
    );

    renderPage(<TimelinePage />);
    expect(await screen.findByRole('alert')).toHaveTextContent('database down');
    expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument();
  });

  describe('Show hidden toggle', () => {
    const visible = makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' });
    const secret = makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true, takenAtLocal: '2026-05-02T09:00:00' });
    const feed = (url = '') => jsonResponse({ items: url.includes('includeHidden=true') ? [visible, secret] : [visible], nextCursor: null });

    /** Stubs fetch and returns the requested /assets URLs. */
    function stubFetch(handlers: Parameters<typeof mockFetch>[0]): () => string[] {
      const fetchMock = vi.fn(mockFetch(handlers));
      vi.stubGlobal('fetch', fetchMock);
      return () => fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/assets?'));
    }

    it('keeps hidden items in the feed and flips their badge when hiding or unhiding with the toggle on', async () => {
      localStorage.setItem('smegshots.showHidden.user-1', 'true');
      const calls: { path: string; ids: string[] }[] = [];
      const flip = (path: string, hidden: boolean) => (init?: RequestInit) => {
        const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
        calls.push({ path, ids });
        return jsonResponse([visible, secret].filter((a) => ids.includes(a.id)).map((a) => ({ ...a, hidden })));
      };
      stubFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/assets': (_, url) => feed(url),
        '/api/v1/assets/hide': flip('hide', true),
        '/api/v1/assets/unhide': flip('unhide', false),
      });

      renderPage(<TimelinePage />);
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
      expect(screen.getAllByLabelText('Hidden')).toHaveLength(1);

      await userEvent.click(screen.getByLabelText('Select a.jpg'));
      expect(screen.queryByRole('button', { name: 'Unhide' })).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole('button', { name: 'Hide' }));
      await waitFor(() => expect(calls).toEqual([{ path: 'hide', ids: ['a'] }]));
      await waitFor(() => expect(screen.getAllByLabelText('Hidden')).toHaveLength(2));
      expect(screen.getAllByTestId('asset-tile')).toHaveLength(2);
      expect(screen.getByText('1 item hidden')).toBeInTheDocument();
      // The tiles stay with "Show hidden" on; the photo after the hidden one is still highlighted.
      await waitFor(() => expect(document.querySelector('.tile-highlight')).toHaveAttribute('data-asset-id', 'h'));

      await userEvent.click(screen.getByLabelText('Select h.jpg'));
      expect(screen.queryByRole('button', { name: 'Hide' })).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole('button', { name: 'Unhide' }));
      await waitFor(() => expect(calls.at(-1)).toEqual({ path: 'unhide', ids: ['h'] }));
      await waitFor(() => expect(screen.getAllByLabelText('Hidden')).toHaveLength(1));
      expect(screen.getAllByTestId('asset-tile')).toHaveLength(2);
      expect(screen.getByRole('button', { name: 'a.jpg' })).toContainElement(screen.getByLabelText('Hidden'));
    });
  });

  describe('rating', () => {
    it('rates the selection from the "Rate" menu and badges the tiles', async () => {
      const assets = [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg', rating: 1 }), makeAsset({ id: 'c', fileName: 'c.jpg' })];
      const bodies: RatingRequest[] = [];
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
            '/api/v1/assets/rating': (init) => {
              const body = JSON.parse(String(init?.body)) as RatingRequest;
              bodies.push(body);
              return jsonResponse(assets.filter((a) => body.ids.includes(a.id)).map((a) => ({ ...a, rating: body.rating })));
            },
          }),
        ),
      );

      renderPage(<TimelinePage />);
      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(3);
      expect(screen.getAllByRole('img', { name: /^Rated/ })).toHaveLength(1);
      expect(screen.getByRole('button', { name: 'b.jpg' })).toContainElement(screen.getByRole('img', { name: 'Rated 1 star' }));

      await userEvent.click(screen.getByLabelText('Select a.jpg'));
      await userEvent.click(screen.getByLabelText('Select c.jpg'));
      await userEvent.click(screen.getByRole('button', { name: '★ Rate' }));
      const menu = screen.getByRole('menu', { name: 'Rate' });
      expect(within(menu).getAllByRole('menuitem').map((item) => item.textContent)).toEqual(['★', '★★', '★★★', '★★★★', '★★★★★', 'Clear']);
      await userEvent.click(within(menu).getByRole('menuitem', { name: '2 stars' }));

      await waitFor(() => expect(bodies).toEqual([{ ids: ['a', 'c'], rating: 2 }]));
      await waitFor(() => expect(screen.getAllByRole('img', { name: 'Rated 2 stars' })).toHaveLength(2));
      expect(screen.getByText('Rated 2 items ★★')).toBeInTheDocument();
      expect(screen.queryByText('2 selected')).not.toBeInTheDocument();
      expect(screen.queryByRole('menu', { name: 'Rate' })).not.toBeInTheDocument();
    });
  });

  describe('rating filter', () => {
    const rated = makeAsset({ id: 'r', fileName: 'r.jpg', rating: 3 });
    const plain = makeAsset({ id: 'p', fileName: 'p.jpg' });

    /** Serves the feed honouring `rating`; returns the requested /assets URLs. */
    function stubFeed(): () => string[] {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': (_, url = '') => {
            const rating = new URL(url, 'http://x').searchParams.get('rating');
            const items = [rated, plain].filter((a) => (rating === null ? true : rating === 'unrated' ? a.rating === 0 : a.rating >= Number(rating)));
            return jsonResponse({ items: rating === '1' ? [] : items, nextCursor: null });
          },
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      return () => fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/assets?'));
    }

    it('adds rating= to the request and remembers the choice for the tab', async () => {
      const feedUrls = stubFeed();
      const { unmount } = renderPage(<TimelinePage />);
      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
      expect(feedUrls()[0]).not.toContain('rating=');
      const filter = screen.getByRole('group', { name: 'Rating filter' });
      expect(within(filter).getAllByRole('button').map((b) => b.textContent)).toEqual(['All', '1★+', '2★+', '3★+', '4★+', '5★', 'Unrated']);
      expect(within(filter).getByRole('button', { name: 'All' })).toHaveAttribute('aria-pressed', 'true');

      await userEvent.click(within(filter).getByRole('button', { name: '3 stars or more' }));
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
      expect(feedUrls().at(-1)).toContain('rating=3');
      expect(within(filter).getByRole('button', { name: '3 stars or more' })).toHaveAttribute('aria-pressed', 'true');
      expect(sessionStorage.getItem('smegshots.ratingFilter.timeline')).toBe('3');

      await userEvent.click(within(filter).getByRole('button', { name: 'Unrated' }));
      await waitFor(() => expect(feedUrls().at(-1)).toContain('rating=unrated'));
      expect(await screen.findByRole('button', { name: 'p.jpg' })).toBeInTheDocument();

      unmount();
      const before = feedUrls().length;
      renderPage(<TimelinePage />);
      expect(await screen.findByRole('button', { name: 'p.jpg' })).toBeInTheDocument();
      expect(feedUrls()[before]).toContain('rating=unrated');
      expect(screen.getByRole('button', { name: 'Unrated' })).toHaveAttribute('aria-pressed', 'true');
    });

    it('combines the filter with "Show hidden"', async () => {
      localStorage.setItem('smegshots.showHidden.user-1', 'true');
      sessionStorage.setItem('smegshots.ratingFilter.timeline', '2');
      const feedUrls = stubFeed();
      renderPage(<TimelinePage />);
      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(1);
      expect(feedUrls()[0]).toContain('includeHidden=true');
      expect(feedUrls()[0]).toContain('rating=2');
    });

    it('names the active filter in the empty state and offers "Show all"', async () => {
      sessionStorage.setItem('smegshots.ratingFilter.timeline', '1');
      const feedUrls = stubFeed();
      renderPage(<TimelinePage />);

      expect(await screen.findByText('No photos rated ★ or more.')).toBeInTheDocument();
      expect(screen.queryByText(/No photos yet/)).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole('button', { name: 'Show all' }));
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
      expect(feedUrls().at(-1)).not.toContain('rating=');
      expect(sessionStorage.getItem('smegshots.ratingFilter.timeline')).toBe('all');
    });
  });
  describe('kind filter', () => {
    const photo = makeAsset({ id: 'p', fileName: 'p.jpg' });
    const video = makeAsset({ id: 'v', fileName: 'v.mp4', mediaKind: 'VIDEO', mimeType: 'video/mp4', durationMs: 5000 });

    /** Serves [assets] honouring `kind` (anything with `rating` is empty); returns all requested URLs. */
    function stubFeed(assets: Asset[] = [photo, video]): () => string[] {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': (_, url = '') => {
            const params = new URL(url, 'http://x').searchParams;
            const kind = params.get('kind');
            const items = params.has('rating') ? [] : assets.filter((a) => kind === null || a.mediaKind === kind.toUpperCase());
            return jsonResponse({ items, nextCursor: null });
          },
          '/api/v1/assets/days': () => jsonResponse([]),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      return () => fetchMock.mock.calls.map(([input]) => String(input));
    }
    const feed = (urls: string[]) => urls.filter((url) => url.startsWith('/api/v1/assets?'));
    const kindGroup = () => screen.getByRole('group', { name: 'Media type filter' });

    it('adds kind= to the request and remembers the choice for the tab', async () => {
      const urls = stubFeed();
      const { unmount } = renderPage(<TimelinePage />);
      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
      expect(feed(urls())[0]).not.toContain('kind=');
      expect(within(kindGroup()).getByRole('button', { name: 'All' })).toHaveAttribute('aria-pressed', 'true');

      await userEvent.click(within(kindGroup()).getByRole('button', { name: 'Videos' }));
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
      expect(screen.getByRole('button', { name: 'v.mp4' })).toBeInTheDocument();
      expect(feed(urls()).at(-1)).toContain('kind=video');
      expect(sessionStorage.getItem('smegshots.kindFilter.timeline')).toBe('video');

      unmount();
      const before = feed(urls()).length;
      renderPage(<TimelinePage />);
      expect(await screen.findByRole('button', { name: 'v.mp4' })).toBeInTheDocument();
      expect(feed(urls())[before]).toContain('kind=video');
      expect(within(kindGroup()).getByRole('button', { name: 'Videos' })).toHaveAttribute('aria-pressed', 'true');
    });

    it('combines with "Show hidden" and the rating filter and passes both to jump-to-date days', async () => {
      localStorage.setItem('smegshots.showHidden.user-1', 'true');
      sessionStorage.setItem('smegshots.kindFilter.timeline', 'photo');
      sessionStorage.setItem('smegshots.ratingFilter.timeline', '2');
      const urls = stubFeed();
      renderPage(<TimelinePage />);
      expect(await screen.findByText('No photos rated ★★ or more.')).toBeInTheDocument();
      expect(feed(urls())[0]).toBe('/api/v1/assets?limit=200&includeHidden=true&rating=2&kind=photo');

      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      await waitFor(() => expect(urls()).toContain('/api/v1/assets/days?includeHidden=true&rating=2&kind=photo'));
    });

    it('names the kind in the empty state and "Show all" drops both filters', async () => {
      sessionStorage.setItem('smegshots.kindFilter.timeline', 'video');
      const urls = stubFeed([photo]);
      renderPage(<TimelinePage />);

      expect(await screen.findByText('No videos.')).toBeInTheDocument();
      expect(screen.queryByText(/No photos yet/)).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole('button', { name: 'Show all' }));
      expect(await screen.findByRole('button', { name: 'p.jpg' })).toBeInTheDocument();
      expect(feed(urls()).at(-1)).toBe('/api/v1/assets?limit=200');
      expect(sessionStorage.getItem('smegshots.kindFilter.timeline')).toBe('all');
      expect(sessionStorage.getItem('smegshots.ratingFilter.timeline')).toBe('all');
    });
  });

  describe('origin filter', () => {
    const LIB = '11111111-2222-3333-4444-555555555555';
    const upload = makeAsset({ id: 'u', fileName: 'u.jpg' });
    const external = makeAsset({ id: 'x', fileName: 'x.jpg', source: 'EXTERNAL', libraryId: LIB, deletable: false });

    /** Serves the feed honouring `origin` and the caller's libraries; returns the requested URLs. */
    function stubFeed(libraries: unknown = [{ id: LIB, name: 'Archive', fileCount: 1 }]) {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/me/libraries': () => jsonResponse(libraries),
          '/api/v1/assets/days': () => jsonResponse([]),
          '/api/v1/assets': (_, url = '') => {
            const origin = new URL(url, 'http://x').searchParams.get('origin');
            const items = origin === null ? [upload, external] : origin === 'default' ? [upload] : origin === LIB ? [external] : [];
            return jsonResponse({ items, nextCursor: null });
          },
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      const urls = () => fetchMock.mock.calls.map(([input]) => String(input));
      return { urls, feedUrls: () => urls().filter((url) => url.startsWith('/api/v1/assets?')) };
    }

    it('offers the libraries by name, adds origin= to the feed and the days and remembers the choice for the tab', async () => {
      const { urls, feedUrls } = stubFeed();
      const { unmount } = renderPage(<TimelinePage />);
      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
      expect(feedUrls()[0]).toBe('/api/v1/assets?limit=200');
      const select = await screen.findByRole('combobox', { name: 'Origin' });
      expect(within(select).getAllByRole('option').map((o) => o.textContent)).toEqual(['All origins', 'Default', 'Archive']);

      await userEvent.selectOptions(select, 'Archive');
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
      expect(screen.getByRole('button', { name: 'x.jpg' })).toBeInTheDocument();
      expect(feedUrls().at(-1)).toBe(`/api/v1/assets?limit=200&origin=${LIB}`);
      expect(sessionStorage.getItem('smegshots.originFilter.timeline')).toBe(LIB);

      await userEvent.selectOptions(select, 'Default');
      expect(await screen.findByRole('button', { name: 'u.jpg' })).toBeInTheDocument();
      expect(feedUrls().at(-1)).toBe('/api/v1/assets?limit=200&origin=default');
      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      await waitFor(() => expect(urls()).toContain('/api/v1/assets/days?origin=default'));

      unmount();
      const before = feedUrls().length;
      renderPage(<TimelinePage />);
      expect(await screen.findByRole('button', { name: 'u.jpg' })).toBeInTheDocument();
      expect(feedUrls()[before]).toContain('origin=default');
      expect(await screen.findByRole('combobox', { name: 'Origin' })).toHaveValue('default');
    });

    it('shows no filter without libraries and drops a stored choice', async () => {
      sessionStorage.setItem('smegshots.originFilter.timeline', 'default');
      const { feedUrls } = stubFeed([]);
      renderPage(<TimelinePage />);
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
      expect(screen.queryByRole('combobox', { name: 'Origin' })).not.toBeInTheDocument();
      expect(feedUrls().at(-1)).toBe('/api/v1/assets?limit=200');
      expect(sessionStorage.getItem('smegshots.originFilter.timeline')).toBe('all');
    });

    it('falls back to all origins when the stored library is gone', async () => {
      sessionStorage.setItem('smegshots.originFilter.timeline', '99999999-2222-3333-4444-555555555555');
      const { feedUrls } = stubFeed();
      renderPage(<TimelinePage />);
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
      expect(feedUrls().at(-1)).toBe('/api/v1/assets?limit=200');
      expect(screen.getByRole('combobox', { name: 'Origin' })).toHaveValue('all');
      expect(sessionStorage.getItem('smegshots.originFilter.timeline')).toBe('all');
    });

    it('names the origin in the empty state and "Show all" drops it', async () => {
      sessionStorage.setItem('smegshots.originFilter.timeline', LIB);
      sessionStorage.setItem('smegshots.kindFilter.timeline', 'video');
      const { feedUrls } = stubFeed();
      vi.mocked(fetch).mockImplementation(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/me/libraries': () => jsonResponse([{ id: LIB, name: 'Archive', fileCount: 0 }]),
          '/api/v1/assets': (_, url = '') => jsonResponse({ items: url.includes('origin=') ? [] : [upload], nextCursor: null }),
        }),
      );
      renderPage(<TimelinePage />);
      expect(await screen.findByText('No videos in Archive.')).toBeInTheDocument();

      await userEvent.click(screen.getByRole('button', { name: 'Show all' }));
      expect(await screen.findByRole('button', { name: 'u.jpg' })).toBeInTheDocument();
      expect(feedUrls().at(-1)).toBe('/api/v1/assets?limit=200');
      expect(sessionStorage.getItem('smegshots.originFilter.timeline')).toBe('all');
    });
  });

  describe('returning from the viewer', () => {
    let scroll: ReturnType<typeof stubWindowScroll>;
    beforeEach(() => {
      scroll = stubWindowScroll(5000);
    });
    afterEach(() => scroll.restore());

    const routes = [
      { path: '/', element: <TimelinePage /> },
      { path: '/photos/:id', element: <ViewerPage /> },
    ];

    /** Stubs the feed (mixed in hidden items when asked) and returns the requested feed URLs. */
    function stubFeed(assets: ReturnType<typeof makeAsset>[]) {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': (_, url) =>
            jsonResponse({ items: url?.includes('includeHidden=true') === true ? assets : assets.filter((a) => !a.hidden), nextCursor: null }),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      return () => fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/assets?'));
    }

    it('restores the scroll position from the cached pages without refetching', async () => {
      const feedUrls = stubFeed([makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg' })]);
      renderRoutes(routes, ['/']);

      await screen.findAllByTestId('asset-tile');
      scroll.setScrollY(1200);
      await userEvent.click(screen.getByRole('button', { name: 'b.jpg' }));
      expect(await screen.findByText('b.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      scroll.setScrollY(0);
      await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));

      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
      expect(scroll.scrollTo).toHaveBeenCalledExactlyOnceWith(0, 1200);
      expect(feedUrls()).toHaveLength(1);
      // Same tile as opened: nothing to reveal.
      expect(scroll.scrollIntoView).not.toHaveBeenCalled();
      expect(document.querySelector('.tile-highlight')).toBeNull();
    });

    it('reveals and briefly highlights the photo viewed last in the "Show hidden" feed', async () => {
      localStorage.setItem('smegshots.showHidden.user-1', 'true');
      stubFeed([makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true }), makeAsset({ id: 'c', fileName: 'c.jpg' })]);
      // Only the tile of c lies below the viewport.
      vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function rect(this: Element) {
        const top = this.getAttribute('data-asset-id') === 'c' ? 2000 : 100;
        return { top, bottom: top + 150, left: 0, right: 150, width: 150, height: 150, x: 0, y: top, toJSON: () => ({}) };
      });
      renderRoutes(routes, ['/']);

      await screen.findAllByTestId('asset-tile');
      scroll.setScrollY(800);
      await userEvent.click(screen.getByRole('button', { name: 'a.jpg' }));
      await userEvent.keyboard('{ArrowRight}');
      expect(await screen.findByText('h.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      await userEvent.keyboard('{ArrowRight}');
      expect(await screen.findByText('c.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));

      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(3);
      expect(scroll.scrollTo).toHaveBeenCalledWith(0, 800);
      const tile = screen.getByRole('button', { name: 'c.jpg' }).closest('[data-asset-id]');
      expect(tile).toHaveClass('tile-highlight');
      expect(scroll.scrollIntoView).toHaveBeenCalledExactlyOnceWith({ block: 'center' });
      expect(scroll.scrollIntoView.mock.contexts[0]).toBe(tile);
      await waitFor(() => expect(tile).not.toHaveClass('tile-highlight'), { timeout: 2500 });
    });

    it('restores only once: reaching the timeline again via navigation starts at the top', async () => {
      stubFeed([makeAsset({ id: 'a', fileName: 'a.jpg' })]);
      const router = renderRoutes([...routes, { path: '/albums', element: <p>Albums</p> }], ['/']);

      await screen.findAllByTestId('asset-tile');
      scroll.setScrollY(500);
      await userEvent.click(screen.getByRole('button', { name: 'a.jpg' }));
      await userEvent.click(await screen.findByRole('button', { name: 'Close viewer' }));
      await screen.findAllByTestId('asset-tile');
      expect(scroll.scrollTo).toHaveBeenCalledExactlyOnceWith(0, 500);

      await act(() => router.navigate('/albums'));
      await act(() => router.navigate('/'));
      await screen.findAllByTestId('asset-tile');
      expect(scroll.scrollTo).toHaveBeenCalledTimes(1);
    });
  });

  describe('jump to date', () => {
    const TOP = 100;
    const TILE = 200;
    const newest = makeAsset({ id: 'n1', fileName: 'n1.jpg', takenAtLocal: '2026-06-10T10:00:00' });
    const newer = [
      makeAsset({ id: 'k1', fileName: 'k1.jpg', takenAtLocal: '2025-04-02T10:00:00' }),
      makeAsset({ id: 'k2', fileName: 'k2.jpg', takenAtLocal: '2025-03-20T10:00:00' }),
    ];
    const jumped = [
      makeAsset({ id: 'm1', fileName: 'm1.jpg', takenAtLocal: '2025-03-12T10:00:00' }),
      makeAsset({ id: 'm2', fileName: 'm2.jpg', takenAtLocal: '2025-03-12T09:00:00' }),
      makeAsset({ id: 'm3', fileName: 'm3.jpg', takenAtLocal: '2025-03-01T09:00:00' }),
    ];
    const days: DayCount[] = [
      { day: '2026-06-10', count: 1 },
      { day: '2025-04-02', count: 1 },
      { day: '2025-03-20', count: 1 },
      { day: '2025-03-12', count: 2 },
      { day: '2025-03-01', count: 1 },
    ];

    /** Captures observers so a test can report the top sentinel as visible. */
    class CapturingObserver {
      static all: CapturingObserver[] = [];
      readonly targets: Element[] = [];
      disconnected = false;
      constructor(readonly callback: IntersectionObserverCallback) {
        CapturingObserver.all.push(this);
      }
      observe(target: Element) {
        this.targets.push(target);
      }
      unobserve = vi.fn();
      disconnect() {
        this.disconnected = true;
      }
    }

    let scroll: ReturnType<typeof stubWindowScroll>;
    let originalObserver: typeof IntersectionObserver;
    beforeEach(() => {
      scroll = stubWindowScroll(5000);
      originalObserver = globalThis.IntersectionObserver;
      CapturingObserver.all = [];
      vi.stubGlobal('IntersectionObserver', CapturingObserver);
      // Tiles stack TILE px apart from TOP in document order; a day section sits where its first tile is.
      vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function rect(this: Element) {
        const tiles = Array.from(document.querySelectorAll('[data-asset-id]'));
        const tile = this.matches('[data-day]') ? this.querySelector('[data-asset-id]') : this;
        const index = tile === null ? -1 : tiles.indexOf(tile);
        const top = index < 0 ? 0 : TOP + index * TILE - window.scrollY;
        return { top, bottom: top + TILE, left: 0, right: TILE, width: TILE, height: TILE, x: 0, y: top, toJSON: () => ({}) };
      });
    });
    afterEach(() => {
      scroll.restore();
      vi.stubGlobal('IntersectionObserver', originalObserver);
    });

    /** Serves the plain feed, the page at a day (with prevCursor), the newer page and the days; returns the requested URLs. */
    function stubFeed() {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets/days': () => jsonResponse(days),
          '/api/v1/assets': (_, url = '') => {
            const params = new URL(url, 'http://x').searchParams;
            const page: Page<Asset> =
              params.get('day') !== null
                ? { items: jumped, nextCursor: null, prevCursor: 'p1' }
                : params.get('newerThan') === 'p1'
                  ? { items: newer, nextCursor: 'after-k2', prevCursor: null }
                  : { items: [newest], nextCursor: null };
            return jsonResponse(page);
          },
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      const urls = () => fetchMock.mock.calls.map(([input]) => String(input));
      return { feedUrls: () => urls().filter((url) => url.startsWith('/api/v1/assets?')), dayUrls: () => urls().filter((url) => url.startsWith('/api/v1/assets/days')) };
    }

    const regionNames = () => screen.getAllByRole('region').filter((r) => r.matches('[data-day]')).map((r) => r.getAttribute('aria-label'));

    /** Reports the top sentinel of the grid as intersecting. */
    function reachTop() {
      const sentinel = document.querySelector('.grid-root > .grid-sentinel');
      const observer = CapturingObserver.all.filter((o) => !o.disconnected && sentinel !== null && o.targets.includes(sentinel)).at(-1);
      if (observer === undefined || sentinel === null) throw new Error('No observer on the top sentinel');
      act(() => observer.callback([{ isIntersecting: true, target: sentinel } as unknown as IntersectionObserverEntry], observer as unknown as IntersectionObserver));
    }

    it('lists days with photos in the picker, requests day= and shows that day first below the top bar', async () => {
      const { feedUrls, dayUrls } = stubFeed();
      renderPage(<TimelinePage />);
      await screen.findByRole('button', { name: 'n1.jpg' });
      expect(screen.queryByRole('button', { name: /Back to newest/ })).not.toBeInTheDocument();

      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      const dialog = screen.getByRole('dialog', { name: 'Jump to month' });
      await userEvent.click(within(dialog).getByText('Pick exact day…'));
      // Starts at the month in view, here the newest photo's.
      const daysList = within(dialog).getByRole('region', { name: 'Days with photos' });
      expect(await within(daysList).findByRole('button', { name: 'Wednesday, 10 June 2026, 1 item' })).toBeInTheDocument();
      expect(dayUrls()).toEqual(['/api/v1/assets/days']);

      await userEvent.selectOptions(within(dialog).getByLabelText('Year'), '2025');
      await userEvent.selectOptions(within(dialog).getByLabelText('Month'), '3');
      expect(within(dialog).getByRole('option', { name: 'March (4)' })).toBeInTheDocument();
      expect(within(daysList).getAllByRole('button').map((b) => b.getAttribute('aria-label'))).toEqual([
        'Thursday, 20 March 2025, 1 item',
        'Wednesday, 12 March 2025, 2 items',
        'Saturday, 1 March 2025, 1 item',
      ]);

      // A day without photos lands on the closest earlier one.
      fireEvent.change(within(dialog).getByLabelText('Date'), { target: { value: '2025-03-14' } });
      await userEvent.click(within(dialog).getByRole('button', { name: 'Jump' }));

      await screen.findByRole('button', { name: 'm1.jpg' });
      expect(feedUrls().at(-1)).toContain('day=2025-03-14');
      expect(feedUrls().at(-1)).not.toContain('cursor');
      expect(regionNames()[0]).toBe('Wednesday, 12 March 2025');
      expect(screen.queryByRole('dialog', { name: 'Jump to month' })).not.toBeInTheDocument();
      // Header of the target day right below the (here absent) top bar, minus the gap.
      expect(scroll.scrollTo).toHaveBeenLastCalledWith(0, TOP - 8);
      expect(screen.getByRole('button', { name: /Back to newest/ })).toBeInTheDocument();
    });

    it('lists the months newest first with their counts, marks the one in view and jumps to a month\'s newest photo', async () => {
      const { feedUrls } = stubFeed();
      renderPage(<TimelinePage />);
      await userEvent.click(await screen.findByRole('button', { name: 'Jump to month' }));
      const dialog = screen.getByRole('dialog', { name: 'Jump to month' });
      const months = within(dialog).getByRole('region', { name: 'Months with photos' });
      await within(months).findByRole('button', { name: 'March 2025, 4 items' });
      expect(within(months).getAllByRole('button').map((b) => b.getAttribute('aria-label') ?? b.textContent)).toEqual([
        'Newest',
        'June 2026, 1 item',
        'April 2025, 1 item',
        'March 2025, 4 items',
      ]);
      expect(within(months).getAllByRole('region').map((r) => r.getAttribute('aria-label'))).toEqual(['2026', '2025']);
      expect(within(months).getByRole('button', { name: 'June 2026, 1 item' })).toHaveAttribute('aria-current', 'true');
      expect(within(months).getByRole('button', { name: 'March 2025, 4 items' })).not.toHaveAttribute('aria-current');

      await userEvent.click(within(months).getByRole('button', { name: 'March 2025, 4 items' }));
      await screen.findByRole('button', { name: 'm1.jpg' });
      expect(feedUrls().at(-1)).toContain('day=2025-03-31');
      expect(screen.queryByRole('dialog', { name: 'Jump to month' })).not.toBeInTheDocument();

      // Reopened in the jumped list: the month now in view is marked.
      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      expect(await within(screen.getByRole('dialog', { name: 'Jump to month' })).findByRole('button', { name: 'March 2025, 4 items' })).toHaveAttribute(
        'aria-current',
        'true',
      );
    });

    it('"Newest" in the month list scrolls the plain feed to the top and leaves a jumped one', async () => {
      const { feedUrls } = stubFeed();
      renderPage(<TimelinePage />);
      await screen.findByRole('button', { name: 'n1.jpg' });
      scroll.setScrollY(900);
      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      await userEvent.click(await within(screen.getByRole('dialog', { name: 'Jump to month' })).findByRole('button', { name: 'Newest' }));
      expect(scroll.scrollTo).toHaveBeenLastCalledWith(0, 0);
      expect(screen.queryByRole('dialog', { name: 'Jump to month' })).not.toBeInTheDocument();
      expect(feedUrls()).toHaveLength(1);

      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      await userEvent.click(await within(screen.getByRole('dialog', { name: 'Jump to month' })).findByRole('button', { name: 'March 2025, 4 items' }));
      await screen.findByRole('button', { name: 'm1.jpg' });
      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      await userEvent.click(await within(screen.getByRole('dialog', { name: 'Jump to month' })).findByRole('button', { name: 'Newest' }));
      expect(await screen.findByRole('button', { name: 'n1.jpg' })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /Back to newest/ })).not.toBeInTheDocument();
    });

    it('loads newerThan=<prevCursor> at the top and prepends the items without moving the view', async () => {
      const { feedUrls } = stubFeed();
      renderPage(<TimelinePage />, '/?day=2025-03-14');
      await screen.findByRole('button', { name: 'm1.jpg' });
      expect(scroll.scrollTo).toHaveBeenLastCalledWith(0, TOP - 8);
      expect(screen.getByRole('button', { name: 'Load newer' })).toBeInTheDocument();
      scroll.setScrollY(TOP - 8);

      reachTop();

      await screen.findByRole('button', { name: 'k1.jpg' });
      expect(feedUrls().at(-1)).toContain('newerThan=p1');
      expect(regionNames()).toEqual(['Wednesday, 2 April 2025', 'Thursday, 20 March 2025', 'Wednesday, 12 March 2025', 'Saturday, 1 March 2025']);
      // Two tiles were added above m1: the scroll offset grows by their height.
      expect(scroll.scrollTo).toHaveBeenLastCalledWith(0, TOP - 8 + 2 * TILE);
      // prevCursor null: the top is reached.
      expect(screen.queryByRole('button', { name: 'Load newer' })).not.toBeInTheDocument();
      expect(feedUrls()).toHaveLength(2);
    });

    it('re-runs the jump with the same day when the rating filter or "Show hidden" changes', async () => {
      const { feedUrls } = stubFeed();
      // The toggle lives in the Shell top bar.
      renderPage(
        <>
          <ShowHiddenToggle />
          <TimelinePage />
        </>,
        '/?day=2025-03-14',
      );
      await screen.findByRole('button', { name: 'm1.jpg' });

      await userEvent.click(within(screen.getByRole('group', { name: 'Rating filter' })).getByRole('button', { name: '3 stars or more' }));
      await waitFor(() => expect(feedUrls().at(-1)).toContain('rating=3'));
      expect(feedUrls().at(-1)).toContain('day=2025-03-14');

      await userEvent.click(screen.getByRole('button', { name: 'Show hidden' }));
      await waitFor(() => expect(feedUrls().at(-1)).toContain('includeHidden=true'));
      expect(feedUrls().at(-1)).toContain('day=2025-03-14');
      await screen.findByRole('button', { name: 'm1.jpg' });
      // Every list scrolled its start day to the top.
      await waitFor(() => expect(scroll.scrollTo.mock.calls.filter(([, y]) => y === TOP - 8)).toHaveLength(3));
    });

    it('"Back to newest" returns to the cached plain feed at the top', async () => {
      const { feedUrls } = stubFeed();
      renderPage(<TimelinePage />);
      await screen.findByRole('button', { name: 'n1.jpg' });
      await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
      const dialog = screen.getByRole('dialog', { name: 'Jump to month' });
      await userEvent.click(within(dialog).getByText('Pick exact day…'));
      fireEvent.change(within(dialog).getByLabelText('Date'), { target: { value: '2025-03-14' } });
      await userEvent.click(within(dialog).getByRole('button', { name: 'Jump' }));
      await screen.findByRole('button', { name: 'm1.jpg' });

      await userEvent.click(screen.getByRole('button', { name: /Back to newest/ }));

      expect(await screen.findByRole('button', { name: 'n1.jpg' })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'm1.jpg' })).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /Back to newest/ })).not.toBeInTheDocument();
      expect(scroll.scrollTo).toHaveBeenLastCalledWith(0, 0);
      // The top-of-timeline cache stayed intact.
      expect(feedUrls().filter((url) => !url.includes('day='))).toHaveLength(1);
    });

    describe('remembered position', () => {
      const KEY = 'smegshots.timelinePosition.user-1';
      const remember = (position: TimelinePosition) => localStorage.setItem(KEY, JSON.stringify(position));
      const remembered = () => JSON.parse(localStorage.getItem(KEY) ?? 'null') as TimelinePosition | null;
      const timelineRoute = [{ path: '/', element: <TimelinePage /> }];

      it('reopens the timeline at the remembered photo: its day loads first and its tile goes below the top bar', async () => {
        remember({ assetId: 'm2', day: '2025-03-12', listDay: null, viewed: true });
        const { feedUrls } = stubFeed();
        const router = renderRoutes(timelineRoute, ['/']);

        await screen.findByRole('button', { name: 'm2.jpg' });
        expect(router.state.location.search).toBe('?day=2025-03-12');
        expect(router.state.historyAction).toBe('REPLACE');
        // The newest page is never requested.
        expect(feedUrls()).toEqual(['/api/v1/assets?limit=200&day=2025-03-12']);
        // m2 is the second tile of the jumped list.
        await waitFor(() => expect(scroll.scrollTo).toHaveBeenLastCalledWith(0, TOP + TILE - 8));
        expect(document.querySelector('.tile-highlight')).toHaveAttribute('data-asset-id', 'm2');
      });

      it('stays at the day header when the photo is gone and does not flash a position recorded by scrolling', async () => {
        remember({ assetId: 'gone', day: '2025-03-12', listDay: null, viewed: false });
        stubFeed();
        renderRoutes(timelineRoute, ['/']);
        await screen.findByRole('button', { name: 'm1.jpg' });
        await waitFor(() => expect(scroll.scrollTo).toHaveBeenLastCalledWith(0, TOP - 8));
        expect(document.querySelector('.tile-highlight')).toBeNull();
      });

      it('resumes from the list the position was recorded in; a link to another day wins', async () => {
        remember({ assetId: 'm2', day: '2025-03-12', listDay: '2025-04-10', viewed: false });
        stubFeed();
        const router = renderRoutes(timelineRoute, ['/?day=2025-04-10']);
        await screen.findByRole('button', { name: 'm2.jpg' });
        expect(router.state.location.search).toBe('?day=2025-03-12');
        cleanup();
        resetResume();

        const { feedUrls } = stubFeed();
        const other = renderRoutes(timelineRoute, ['/?day=2024-01-01']);
        await screen.findByRole('button', { name: 'm1.jpg' });
        expect(other.state.location.search).toBe('?day=2024-01-01');
        expect(feedUrls()).toEqual(['/api/v1/assets?limit=200&day=2024-01-01']);
      });

      it('resumes once: "Back to newest" forgets the position and stays at the newest photos', async () => {
        remember({ assetId: 'm2', day: '2025-03-12', listDay: null, viewed: false });
        stubFeed();
        const router = renderRoutes(timelineRoute, ['/']);
        await screen.findByRole('button', { name: 'm2.jpg' });

        await userEvent.click(screen.getByRole('button', { name: /Back to newest/ }));
        expect(await screen.findByRole('button', { name: 'n1.jpg' })).toBeInTheDocument();
        expect(router.state.location.search).toBe('');
        expect(remembered()).toBeNull();
        expect(screen.queryByRole('button', { name: 'm2.jpg' })).not.toBeInTheDocument();
      });

      it('records the topmost visible tile while scrolling, at once when the page is left, and forgets it at the top', async () => {
        stubFeed();
        const router = renderRoutes(timelineRoute, ['/?day=2025-03-14']);
        await screen.findByRole('button', { name: 'm3.jpg' });
        // The first day group has scrolled out above; the next one starts with m3.
        scroll.setScrollY(TOP + TILE + 50);
        fireEvent.scroll(window);
        expect(remembered()).toBeNull();
        fireEvent(window, new Event('pagehide'));
        expect(remembered()).toEqual({ assetId: 'm3', day: '2025-03-01', listDay: '2025-03-14', viewed: false });

        await act(() => router.navigate('/'));
        await screen.findByRole('button', { name: 'n1.jpg' });
        scroll.setScrollY(0);
        fireEvent.scroll(window);
        await waitFor(() => expect(remembered()).toBeNull());
      });

      it('starts at the newest photos when nothing is left at the remembered day', async () => {
        remember({ assetId: 'm2', day: '2025-03-12', listDay: null, viewed: false });
        const fetchMock = vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': (_, url = '') => jsonResponse({ items: url.includes('day=') ? [] : [newest], nextCursor: null }),
          }),
        );
        vi.stubGlobal('fetch', fetchMock);
        const router = renderRoutes(timelineRoute, ['/']);
        expect(await screen.findByRole('button', { name: 'n1.jpg' })).toBeInTheDocument();
        expect(router.state.location.search).toBe('');
        expect(remembered()).toBeNull();
      });
    });

    it('steps through the loaded pages in the viewer and restores the jumped list on return', async () => {
      const { feedUrls } = stubFeed();
      renderRoutes(
        [
          { path: '/', element: <TimelinePage /> },
          { path: '/photos/:id', element: <ViewerPage /> },
        ],
        ['/?day=2025-03-14'],
      );
      await screen.findByRole('button', { name: 'm2.jpg' });
      scroll.setScrollY(1200);
      await userEvent.click(screen.getByRole('button', { name: 'm2.jpg' }));
      expect(await screen.findByText('m2.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      await userEvent.keyboard('{ArrowLeft}');
      expect(await screen.findByText('m1.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      // At the start of the loaded pages the viewer fetches the newer page.
      await waitFor(() => expect(screen.getByRole('button', { name: 'Previous' })).toBeEnabled());
      expect(feedUrls().at(-1)).toContain('newerThan=p1');
      await userEvent.keyboard('{ArrowLeft}');
      expect(await screen.findByText('k2.jpg', { selector: '.viewer-title' })).toBeInTheDocument();

      scroll.scrollTo.mockClear();
      await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));

      expect(await screen.findByRole('button', { name: 'k2.jpg' })).toBeInTheDocument();
      expect(regionNames()[0]).toBe('Wednesday, 2 April 2025');
      // Position back from the viewer instead of the jump target, and no refetch of the day.
      expect(scroll.scrollTo).toHaveBeenCalledExactlyOnceWith(0, 1200);
      expect(feedUrls().filter((url) => url.includes('day='))).toHaveLength(1);
    });
  });
});
