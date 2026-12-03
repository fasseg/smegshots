import { describe, expect, it, vi } from 'vitest';
import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AlbumsPage } from './AlbumsPage';
import type { AlbumRequest } from '../api/types';
import { jsonResponse, makeAlbum, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

describe('AlbumsPage', () => {
  it('renders album cards with cover, name and count, and a placeholder for empty albums', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/albums': () =>
            jsonResponse([
              makeAlbum({ id: 'al-1', name: 'Holiday', coverAssetId: 'cover-1', assetCount: 3 }),
              makeAlbum({ id: 'al-2', name: 'Nothing here', coverAssetId: null, assetCount: 0 }),
            ]),
        }),
      ),
    );

    renderPage(<AlbumsPage />, '/albums');

    const holiday = await screen.findByRole('link', { name: 'Holiday' });
    expect(holiday).toHaveAttribute('href', '/albums/al-1');
    expect(holiday.querySelector('img')).toHaveAttribute('src', '/api/v1/assets/cover-1/thumbnail');
    expect(within(holiday).getByText('3 items')).toBeInTheDocument();

    const empty = screen.getByRole('link', { name: 'Nothing here' });
    expect(empty.querySelector('img')).toBeNull();
    expect(within(empty).getByText('EMPTY')).toBeInTheDocument();
    expect(within(empty).getByText('0 items')).toBeInTheDocument();
  });

  it('mixes hidden albums in, badged and counted with hidden members, only while "Show hidden" is on', async () => {
    localStorage.setItem('smegshots.showHidden.user-1', 'true');
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/albums': (_init, url) =>
          jsonResponse(
            url?.includes('includeHidden=true') === true
              ? [makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 4 }), makeAlbum({ id: 'al-h', name: 'Secret', hidden: true, assetCount: 2 })]
              : [makeAlbum({ id: 'al-1', name: 'Holiday', assetCount: 3 })],
          ),
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    renderPage(<AlbumsPage />, '/albums');

    const secret = await screen.findByRole('link', { name: 'Secret' });
    expect(within(secret).getByLabelText('Hidden')).toBeInTheDocument();
    const holiday = screen.getByRole('link', { name: 'Holiday' });
    expect(within(holiday).queryByLabelText('Hidden')).not.toBeInTheDocument();
    expect(within(holiday).getByText('4 items')).toBeInTheDocument();
    expect(fetchMock.mock.calls.map(([input]) => String(input))).toContain('/api/v1/albums?includeHidden=true');
  });

  it('shows the empty state and creates an album from the dialog', async () => {
    const created: AlbumRequest[] = [];
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/albums': (init) => {
          if (init?.method === 'POST') {
            const body = JSON.parse(String(init.body)) as AlbumRequest;
            created.push(body);
            return jsonResponse(makeAlbum({ id: 'al-new', name: body.name, description: body.description ?? null, coverAssetId: null, assetCount: 0 }), 201);
          }
          return jsonResponse(created.map((b) => makeAlbum({ id: 'al-new', name: b.name, coverAssetId: null, assetCount: 0 })));
        },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    renderPage(<AlbumsPage />, '/albums');
    expect(await screen.findByText('No albums yet. Create one to group your photos.')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'New album' }));
    const dialog = screen.getByRole('dialog', { name: 'New album' });
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Summer 2026');
    await userEvent.type(within(dialog).getByLabelText('Description (optional)'), 'Beach days');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create album' }));

    expect(await screen.findByRole('link', { name: 'Summer 2026' })).toBeInTheDocument();
    expect(created).toEqual([{ name: 'Summer 2026', description: 'Beach days' }]);
    expect(screen.queryByText('No albums yet. Create one to group your photos.')).not.toBeInTheDocument();
    expect(screen.getByText('Album Summer 2026 created')).toBeInTheDocument();
  });
});
