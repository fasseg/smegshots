import { describe, expect, it, vi } from 'vitest';
import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ViewerPage } from './ViewerPage';
import { TimelinePage } from './TimelinePage';
import { ShowHiddenToggle } from '../components/ShowHiddenToggle';
import type { Asset, IdsRequest, RatingRequest } from '../api/types';
import { jsonResponse, makeAlbum, makeAsset, makeSharedAsset, makeUser } from '../test/fixtures';
import { mockFetch, renderPage, renderRoutes } from '../test/render';

function renderViewer(assets: ReturnType<typeof makeAsset>[], id: string) {
  vi.stubGlobal(
    'fetch',
    vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
      }),
    ),
  );
  renderPage(<ViewerPage />, `/photos/${id}`, '/photos/:id');
}

describe('ViewerPage', () => {
  describe('closing', () => {
    const timelineRoutes = [
      { path: '/start', element: <p>Start</p> },
      { path: '/', element: <TimelinePage /> },
      { path: '/photos/:id', element: <ViewerPage /> },
    ];

    function stubFeed() {
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': () => jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg' })], nextCursor: null }),
          }),
        ),
      );
    }

    it('goes back in history when opened from the timeline, also after moving on and with Escape', async () => {
      stubFeed();
      const router = renderRoutes(timelineRoutes, ['/start', '/']);

      await userEvent.click(await screen.findByRole('button', { name: 'a.jpg' }));
      expect(await screen.findByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(router.state.location.state).toEqual({ from: '/' });
      await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));

      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
      expect(router.state.location.pathname).toBe('/');
      expect(router.state.historyAction).toBe('POP');

      // Prev/next replace the entry but keep the origin, so Escape still steps back.
      await userEvent.click(screen.getByRole('button', { name: 'a.jpg' }));
      await userEvent.click(await screen.findByRole('button', { name: 'Next' }));
      expect(await screen.findByText('b.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      await userEvent.keyboard('{Escape}');
      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
      expect(router.state.historyAction).toBe('POP');

      // No viewer entry is left behind: one more Back leaves the timeline.
      await act(() => router.navigate(-1));
      expect(await screen.findByText('Start')).toBeInTheDocument();
    });

    it('replaces the deep-linked viewer with its list when closed', async () => {
      stubFeed();
      const router = renderRoutes(timelineRoutes, ['/start', '/photos/a']);

      await userEvent.click(await screen.findByRole('button', { name: 'Close viewer' }));

      expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
      expect(router.state.location.pathname).toBe('/');
      expect(router.state.historyAction).toBe('REPLACE');
      await act(() => router.navigate(-1));
      expect(await screen.findByText('Start')).toBeInTheDocument();
    });

    it('replaces to the album when a deep-linked album viewer closes', async () => {
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday' })),
            '/api/v1/albums/al-1/assets': () => jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' })], nextCursor: null }),
          }),
        ),
      );
      const router = renderRoutes(
        [
          { path: '/albums/:id', element: <p>Album page</p> },
          { path: '/albums/:albumId/photos/:id', element: <ViewerPage /> },
        ],
        ['/albums/al-1/photos/a'],
      );

      await userEvent.click(await screen.findByRole('button', { name: 'Close viewer' }));
      expect(await screen.findByText('Album page')).toBeInTheDocument();
      expect(router.state.location.pathname).toBe('/albums/al-1');
      expect(router.state.historyAction).toBe('REPLACE');
    });
  });

  it('offers "Move to trash" for deletable uploads', async () => {
    renderViewer([makeAsset({ id: 'a', fileName: 'a.jpg' })], 'a');

    expect(await screen.findByRole('button', { name: 'Move to trash' })).toBeInTheDocument();
    const details = screen.getByRole('complementary', { name: 'Asset details' });
    expect(within(details).getByText('UPLOAD')).toBeInTheDocument();
    expect(within(details).queryByText('Read-only library')).not.toBeInTheDocument();
  });

  it('labels read-only external assets and explains what the trash does with them', async () => {
    renderViewer([makeAsset({ id: 'x', fileName: 'x.jpg', source: 'EXTERNAL', libraryId: 'lib-1', deletable: false })], 'x');

    const details = await screen.findByRole('complementary', { name: 'Asset details' });
    expect(within(details).getByText('EXTERNAL', { exact: false })).toBeInTheDocument();
    expect(within(details).getByText('Read-only library')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Move to trash' }));
    const dialog = screen.getByRole('dialog', { name: 'Move to trash?' });
    expect(dialog).toHaveTextContent(
      'x.jpg will be moved to the trash and stays there until restored, as files of a read-only library cannot be deleted from here.',
    );
    expect(dialog).not.toHaveTextContent('after 30 days');
  });

  it('toggles album membership from the "Add to album" dialog', async () => {
    const calls: { path: string; ids: string[] }[] = [];
    const record = (path: string, album: ReturnType<typeof makeAlbum>) => (init?: RequestInit) => {
      calls.push({ path, ids: (JSON.parse(String(init?.body)) as IdsRequest).ids });
      return jsonResponse(album);
    };
    const holiday = makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 3 });
    const family = makeAlbum({ id: 'al-2', name: 'Family', assetCount: 1 });
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' })], nextCursor: null }),
          '/api/v1/albums': (_init, url) => jsonResponse(url?.includes('hidden=true') === true ? [] : [family, holiday]),
          '/api/v1/assets/a/albums': () => jsonResponse([holiday]),
          '/api/v1/albums/al-2/assets': record('add al-2', family),
          '/api/v1/albums/al-1/assets/remove': record('remove al-1', holiday),
        }),
      ),
    );
    renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

    await userEvent.click(await screen.findByRole('button', { name: 'Add to album' }));
    const dialog = screen.getByRole('dialog', { name: 'Add to album' });
    const holidayBox = await within(dialog).findByRole('checkbox', { name: /Holiday/ });
    const familyBox = within(dialog).getByRole('checkbox', { name: /Family/ });
    expect(holidayBox).toBeChecked();
    expect(familyBox).not.toBeChecked();
    expect(within(dialog).getByRole('button', { name: 'Apply' })).toBeDisabled();

    await userEvent.click(familyBox);
    await userEvent.click(holidayBox);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Apply' }));

    await waitFor(() => expect(calls).toEqual([{ path: 'add al-2', ids: ['a'] }, { path: 'remove al-1', ids: ['a'] }]));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Add to album' })).not.toBeInTheDocument());
    expect(screen.getByText('Albums updated')).toBeInTheDocument();
  });

  it('moves on to the next photo when the shown one goes into a hidden album while "Show hidden" is off', async () => {
    const secret = makeAlbum({ id: 'al-h', name: 'Secret', hidden: true, assetCount: 2 });
    const added: string[][] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () =>
            jsonResponse({
              items: [
                makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' }),
                makeAsset({ id: 'b', fileName: 'b.jpg', takenAtLocal: '2026-05-02T09:00:00' }),
              ],
              nextCursor: null,
            }),
          '/api/v1/albums': (_init, url) => jsonResponse(url?.includes('includeHidden=true') === true ? [secret] : []),
          '/api/v1/assets/a/albums': () => jsonResponse([]),
          '/api/v1/albums/al-h/assets': (init) => {
            added.push((JSON.parse(String(init?.body)) as IdsRequest).ids);
            return jsonResponse({ ...secret, assetCount: 3 });
          },
        }),
      ),
    );
    renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

    await userEvent.click(await screen.findByRole('button', { name: 'Add to album' }));
    const dialog = screen.getByRole('dialog', { name: 'Add to album' });
    await userEvent.click(await within(dialog).findByRole('checkbox', { name: /Secret/ }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Apply' }));

    await waitFor(() => expect(added).toEqual([['a']]));
    expect(await screen.findByText('Added to Secret and hidden')).toBeInTheDocument();
    expect(await screen.findByRole('img', { name: 'b.jpg' })).toBeInTheDocument();
    expect(screen.queryByRole('img', { name: 'a.jpg' })).not.toBeInTheDocument();
  });

  it('offers cover and remove actions when opened from an album', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday', coverAssetId: 'b' })),
          '/api/v1/albums/al-1/assets': () =>
            jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg' })], nextCursor: null }),
        }),
      ),
    );
    renderPage(<ViewerPage />, '/albums/al-1/photos/a', '/albums/:albumId/photos/:id');

    expect(await screen.findByRole('button', { name: 'Remove from album' })).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('button', { name: 'Set as album cover' })).toBeEnabled());
    expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
  });

  describe('albums in the info panel', () => {
    const holiday = makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 3 });
    const family = makeAlbum({ id: 'al-2', name: 'Family', assetCount: 1 });
    const albumsRow = () => within(screen.getByRole('complementary', { name: 'Asset details' })).getByText('Albums').closest('.info-row') as HTMLElement;

    it('lists the albums of the photo and removes it from one with its button', async () => {
      const removed: string[][] = [];
      let member = [family, holiday];
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': () => jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' })], nextCursor: null }),
            '/api/v1/assets/a/albums': () => jsonResponse(member),
            '/api/v1/albums/al-1/assets/remove': (init) => {
              removed.push((JSON.parse(String(init?.body)) as IdsRequest).ids);
              member = [family];
              return jsonResponse({ ...holiday, assetCount: 2 });
            },
          }),
        ),
      );
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

      const row = await waitFor(albumsRow);
      expect(await within(row).findByRole('link', { name: 'Holiday' })).toHaveAttribute('href', '/albums/al-1');
      expect(within(row).getByRole('link', { name: 'Family' })).toHaveAttribute('href', '/albums/al-2');

      await userEvent.click(within(row).getByRole('button', { name: 'Remove from Holiday' }));

      await waitFor(() => expect(within(row).queryByRole('link', { name: 'Holiday' })).not.toBeInTheDocument());
      expect(removed).toEqual([['a']]);
      expect(within(row).getByRole('link', { name: 'Family' })).toBeInTheDocument();
      expect(screen.getByText('Removed from Holiday')).toBeInTheDocument();
      // Still on the photo: it only left an album.
      expect(screen.getByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
    });

    it('moves on when the photo leaves the album being viewed, and stays for another album', async () => {
      const calls: string[] = [];
      const items = [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg' })];
      const record = (name: string, album: ReturnType<typeof makeAlbum>) => () => {
        calls.push(name);
        return jsonResponse(album);
      };
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/albums/al-1': () => jsonResponse(holiday),
            '/api/v1/albums/al-1/assets': () => jsonResponse({ items, nextCursor: null }),
            '/api/v1/assets/a/albums': () => jsonResponse(calls.includes('al-2') ? [holiday] : [family, holiday]),
            '/api/v1/assets/b/albums': () => jsonResponse([holiday]),
            '/api/v1/albums/al-2/assets/remove': record('al-2', family),
            '/api/v1/albums/al-1/assets/remove': record('al-1', holiday),
          }),
        ),
      );
      renderPage(<ViewerPage />, '/albums/al-1/photos/a', '/albums/:albumId/photos/:id');

      await userEvent.click(await screen.findByRole('button', { name: 'Remove from Family' }));
      await waitFor(() => expect(screen.queryByRole('button', { name: 'Remove from Family' })).not.toBeInTheDocument());
      expect(screen.getByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();

      await userEvent.click(screen.getByRole('button', { name: 'Remove from Holiday' }));
      expect(await screen.findByText('b.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(calls).toEqual(['al-2', 'al-1']);
      // a.jpg is gone from the album's list.
      expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
      expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
    });

    it('says so when the photo is in no album or the albums cannot be loaded, and leaves shared photos without the row', async () => {
      let fail = true;
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': () => jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeSharedAsset({ id: 's', fileName: 's.jpg' })], nextCursor: null }),
            '/api/v1/assets/a/albums': () => (fail ? jsonResponse({ error: 'INTERNAL', message: 'boom' }, 500) : jsonResponse([])),
          }),
        ),
      );
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

      const row = await waitFor(albumsRow);
      expect(await within(row).findByText('Could not load albums')).toBeInTheDocument();
      fail = false;
      await userEvent.click(within(row).getByRole('button', { name: 'Retry' }));
      expect(await within(row).findByText('None')).toBeInTheDocument();

      await userEvent.click(screen.getByRole('button', { name: 'Next' }));
      expect(await screen.findByText('s.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(within(screen.getByRole('complementary', { name: 'Asset details' })).queryByText('Albums')).not.toBeInTheDocument();
    });
  });

  it('navigates within the mixed feed while "Show hidden" is on and flips Hide/Unhide in place', async () => {
    localStorage.setItem('smegshots.showHidden.user-1', 'true');
    const a = makeAsset({ id: 'a', fileName: 'a.jpg' });
    const h = makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true });
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': (_, url) => jsonResponse({ items: url?.includes('includeHidden=true') ? [a, h] : [a], nextCursor: null }),
          '/api/v1/assets/unhide': () => jsonResponse([{ ...h, hidden: false }]),
        }),
      ),
    );
    renderPage(<ViewerPage />, '/photos/h', '/photos/:id');

    expect(await screen.findByRole('button', { name: 'Unhide' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Previous' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();

    await userEvent.click(screen.getByRole('button', { name: 'Unhide' }));
    expect(await screen.findByRole('button', { name: 'Hide' })).toBeInTheDocument();
    expect(screen.getByText('h.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
  });

  it('goes back to its list when "Show hidden" goes off while a hidden asset is open', async () => {
    localStorage.setItem('smegshots.showHidden.user-1', 'true');
    const a = makeAsset({ id: 'a', fileName: 'a.jpg' });
    const h = makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true });
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': (_, url) => jsonResponse({ items: url?.includes('includeHidden=true') === true ? [a, h] : [a], nextCursor: null }),
          '/api/v1/assets/h': () => jsonResponse(h),
        }),
      ),
    );
    const router = renderRoutes(
      [
        { path: '/', element: <p>timeline list</p> },
        {
          path: '/photos/:id',
          element: (
            <>
              <ShowHiddenToggle />
              <ViewerPage />
            </>
          ),
        },
      ],
      ['/photos/h'],
    );

    expect(await screen.findByRole('button', { name: 'Unhide' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Show hidden' }));

    expect(await screen.findByText('timeline list')).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/');
  });

  describe('rating', () => {
    /** Stubs the feed and the rating endpoint; returns the rating bodies and the requested feed URLs. */
    function stubRating(assets: Asset[], rate: (body: RatingRequest) => Response = (body) =>
      jsonResponse(assets.filter((a) => body.ids.includes(a.id)).map((a) => ({ ...a, rating: body.rating })))) {
      const bodies: RatingRequest[] = [];
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
          '/api/v1/assets/rating': (init) => {
            const body = JSON.parse(String(init?.body)) as RatingRequest;
            bodies.push(body);
            return rate(body);
          },
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      const feedUrls = () => fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/assets?'));
      return { bodies, feedUrls };
    }

    const starButton = (n: number) => within(screen.getByRole('group', { name: 'Rating' })).getByRole('button', { name: n === 1 ? '1 star' : `${n} stars` });
    const ratingRow = () => within(screen.getByRole('complementary', { name: 'Asset details' })).getByText('Rating').closest('.info-row');

    it('sets the rating with a star click and clears it when clicking the current one', async () => {
      const { bodies } = stubRating([makeAsset({ id: 'a', fileName: 'a.jpg' })]);
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

      await screen.findByRole('group', { name: 'Rating' });
      expect(starButton(2)).toHaveAttribute('aria-pressed', 'false');
      expect(ratingRow()).toHaveTextContent('None');

      await userEvent.click(starButton(2));
      expect(starButton(2)).toHaveAttribute('aria-pressed', 'true');
      await waitFor(() => expect(bodies).toEqual([{ ids: ['a'], rating: 2 }]));
      expect(ratingRow()).toHaveTextContent('★★');

      await userEvent.click(starButton(2));
      await waitFor(() => expect(bodies.at(-1)).toEqual({ ids: ['a'], rating: 0 }));
      expect(starButton(2)).toHaveAttribute('aria-pressed', 'false');
      expect(ratingRow()).toHaveTextContent('None');
    });

    it('rates with the keys 1 to 5, clears with 0 and ignores digits typed into an input', async () => {
      const { bodies } = stubRating([makeAsset({ id: 'a', fileName: 'a.jpg' })]);
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');
      await screen.findByRole('group', { name: 'Rating' });

      await userEvent.keyboard('5');
      await waitFor(() => expect(bodies).toEqual([{ ids: ['a'], rating: 5 }]));
      expect(starButton(5)).toHaveAttribute('aria-pressed', 'true');

      await userEvent.keyboard('1');
      await waitFor(() => expect(bodies.at(-1)).toEqual({ ids: ['a'], rating: 1 }));

      const input = document.createElement('input');
      document.body.append(input);
      input.focus();
      await userEvent.keyboard('2');
      input.remove();
      expect(bodies).toHaveLength(2);
      expect(starButton(1)).toHaveAttribute('aria-pressed', 'true');

      await userEvent.keyboard('0');
      await waitFor(() => expect(bodies.at(-1)).toEqual({ ids: ['a'], rating: 0 }));
      expect(screen.getByRole('button', { name: '1 star' })).toHaveAttribute('aria-pressed', 'false');
    });

    it('rolls the optimistic rating back with a toast when the request fails', async () => {
      const { bodies } = stubRating([makeAsset({ id: 'a', fileName: 'a.jpg', rating: 1 })], () =>
        jsonResponse({ error: 'INTERNAL', message: 'database down' }, 500),
      );
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');
      await screen.findByRole('group', { name: 'Rating' });
      expect(starButton(1)).toHaveAttribute('aria-pressed', 'true');

      await userEvent.click(starButton(3));
      expect(await screen.findByText('database down')).toBeInTheDocument();
      expect(bodies).toEqual([{ ids: ['a'], rating: 3 }]);
      expect(starButton(1)).toHaveAttribute('aria-pressed', 'true');
      expect(starButton(3)).toHaveAttribute('aria-pressed', 'false');
    });

    it('navigates within the filtered list and keeps an item that no longer matches', async () => {
      sessionStorage.setItem('smegshots.ratingFilter.timeline', '2');
      const assets = [makeAsset({ id: 'a', fileName: 'a.jpg', rating: 2 }), makeAsset({ id: 'b', fileName: 'b.jpg', rating: 3 })];
      const { bodies, feedUrls } = stubRating(assets);
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

      await screen.findByRole('group', { name: 'Rating' });
      expect(feedUrls()).toHaveLength(1);
      expect(feedUrls()[0]).toContain('rating=2');
      expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled();

      await userEvent.keyboard('0');
      await waitFor(() => expect(bodies).toEqual([{ ids: ['a'], rating: 0 }]));
      expect(screen.getByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled();
      expect(feedUrls()).toHaveLength(1);

      await userEvent.keyboard('{ArrowRight}');
      expect(await screen.findByText('b.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(starButton(3)).toHaveAttribute('aria-pressed', 'true');
    });
  });

  describe('kind filter', () => {
    const v1 = makeAsset({ id: 'v1', fileName: 'v1.mp4', mediaKind: 'VIDEO', mimeType: 'video/mp4' });
    const p = makeAsset({ id: 'p', fileName: 'p.jpg' });
    const v2 = makeAsset({ id: 'v2', fileName: 'v2.mp4', mediaKind: 'VIDEO', mimeType: 'video/mp4' });
    const byKind = (url: string, assets: Asset[]) => {
      const kind = new URL(url, 'http://x').searchParams.get('kind');
      return jsonResponse({ items: assets.filter((a) => kind === null || a.mediaKind === kind.toUpperCase()), nextCursor: null });
    };

    it('steps through the timeline as filtered by kind on the page it was opened from', async () => {
      sessionStorage.setItem('smegshots.kindFilter.timeline', 'video');
      sessionStorage.setItem('smegshots.ratingFilter.timeline', '1');
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': (_, url = '') => byKind(url, [v1, p, v2]),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      renderPage(<ViewerPage />, '/photos/v1', '/photos/:id');

      expect(await screen.findByText('v1.mp4', { selector: '.viewer-title' })).toBeInTheDocument();
      const feedUrls = fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/assets?'));
      expect(feedUrls).toEqual(['/api/v1/assets?limit=200&rating=1&kind=video']);
      await userEvent.keyboard('{ArrowRight}');
      expect(await screen.findByText('v2.mp4', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
    });

    it('uses the album page filter inside an album', async () => {
      sessionStorage.setItem('smegshots.kindFilter.album', 'photo');
      sessionStorage.setItem('smegshots.kindFilter.timeline', 'video');
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1' })),
          '/api/v1/albums/al-1/assets': (_, url = '') => byKind(url, [v1, p, v2]),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      renderPage(<ViewerPage />, '/albums/al-1/photos/p', '/albums/:albumId/photos/:id');

      expect(await screen.findByText('p.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(fetchMock.mock.calls.map(([input]) => String(input))).toContain('/api/v1/albums/al-1/assets?limit=200&kind=photo');
      expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
      expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
    });
  });

  describe('origin filter', () => {
    it('steps through the timeline as filtered by origin on the page it was opened from', async () => {
      sessionStorage.setItem('smegshots.originFilter.timeline', 'default');
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' })], nextCursor: null }),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

      expect(await screen.findByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      const feedUrls = fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/assets?'));
      expect(feedUrls).toEqual(['/api/v1/assets?limit=200&origin=default']);
    });
  });

  describe('remembered position', () => {
    const KEY = 'smegshots.timelinePosition.user-1';
    const remembered = () => JSON.parse(localStorage.getItem(KEY) ?? 'null') as unknown;
    const old = [
      makeAsset({ id: 'w', fileName: 'w.jpg', takenAtLocal: '2025-03-12T12:00:00' }),
      makeAsset({ id: 'x', fileName: 'x.jpg', takenAtLocal: '2025-03-12T11:00:00' }),
      makeAsset({ id: 'y', fileName: 'y.jpg', takenAtLocal: '2025-03-01T10:00:00' }),
    ];

    /** The newest page lacks the old photos; a list at a day has them. Returns the requested feed URLs. */
    function stubLibrary() {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': (_, url = '') => jsonResponse({ items: url.includes('day=') ? old : [makeAsset({ id: 'n', fileName: 'n.jpg' })], nextCursor: null }),
          '/api/v1/assets/x': () => jsonResponse(old[1]),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      return () => fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/assets?'));
    }

    it('pages the list around a deep-linked photo outside the newest page and remembers the photo viewed', async () => {
      const feedUrls = stubLibrary();
      renderPage(<ViewerPage />, '/photos/x', '/photos/:id');

      expect(await screen.findByText('x.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      await waitFor(() => expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled());
      expect(screen.getByRole('button', { name: 'Previous' })).toBeEnabled();
      expect(feedUrls()).toEqual(['/api/v1/assets?limit=200', '/api/v1/assets?limit=200&day=2025-03-12']);
      await waitFor(() => expect(remembered()).toEqual({ assetId: 'x', day: '2025-03-12', listDay: '2025-03-12', viewed: true }));

      await userEvent.keyboard('{ArrowRight}');
      expect(await screen.findByText('y.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      await waitFor(() => expect(remembered()).toEqual({ assetId: 'y', day: '2025-03-01', listDay: '2025-03-12', viewed: true }));
    });

    it('closing a reloaded viewer lands on the timeline at that photo', async () => {
      stubLibrary();
      const router = renderRoutes(
        [
          { path: '/', element: <TimelinePage /> },
          { path: '/photos/:id', element: <ViewerPage /> },
        ],
        // The history (with its state) survives a reload; the caches and the scroll position do not.
        ['/', { pathname: '/photos/x', state: { from: '/' } }],
      );
      expect(await screen.findByText('x.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      await waitFor(() => expect(remembered()).not.toBeNull());

      await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));
      expect(await screen.findByRole('button', { name: 'x.jpg' })).toBeInTheDocument();
      expect(router.state.location.pathname).toBe('/');
      expect(router.state.location.search).toBe('?day=2025-03-12');
      await waitFor(() => expect(document.querySelector('.tile-highlight')).toHaveAttribute('data-asset-id', 'x'));
    });

    it('does not remember hidden photos or photos of an album', async () => {
      localStorage.setItem('smegshots.showHidden.user-1', 'true');
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': () => jsonResponse({ items: [makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true })], nextCursor: null }),
            '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday' })),
            '/api/v1/albums/al-1/assets': () => jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' })], nextCursor: null }),
          }),
        ),
      );
      const first = renderPage(<ViewerPage />, '/photos/h', '/photos/:id');
      expect(await screen.findByText('h.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      first.unmount();
      renderPage(<ViewerPage />, '/albums/al-1/photos/a', '/albums/:albumId/photos/:id');
      expect(await screen.findByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(remembered()).toBeNull();
    });
  });

  describe('edited assets', () => {
    const edited = (overrides: Partial<Asset> = {}) =>
      makeAsset({
        id: 'e',
        fileName: 'IMG_7.HEIC',
        edited: true,
        editedAt: '2026-11-02T09:30:00Z',
        contentVersion: 3,
        width: 3000,
        height: 3000,
        ...overrides,
      });
    const details = () => screen.getByRole('complementary', { name: 'Asset details' });
    const row = (label: string) => within(details()).getByText(label, { selector: 'dt' }).closest('.info-row');

    it('tags the asset, versions the preview and offers the edited and the original download', async () => {
      renderViewer([edited()], 'e');

      const img = await screen.findByRole('img', { name: 'IMG_7.HEIC' });
      expect(img).toHaveAttribute('src', '/api/v1/assets/e/preview?v=3');
      expect(screen.getByText('Edited', { selector: '.tag' })).toBeInTheDocument();
      const download = screen.getByRole('link', { name: 'Download' });
      expect(download).toHaveAttribute('href', '/api/v1/assets/e/edit/image?v=3');
      expect(download).toHaveAttribute('download', 'IMG_7-edited.jpg');
      const original = screen.getByRole('link', { name: 'Download original' });
      expect(original).toHaveAttribute('href', '/api/v1/assets/e/original');
      expect(original).toHaveAttribute('download', 'IMG_7.HEIC');
      expect(row('Edited')).toHaveTextContent('2 Nov 2026');
      expect(row('Dimensions')).toHaveTextContent('3000 × 3000');
      expect(row('Original dimensions')).toHaveTextContent('4000 × 3000');
      expect(screen.getByRole('button', { name: 'Revert to original' })).toBeInTheDocument();
    });

    it('shows a single original download and no edit details for unedited assets', async () => {
      renderViewer([makeAsset({ id: 'a', fileName: 'a.jpg', contentVersion: 2 })], 'a');

      expect(await screen.findByRole('img', { name: 'a.jpg' })).toHaveAttribute('src', '/api/v1/assets/a/preview?v=2');
      expect(screen.getByRole('link', { name: 'Download' })).toHaveAttribute('href', '/api/v1/assets/a/original');
      expect(screen.queryByRole('link', { name: 'Download original' })).not.toBeInTheDocument();
      expect(screen.queryByText('Edited', { selector: '.tag' })).not.toBeInTheDocument();
      expect(within(details()).queryByText('Original dimensions')).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'Revert to original' })).not.toBeInTheDocument();
    });

    it('reverts after confirmation and updates the cached list and albums without refetching the feed', async () => {
      const reverted = edited({ edited: false, editedAt: null, contentVersion: 4, width: 4000, height: 3000 });
      const deletes: string[] = [];
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1' })),
          '/api/v1/albums/al-1/assets': () => jsonResponse({ items: [edited()], nextCursor: null }),
          '/api/v1/assets/e/edit': (init) => {
            deletes.push(init?.method ?? 'GET');
            return jsonResponse(reverted);
          },
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      const calls = (path: string) => fetchMock.mock.calls.filter(([input]) => String(input).split('?')[0] === path).length;
      renderPage(<ViewerPage />, '/albums/al-1/photos/e', '/albums/:albumId/photos/:id');

      await userEvent.click(await screen.findByRole('button', { name: 'Revert to original' }));
      const dialog = screen.getByRole('dialog', { name: 'Revert to original?' });
      await waitFor(() => expect(calls('/api/v1/albums/al-1')).toBe(1));
      await userEvent.click(within(dialog).getByRole('button', { name: 'Revert' }));

      expect(await screen.findByText('Reverted to original')).toBeInTheDocument();
      expect(deletes).toEqual(['DELETE']);
      expect(screen.getByRole('img', { name: 'IMG_7.HEIC' })).toHaveAttribute('src', '/api/v1/assets/e/preview?v=4');
      expect(screen.getByRole('link', { name: 'Download' })).toHaveAttribute('href', '/api/v1/assets/e/original');
      expect(screen.queryByRole('link', { name: 'Download original' })).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'Revert to original' })).not.toBeInTheDocument();
      expect(screen.queryByText('Edited', { selector: '.tag' })).not.toBeInTheDocument();
      // Albums refetch (covers), the member list is patched in place.
      await waitFor(() => expect(calls('/api/v1/albums/al-1')).toBe(2));
      expect(calls('/api/v1/albums/al-1/assets')).toBe(1);
    });

    it('updates a deep-linked asset outside the loaded list in its own cache entry', async () => {
      const reverted = edited({ edited: false, editedAt: null, contentVersion: 4 });
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/assets': () => jsonResponse({ items: [makeAsset({ id: 'other' })], nextCursor: null }),
          '/api/v1/assets/e': () => jsonResponse(edited()),
          '/api/v1/assets/e/edit': () => jsonResponse(reverted),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      renderPage(<ViewerPage />, '/photos/e', '/photos/:id');

      await userEvent.click(await screen.findByRole('button', { name: 'Revert to original' }));
      await userEvent.click(within(screen.getByRole('dialog', { name: 'Revert to original?' })).getByRole('button', { name: 'Revert' }));

      await waitFor(() => expect(screen.getByRole('img', { name: 'IMG_7.HEIC' })).toHaveAttribute('src', '/api/v1/assets/e/preview?v=4'));
      expect(screen.queryByRole('button', { name: 'Revert to original' })).not.toBeInTheDocument();
      expect(fetchMock.mock.calls.filter(([input]) => String(input) === '/api/v1/assets/e')).toHaveLength(1);
    });

    it('keeps the asset edited and shows the error when the revert fails', async () => {
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': () => jsonResponse({ items: [edited()], nextCursor: null }),
            '/api/v1/assets/e/edit': () => jsonResponse({ error: 'INTERNAL', message: 'disk on fire' }, 500),
          }),
        ),
      );
      renderPage(<ViewerPage />, '/photos/e', '/photos/:id');

      await userEvent.click(await screen.findByRole('button', { name: 'Revert to original' }));
      await userEvent.click(within(screen.getByRole('dialog', { name: 'Revert to original?' })).getByRole('button', { name: 'Revert' }));

      expect(await screen.findByText('disk on fire')).toBeInTheDocument();
      expect(screen.getByText('Edited', { selector: '.tag' })).toBeInTheDocument();
    });

    it('offers both downloads but no revert for a shared edited asset', async () => {
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/shared/u-bob/assets': () =>
              jsonResponse({ items: [makeSharedAsset({ id: 's1', fileName: 's1.jpg', ownerId: 'u-bob', edited: true, contentVersion: 1 })], nextCursor: null }),
          }),
        ),
      );
      renderPage(<ViewerPage />, '/shared/u-bob/photos/s1', '/shared/:ownerId/photos/:id');

      expect(await screen.findByRole('link', { name: 'Download' })).toHaveAttribute('href', '/api/v1/assets/s1/edit/image?v=1');
      expect(screen.getByRole('link', { name: 'Download original' })).toHaveAttribute('href', '/api/v1/assets/s1/original');
      expect(screen.getByText('Edited', { selector: '.tag' })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'Revert to original' })).not.toBeInTheDocument();
    });
  });

  describe('shared assets', () => {
    it('is read-only: rating display-only, no digit keys, no album/hide/trash actions, Download kept', async () => {
      const rated: string[] = [];
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/shared/u-bob/assets': () =>
              jsonResponse({ items: [makeSharedAsset({ id: 's1', fileName: 's1.jpg', ownerId: 'u-bob', rating: 2 })], nextCursor: null }),
            '/api/v1/assets/rating': (init) => {
              rated.push(String(init?.body));
              return jsonResponse([]);
            },
          }),
        ),
      );
      renderPage(<ViewerPage />, '/shared/u-bob/photos/s1', '/shared/:ownerId/photos/:id');

      expect(await screen.findByRole('img', { name: 'Rated 2 stars' })).toBeInTheDocument();
      expect(screen.queryByRole('group', { name: 'Rating' })).not.toBeInTheDocument();
      expect(screen.getByRole('link', { name: 'Download' })).toHaveAttribute('href', '/api/v1/assets/s1/original');
      for (const name of ['Add to album', 'Hide', 'Unhide', 'Move to trash', 'Set as album cover', 'Remove from album']) {
        expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
      }
      const details = screen.getByRole('complementary', { name: 'Asset details' });
      expect(within(details).getByText('Owner').closest('.info-row')).toHaveTextContent('Bob');

      await userEvent.keyboard('3');
      await userEvent.keyboard('0');
      expect(rated).toEqual([]);
    });

    it('shows all metadata of a shared asset in a dialog that owns the keyboard', async () => {
      const requested: string[] = [];
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/shared/u-bob/assets': () =>
              jsonResponse({ items: [makeSharedAsset({ id: 's1', fileName: 's1.jpg', ownerId: 'u-bob' })], nextCursor: null }),
            '/api/v1/assets/s1/metadata': () => {
              requested.push('s1');
              return jsonResponse({ assetId: 's1', fileName: 's1.jpg', groups: [{ name: 'Exif IFD0', tags: [{ id: 271, name: 'Make', value: 'Google' }] }], errors: [] });
            },
          }),
        ),
      );
      renderPage(<ViewerPage />, '/shared/u-bob/photos/s1', '/shared/:ownerId/photos/:id');

      const details = await screen.findByRole('complementary', { name: 'Asset details' });
      expect(requested).toEqual([]);
      await userEvent.click(within(details).getByRole('button', { name: 'Show all metadata' }));

      const dialog = await screen.findByRole('dialog', { name: 'Metadata: s1.jpg' });
      expect(await within(dialog).findByText('Google')).toBeInTheDocument();
      expect(requested).toEqual(['s1']);
      // Typing in the filter neither toggles the info panel nor closes the viewer.
      await userEvent.type(within(dialog).getByRole('searchbox', { name: 'Filter metadata' }), 'i');
      expect(screen.getByRole('complementary', { name: 'Asset details' })).toBeInTheDocument();
      await userEvent.click(within(dialog).getByRole('button', { name: 'Close' }));
      expect(screen.queryByRole('dialog', { name: 'Metadata: s1.jpg' })).not.toBeInTheDocument();
    });

    it('keeps own items editable and shared ones read-only in the merged timeline', async () => {
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets': () =>
              jsonResponse({ items: [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeSharedAsset({ id: 's1', fileName: 's1.jpg' })], nextCursor: null }),
          }),
        ),
      );
      renderPage(<ViewerPage />, '/photos/a', '/photos/:id');

      expect(await screen.findByRole('group', { name: 'Rating' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Hide' })).toBeInTheDocument();
      await userEvent.click(screen.getByRole('button', { name: 'Next' }));
      expect(await screen.findByText('s1.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(screen.getByRole('img', { name: 'Not rated' })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'Hide' })).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'Add to album' })).not.toBeInTheDocument();
    });

    it('offers no cover or remove actions in a shared album', async () => {
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/albums/al-b': () => jsonResponse(makeAlbum({ id: 'al-b', ownerId: 'u-bob', ownerName: 'Bob', shared: true })),
            '/api/v1/albums/al-b/assets': () =>
              jsonResponse({ items: [makeSharedAsset({ id: 's1', fileName: 's1.jpg' }), makeSharedAsset({ id: 's2', fileName: 's2.jpg' })], nextCursor: null }),
          }),
        ),
      );
      const router = renderRoutes(
        [
          { path: '/shared/:ownerId/albums/:albumId', element: <p>Shared album</p> },
          { path: '/shared/:ownerId/albums/:albumId/photos/:id', element: <ViewerPage /> },
        ],
        ['/shared/u-bob/albums/al-b/photos/s1'],
      );

      expect(await screen.findByRole('link', { name: 'Download' })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'Set as album cover' })).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'Remove from album' })).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole('button', { name: 'Next' }));
      await waitFor(() => expect(router.state.location.pathname).toBe('/shared/u-bob/albums/al-b/photos/s2'));
      await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));
      expect(await screen.findByText('Shared album')).toBeInTheDocument();
      expect(router.state.location.pathname).toBe('/shared/u-bob/albums/al-b');
    });
  });

  describe('opened from the map', () => {
    const area = '11.5,48.1,11.6,48.2';
    const search = `?area=${encodeURIComponent(area)}`;
    const here = [
      makeAsset({ id: 'a', fileName: 'a.jpg', latitude: 48.15, longitude: 11.55 }),
      makeAsset({ id: 'b', fileName: 'b.jpg', latitude: 48.16, longitude: 11.56 }),
    ];
    const mapRoutes = [
      { path: '/map', element: <p>Map</p> },
      { path: '/map/photos/:id', element: <ViewerPage place /> },
    ];

    function stubPlace(extra: Parameters<typeof mockFetch>[0] = {}): string[] {
      const listed: string[] = [];
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/assets/map/items': (_, url) => {
              listed.push(url ?? '');
              return jsonResponse({ items: here, nextCursor: null });
            },
            ...extra,
          }),
        ),
      );
      return listed;
    }

    it('pages through the items of the place, ignoring the timeline filters, and keeps the area in the address', async () => {
      // Filters of the timeline do not apply to the map.
      sessionStorage.setItem('smegshots.ratingFilter.timeline', '3');
      sessionStorage.setItem('smegshots.kindFilter.timeline', 'video');
      sessionStorage.setItem('smegshots.originFilter.timeline', 'default');
      const listed = stubPlace();
      const router = renderRoutes(mapRoutes, [{ pathname: '/map' }, { pathname: '/map/photos/a', search, state: { from: '/map' } }]);

      expect(await screen.findByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
      const asked = new URL(listed[0] ?? '', 'http://localhost').searchParams;
      expect(Object.fromEntries(asked)).toEqual({ limit: '200', west: '11.5', south: '48.1', east: '11.6', north: '48.2' });

      await userEvent.click(screen.getByRole('button', { name: 'Next' }));
      expect(await screen.findByText('b.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(router.state.location.pathname).toBe('/map/photos/b');
      expect(router.state.location.search).toBe(search);
      expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();

      await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));
      expect(await screen.findByText('Map')).toBeInTheDocument();
      expect(router.state.historyAction).toBe('POP');
    });

    it('closes a deep link to the map around the item with its place open', async () => {
      stubPlace();
      const router = renderRoutes(mapRoutes, [{ pathname: '/map/photos/b', search }]);

      await userEvent.click(await screen.findByRole('button', { name: 'Close viewer' }));

      expect(await screen.findByText('Map')).toBeInTheDocument();
      expect(router.state.historyAction).toBe('REPLACE');
      const params = new URLSearchParams(router.state.location.search);
      expect(Object.fromEntries(params)).toEqual({ lat: '48.16000', lng: '11.56000', z: '15.00', place: area });
    });

    it('shows an item beyond the first page of its place on its own', async () => {
      const far = makeAsset({ id: 'far', fileName: 'far.jpg' });
      const requested: string[] = [];
      stubPlace({
        '/api/v1/assets/far': () => jsonResponse(far),
        '/api/v1/assets': (_, url) => {
          requested.push(url ?? '');
          return jsonResponse({ items: [], nextCursor: null });
        },
      });
      renderRoutes(mapRoutes, [{ pathname: '/map/photos/far', search }]);

      expect(await screen.findByText('far.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
      expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
      // No paging of the timeline around its day.
      expect(requested).toEqual([]);
    });

    it('pages through everything on the map when the address names no area', async () => {
      const listed = stubPlace();
      renderRoutes(mapRoutes, [{ pathname: '/map/photos/a' }]);

      expect(await screen.findByText('a.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      const asked = new URL(listed[0] ?? '', 'http://localhost').searchParams;
      expect([asked.get('west'), asked.get('south'), asked.get('east'), asked.get('north')]).toEqual(['-180', '-90', '180', '90']);
    });

    it('drops a trashed item from the place', async () => {
      stubPlace({ '/api/v1/assets/trash': () => jsonResponse([{ ...here[0], status: 'TRASHED' }]) });
      const router = renderRoutes(mapRoutes, [{ pathname: '/map' }, { pathname: '/map/photos/a', search, state: { from: '/map' } }]);

      await userEvent.click(await screen.findByRole('button', { name: 'Move to trash' }));
      await userEvent.click(within(screen.getByRole('dialog', { name: 'Move to trash?' })).getByRole('button', { name: 'Move to trash' }));

      expect(await screen.findByText('b.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
      expect(router.state.location.pathname).toBe('/map/photos/b');
      expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
    });
  });

  describe('location', () => {
    it('links the coordinates to the map and to OpenStreetMap', async () => {
      renderViewer([makeAsset({ id: 'a', latitude: 48.137154, longitude: 11.576124 })], 'a');

      const onMap = await screen.findByRole('link', { name: '48.13715, 11.57612' });
      expect(onMap).toHaveAttribute('href', '/map?lat=48.13715&lng=11.57612&z=15.00');
      const external = screen.getByRole('link', { name: 'OpenStreetMap' });
      expect(external).toHaveAttribute('href', 'https://www.openstreetmap.org/?mlat=48.137154&mlon=11.576124#map=16/48.137154/11.576124');
      expect(external).toHaveAttribute('target', '_blank');
    });

    it('shows a dash for an item without coordinates', async () => {
      renderViewer([makeAsset({ id: 'a', latitude: null, longitude: null })], 'a');

      const label = await screen.findByText('Location');
      expect(label.nextElementSibling).toHaveTextContent(/^-$/);
      expect(screen.queryByRole('link', { name: 'OpenStreetMap' })).toBeNull();
    });
  });
});
