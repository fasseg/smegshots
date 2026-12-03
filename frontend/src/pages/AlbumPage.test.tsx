import { describe, expect, it, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AlbumPage } from './AlbumPage';
import { ViewerPage } from './ViewerPage';
import { ShowHiddenToggle } from '../components/ShowHiddenToggle';
import type { IdsRequest, RatingRequest } from '../api/types';
import { jsonResponse, makeAlbum, makeAsset, makeSharedAsset, makeUser } from '../test/fixtures';
import { mockFetch, renderPage, renderRoutes } from '../test/render';
import { stubWindowScroll } from '../test/scroll';
import { FakeXhr } from '../test/fakeXhr';

describe('AlbumPage', () => {
  it('shows the header and grid and removes selected assets from the album', async () => {
    const assets = [
      makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' }),
      makeAsset({ id: 'b', fileName: 'b.jpg', takenAtLocal: '2026-05-02T09:00:00' }),
      makeAsset({ id: 'c', fileName: 'c.jpg', takenAtLocal: '2026-05-01T20:00:00' }),
    ];
    let album = makeAlbum({ id: 'al-1', name: 'Holiday', description: 'Two weeks in May', assetCount: 3 });
    const removed: string[][] = [];
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/albums/al-1': () => jsonResponse(album),
        '/api/v1/albums/al-1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
        '/api/v1/albums/al-1/assets/remove': (init) => {
          const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
          removed.push(ids);
          album = { ...album, assetCount: album.assetCount - ids.length };
          return jsonResponse(album);
        },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');

    expect(await screen.findByRole('heading', { name: 'Holiday' })).toBeInTheDocument();
    expect(screen.getByText('Two weeks in May')).toBeInTheDocument();
    expect(screen.getByText('3 items')).toBeInTheDocument();
    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2 + 1);
    expect(screen.getByRole('region', { name: 'Saturday, 2 May 2026' })).toBeInTheDocument();

    await userEvent.click(screen.getByLabelText('Select a.jpg'));
    await userEvent.click(screen.getByLabelText('Select c.jpg'));
    expect(screen.getByText('2 selected')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Remove from album' }));
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText('2 items will be removed from Holiday. They stay in your library.')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove' }));

    await waitFor(() => expect(removed).toEqual([['a', 'c']]));
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
    expect(screen.getByRole('button', { name: 'b.jpg' })).toBeInTheDocument();
    expect(screen.queryByText('2 selected')).not.toBeInTheDocument();
    expect(await screen.findByText('1 item')).toBeInTheDocument();
    expect(screen.getByText('Removed 2 items from album')).toBeInTheDocument();
  });

  it('adds the selection to another album, never offering the album itself, and keeps "Remove from album"', async () => {
    const assets = [makeAsset({ id: 'a', fileName: 'a.jpg' }), makeAsset({ id: 'b', fileName: 'b.jpg' })];
    const holiday = makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 2 });
    const best = makeAlbum({ id: 'al-2', name: 'Best of', assetCount: 0 });
    const added: string[][] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums': () => jsonResponse([holiday, best]),
          '/api/v1/albums/al-1': () => jsonResponse(holiday),
          '/api/v1/albums/al-1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
          '/api/v1/albums/al-2/assets': (init) => {
            added.push((JSON.parse(String(init?.body)) as IdsRequest).ids);
            return jsonResponse({ ...best, assetCount: 2 });
          },
        }),
      ),
    );
    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');
    await screen.findAllByTestId('asset-tile');

    await userEvent.click(screen.getByLabelText('Select a.jpg'));
    await userEvent.click(screen.getByLabelText('Select b.jpg'));
    expect(screen.getByRole('button', { name: 'Remove from album' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Add to album' }));
    const dialog = screen.getByRole('dialog', { name: 'Add to album' });
    expect(await within(dialog).findByRole('checkbox', { name: /Best of/ })).toBeInTheDocument();
    expect(within(dialog).queryByRole('checkbox', { name: /Holiday/ })).not.toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('checkbox', { name: /Best of/ }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Apply' }));

    await waitFor(() => expect(added).toEqual([['a', 'b']]));
    expect(await screen.findByText('Added 2 items to Best of')).toBeInTheDocument();
    // The photos stay in this album; the selection is done.
    expect(screen.getAllByTestId('asset-tile')).toHaveLength(2);
    expect(screen.queryByText('2 selected')).not.toBeInTheDocument();
  });

  it('after hiding, highlights the first photo after the last hidden one', async () => {
    const assets = ['a', 'b', 'c', 'd'].map((id) => makeAsset({ id, fileName: `${id}.jpg` }));
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 4 })),
          '/api/v1/albums/al-1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
          '/api/v1/assets/hide': (init) => {
            const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
            return jsonResponse(assets.filter((x) => ids.includes(x.id)).map((x) => ({ ...x, hidden: true })));
          },
        }),
      ),
    );
    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');
    await screen.findAllByTestId('asset-tile');

    await userEvent.click(screen.getByLabelText('Select a.jpg'));
    await userEvent.click(screen.getByLabelText('Select b.jpg'));
    await userEvent.click(screen.getByRole('button', { name: 'Hide' }));

    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
    await waitFor(() => expect(document.querySelector('.tile-highlight')).toHaveAttribute('data-asset-id', 'c'));
  });

  it('includes hidden members while "Show hidden" is on, badges them and offers Unhide for hidden and Hide for visible ones', async () => {
    localStorage.setItem('smegshots.showHidden.user-1', 'true');
    const visible = makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' });
    const secret = makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true, takenAtLocal: '2026-05-02T09:00:00' });
    const calls: { path: string; ids: string[] }[] = [];
    const flip = (path: string, hidden: boolean) => (init?: RequestInit) => {
      const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
      calls.push({ path, ids });
      return jsonResponse([visible, secret].filter((a) => ids.includes(a.id)).map((a) => ({ ...a, hidden })));
    };
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 2 })),
        '/api/v1/albums/al-1/assets': (_, url) => jsonResponse({ items: url?.includes('includeHidden=true') === true ? [visible, secret] : [visible], nextCursor: null }),
        '/api/v1/assets/hide': flip('hide', true),
        '/api/v1/assets/unhide': flip('unhide', false),
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');

    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
    const urls = fetchMock.mock.calls.map(([input]) => String(input));
    expect(urls).toContain('/api/v1/albums/al-1?includeHidden=true');
    expect(urls).toContain('/api/v1/albums/al-1/assets?limit=200&includeHidden=true');
    expect(within(screen.getByRole('button', { name: 'h.jpg' })).getByLabelText('Hidden')).toBeInTheDocument();

    await userEvent.click(screen.getByLabelText('Select h.jpg'));
    expect(screen.queryByRole('button', { name: 'Hide' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByLabelText('Select a.jpg'));
    expect(screen.getByRole('button', { name: 'Hide' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Unhide' }));

    await waitFor(() => expect(calls).toEqual([{ path: 'unhide', ids: ['h'] }]));
    await waitFor(() => expect(screen.queryByLabelText('Hidden')).not.toBeInTheDocument());
    expect(screen.getAllByTestId('asset-tile')).toHaveLength(2);
  });

  it('opens a hidden album only while "Show hidden" is on and returns to the albums when it goes off', async () => {
    localStorage.setItem('smegshots.showHidden.user-1', 'true');
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-h': () => jsonResponse(makeAlbum({ id: 'al-h', name: 'Secret', hidden: true })),
          '/api/v1/albums/al-h/assets': () => jsonResponse({ items: [], nextCursor: null }),
        }),
      ),
    );
    const router = renderRoutes(
      [
        {
          path: '/albums/:id',
          element: (
            <>
              <ShowHiddenToggle />
              <AlbumPage />
            </>
          ),
        },
        { path: '/albums', element: <p>albums list</p> },
      ],
      ['/albums/al-h'],
    );

    const heading = await screen.findByRole('heading', { name: /Secret/ });
    expect(within(heading).getByText('Hidden')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Albums' })).toHaveAttribute('href', '/albums');
    expect(screen.getByRole('button', { name: /Unhide album/ })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Show hidden' }));
    expect(await screen.findByText('albums list')).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/albums');
  });

  it('returns to the albums when a hidden album is opened with "Show hidden" off', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-h': () => jsonResponse(makeAlbum({ id: 'al-h', name: 'Secret', hidden: true })),
          '/api/v1/albums/al-h/assets': () => jsonResponse({ items: [], nextCursor: null }),
        }),
      ),
    );
    renderRoutes(
      [
        { path: '/albums/:id', element: <AlbumPage /> },
        { path: '/albums', element: <p>albums list</p> },
      ],
      ['/albums/al-h'],
    );

    expect(await screen.findByText('albums list')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /Secret/ })).not.toBeInTheDocument();
  });

  it("shows a partner's shared album read-only and opens its viewer under /shared", async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-b': () => jsonResponse(makeAlbum({ id: 'al-b', name: 'Bob trip', ownerId: 'u-bob', ownerName: 'Bob', shared: true, assetCount: 1 })),
          '/api/v1/albums/al-b/assets': () => jsonResponse({ items: [makeSharedAsset({ id: 's1', fileName: 's1.jpg' })], nextCursor: null }),
        }),
      ),
    );
    const router = renderRoutes(
      [
        { path: '/shared/:ownerId/albums/:albumId', element: <AlbumPage /> },
        { path: '/shared/:ownerId/albums/:albumId/photos/:id', element: <ViewerPage /> },
      ],
      ['/shared/u-bob/albums/al-b'],
    );

    expect(await screen.findByRole('heading', { name: 'Bob trip' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Shared by Bob' })).toHaveAttribute('href', '/shared/u-bob?tab=albums');
    for (const name of ['Edit', 'Hide album', 'Delete album']) {
      expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
    }
    expect(screen.queryByLabelText('Select s1.jpg')).not.toBeInTheDocument();
    expect(document.querySelector('dialog[aria-label="Add to album"]')).toBeNull();

    await userEvent.click(await screen.findByRole('button', { name: 's1.jpg' }));
    expect(await screen.findByText('s1.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/shared/u-bob/albums/al-b/photos/s1');
  });

  it('explains that photos are kept when deleting the album', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday' })),
          '/api/v1/albums/al-1/assets': () => jsonResponse({ items: [], nextCursor: null }),
        }),
      ),
    );

    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');
    await userEvent.click(await screen.findByRole('button', { name: 'Delete album' }));
    expect(screen.getByText('Only the album is deleted. The photos and videos in it stay in your library.')).toBeInTheDocument();
  });
});

describe('AlbumPage rating', () => {
  it('clears the rating of the selection and filters the members with rating=', async () => {
    const assets = [makeAsset({ id: 'a', fileName: 'a.jpg', rating: 2 }), makeAsset({ id: 'b', fileName: 'b.jpg', rating: 3 })];
    const bodies: RatingRequest[] = [];
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 2 })),
        '/api/v1/albums/al-1/assets': (_, url = '') =>
          jsonResponse({ items: url.includes('rating=3') ? [] : assets, nextCursor: null }),
        '/api/v1/assets/rating': (init) => {
          const body = JSON.parse(String(init?.body)) as RatingRequest;
          bodies.push(body);
          return jsonResponse(assets.filter((a) => body.ids.includes(a.id)).map((a) => ({ ...a, rating: body.rating })));
        },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);
    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');

    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
    await userEvent.click(screen.getByLabelText('Select a.jpg'));
    await userEvent.click(screen.getByLabelText('Select b.jpg'));
    await userEvent.click(screen.getByRole('button', { name: '★ Rate' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Clear' }));
    await waitFor(() => expect(bodies).toEqual([{ ids: ['a', 'b'], rating: 0 }]));
    await waitFor(() => expect(screen.queryAllByRole('img', { name: /^Rated/ })).toHaveLength(0));
    expect(screen.getByText('Cleared the rating of 2 items')).toBeInTheDocument();

    await userEvent.click(within(screen.getByRole('group', { name: 'Rating filter' })).getByRole('button', { name: '3 stars or more' }));
    expect(await screen.findByText('No photos in this album rated ★★★ or more.')).toBeInTheDocument();
    const albumUrls = fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/albums/al-1/assets?'));
    expect(albumUrls.at(-1)).toContain('rating=3');
    expect(sessionStorage.getItem('smegshots.ratingFilter.album')).toBe('3');
  });
});

describe('AlbumPage kind filter', () => {
  it('filters the members with kind= and names the kind in the empty state', async () => {
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 1 })),
        '/api/v1/albums/al-1/assets': (_, url = '') =>
          jsonResponse({ items: url.includes('kind=video') ? [] : [makeAsset({ id: 'a', fileName: 'a.jpg' })], nextCursor: null }),
      }),
    );
    vi.stubGlobal('fetch', fetchMock);
    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');
    const albumUrls = () => fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/albums/al-1/assets?'));

    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(1);
    await userEvent.click(within(screen.getByRole('group', { name: 'Media type filter' })).getByRole('button', { name: 'Videos' }));
    expect(await screen.findByText('No videos in this album.')).toBeInTheDocument();
    expect(albumUrls().at(-1)).toBe('/api/v1/albums/al-1/assets?limit=200&kind=video');
    expect(sessionStorage.getItem('smegshots.kindFilter.album')).toBe('video');
  });
});

describe('AlbumPage uploads', () => {
  it('accepts dropped files, shows the overlay while dragging and adds stored and duplicate assets to the album', async () => {
    FakeXhr.install();
    const album = makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 0 });
    const added: string[][] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-1': () => jsonResponse(album),
          '/api/v1/albums/al-1/assets': (init) => {
            if (init?.method !== 'POST') return jsonResponse({ items: [], nextCursor: null });
            const { ids } = JSON.parse(String(init.body)) as IdsRequest;
            added.push(ids);
            return jsonResponse({ ...album, assetCount: ids.length });
          },
        }),
      ),
    );
    renderPage(<AlbumPage />, '/albums/al-1', '/albums/:id');
    expect(await screen.findByText(/This album is empty/)).toBeInTheDocument();

    const files = [
      new File(['a'], 'a.jpg', { type: 'image/jpeg' }),
      new File(['b'], 'b.jpg', { type: 'image/jpeg' }),
      new File(['c'], 'c.jpg', { type: 'image/jpeg' }),
    ];
    const dataTransfer = { types: ['Files'], files };
    fireEvent.dragEnter(document, { dataTransfer });
    expect(screen.getByTestId('drop-overlay')).toHaveTextContent('into this album');
    fireEvent.drop(document, { dataTransfer });
    expect(screen.queryByTestId('drop-overlay')).not.toBeInTheDocument();

    (await FakeXhr.sent('a.jpg')).respond(201, makeAsset({ id: 'new-a' }));
    (await FakeXhr.sent('b.jpg')).respond(200, makeAsset({ id: 'old-b' }));
    (await FakeXhr.sent('c.jpg')).respond(410, makeAsset({ id: 'gone-c', status: 'DELETED' }));

    await waitFor(() => expect(added).toEqual([['new-a', 'old-b']]));
    expect(await screen.findByText('1 uploaded, 1 already present, 1 deleted earlier')).toBeInTheDocument();
  });

  it('goes back to the album at the stored scroll position and reveals the photo viewed last', async () => {
    const scroll = stubWindowScroll(5000);
    sessionStorage.setItem('smegshots.ratingFilter.album', '1');
    const assets = [makeAsset({ id: 'a', fileName: 'a.jpg', rating: 1 }), makeAsset({ id: 'b', fileName: 'b.jpg', rating: 2 })];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums/al-1': () => jsonResponse(makeAlbum({ id: 'al-1', name: 'Holiday' })),
          '/api/v1/albums/al-1/assets': () => jsonResponse({ items: assets, nextCursor: null }),
        }),
      ),
    );
    const router = renderRoutes(
      [
        { path: '/albums/:id', element: <AlbumPage /> },
        { path: '/albums/:albumId/photos/:id', element: <ViewerPage /> },
      ],
      ['/albums/al-1'],
    );

    await screen.findAllByTestId('asset-tile');
    scroll.setScrollY(640);
    await userEvent.click(screen.getByRole('button', { name: 'a.jpg' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Next' }));
    expect(await screen.findByText('b.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Close viewer' }));

    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
    expect(router.state.location.pathname).toBe('/albums/al-1');
    expect(router.state.historyAction).toBe('POP');
    expect(scroll.scrollTo).toHaveBeenCalledExactlyOnceWith(0, 640);
    // jsdom lays nothing out, so the tile counts as visible: highlighted without scrolling.
    expect(screen.getByRole('button', { name: 'b.jpg' }).closest('[data-asset-id]')).toHaveClass('tile-highlight');
    expect(scroll.scrollIntoView).not.toHaveBeenCalled();
    scroll.restore();
  });
});
