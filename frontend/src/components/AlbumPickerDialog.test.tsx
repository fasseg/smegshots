import { describe, expect, it, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AlbumPickerDialog } from './AlbumPickerDialog';
import type { CreateAlbumRequest, IdsRequest } from '../api/types';
import { jsonResponse, makeAlbum, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const holiday = makeAlbum({ id: 'al-1', name: 'Holiday' });
const secret = makeAlbum({ id: 'al-h', name: 'Secret', hidden: true, assetCount: 2 });

type Handlers = Parameters<typeof mockFetch>[0];

/** Renders the picker with "Show hidden" on or off; returns the requested album list URLs and the `onApplied` spy. */
async function renderPicker(showHidden: boolean, handlers: Handlers = {}, reflectMembership = false) {
  localStorage.setItem('smegshots.showHidden.user-1', String(showHidden));
  const fetchMock = vi.fn(
    mockFetch({
      '/api/v1/me': () => jsonResponse(makeUser()),
      '/api/v1/albums': (_init, url) => jsonResponse(url?.includes('includeHidden=true') === true ? [holiday, secret] : [holiday]),
      ...handlers,
    }),
  );
  vi.stubGlobal('fetch', fetchMock);
  const onApplied = vi.fn();
  renderPage(<AlbumPickerDialog open assetIds={['a']} reflectMembership={reflectMembership} onClose={() => undefined} onApplied={onApplied} />);
  const listUrls = () => fetchMock.mock.calls.map(([input]) => String(input)).filter((url) => url.startsWith('/api/v1/albums'));
  return { dialog: await screen.findByRole('dialog', { name: 'Add to album' }), listUrls, onApplied };
}

describe('AlbumPickerDialog', () => {
  it('mixes hidden albums in, badged, while "Show hidden" is on and offers creating one hidden', async () => {
    const { dialog, listUrls } = await renderPicker(true);

    const list = await within(dialog).findByRole('list', { name: 'Albums' });
    const row = within(list).getByRole('checkbox', { name: /Secret/ }).closest('label');
    expect(row).not.toBeNull();
    expect(within(row as HTMLElement).getByRole('img', { name: 'Hidden' })).toBeInTheDocument();
    expect(within(list).getAllByRole('img', { name: 'Hidden' })).toHaveLength(1);
    expect(within(dialog).getByRole('checkbox', { name: 'hidden' })).toBeInTheDocument();
    expect(listUrls()).toEqual(['/api/v1/albums?includeHidden=true']);
  });

  it('lists hidden albums too while "Show hidden" is off, badged, with no PIN prompt', async () => {
    // With hidden members counted the visible album has more items; the dialog must not give that away.
    const withHiddenMembers = makeAlbum({ ...holiday, assetCount: 9 });
    const { dialog, listUrls } = await renderPicker(false, {
      '/api/v1/albums': (_init, url) => jsonResponse(url?.includes('includeHidden=true') === true ? [withHiddenMembers, secret] : [holiday]),
    });

    const list = await within(dialog).findByRole('list', { name: 'Albums' });
    const boxes = within(list).getAllByRole('checkbox');
    expect(boxes).toHaveLength(2);
    expect(boxes[0]?.closest('label')).toHaveTextContent('Holiday3 items');
    const secretRow = boxes[1]?.closest('label') as HTMLElement;
    expect(secretRow).toHaveTextContent('Secret2 items');
    expect(within(secretRow).getByRole('img', { name: 'Hidden' })).toBeInTheDocument();
    expect(within(list).getAllByRole('img', { name: 'Hidden' })).toHaveLength(1);
    expect(within(dialog).getByRole('checkbox', { name: 'hidden' })).toBeInTheDocument();
    expect(within(dialog).queryByRole('button', { name: 'Unlock' })).not.toBeInTheDocument();
    expect(listUrls().sort()).toEqual(['/api/v1/albums', '/api/v1/albums?includeHidden=true']);
  });

  it('adds to a hidden album while "Show hidden" is off and reports that the photos were hidden', async () => {
    const added: string[][] = [];
    const { dialog, onApplied } = await renderPicker(false, {
      '/api/v1/albums/al-h/assets': (init) => {
        added.push((JSON.parse(String(init?.body)) as IdsRequest).ids);
        return jsonResponse({ ...secret, assetCount: 3 });
      },
    });

    await userEvent.click(await within(dialog).findByRole('checkbox', { name: /Secret/ }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Apply' }));

    await waitFor(() => expect(added).toEqual([['a']]));
    expect(await screen.findByText('Added to Secret and hidden')).toBeInTheDocument();
    expect(onApplied).toHaveBeenCalledWith({ hidden: true });
  });

  it('reports a plain album as not hiding anything', async () => {
    const { dialog, onApplied } = await renderPicker(false, { '/api/v1/albums/al-1/assets': () => jsonResponse(holiday) });

    await userEvent.click(await within(dialog).findByRole('checkbox', { name: /Holiday/ }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Apply' }));

    expect(await screen.findByText('Added to Holiday')).toBeInTheDocument();
    expect(onApplied).toHaveBeenCalledWith({ hidden: false });
  });

  it('shows hidden memberships in the viewer mode while "Show hidden" is off', async () => {
    const { dialog } = await renderPicker(false, { '/api/v1/assets/a/albums': (_init, url) => jsonResponse(url?.endsWith('?includeHidden=true') === true ? [secret] : []) }, true);

    expect(await within(dialog).findByRole('checkbox', { name: /Secret/ })).toBeChecked();
    expect(within(dialog).getByRole('checkbox', { name: /Holiday/ })).not.toBeChecked();
  });

  it('creates a hidden album while "Show hidden" is off and lists it checked', async () => {
    const bodies: CreateAlbumRequest[] = [];
    const created = makeAlbum({ id: 'al-new', name: 'Vault', assetCount: 0, hidden: true });
    const { dialog } = await renderPicker(false, {
      '/api/v1/albums': (init, url) => {
        if (init?.method === 'POST') {
          bodies.push(JSON.parse(String(init.body)) as CreateAlbumRequest);
          return jsonResponse(created, 201);
        }
        const hidden = bodies.length > 0 ? [secret, created] : [secret];
        return jsonResponse(url?.includes('includeHidden=true') === true ? [holiday, ...hidden] : [holiday]);
      },
    });

    await within(dialog).findByRole('checkbox', { name: /Secret/ });
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'New album name' }), 'Vault');
    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'hidden' }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create new album' }));

    await waitFor(() => expect(bodies).toEqual([{ name: 'Vault', hidden: true }]));
    expect(await within(dialog).findByRole('checkbox', { name: /Vault/ })).toBeChecked();
  });

  it('shows hidden memberships in the viewer mode', async () => {
    const { dialog } = await renderPicker(true, { '/api/v1/assets/a/albums': (_init, url) => jsonResponse(url?.endsWith('?includeHidden=true') === true ? [secret] : []) }, true);

    expect(await within(dialog).findByRole('checkbox', { name: /Secret/ })).toBeChecked();
    expect(within(dialog).getByRole('checkbox', { name: /Holiday/ })).not.toBeChecked();
  });

  it('leaves the excluded album out of the choices and says so when no other album exists', async () => {
    const stub = (showHidden: boolean, hiddenAlbums = [secret]) => {
      localStorage.setItem('smegshots.showHidden.user-1', String(showHidden));
      vi.stubGlobal(
        'fetch',
        vi.fn(
          mockFetch({
            '/api/v1/me': () => jsonResponse(makeUser()),
            '/api/v1/albums': (_init, url) => jsonResponse(url?.includes('includeHidden=true') === true ? [holiday, ...hiddenAlbums] : [holiday]),
          }),
        ),
      );
    };
    stub(true);
    const first = renderPage(<AlbumPickerDialog open assetIds={['a']} excludeAlbumId="al-1" onClose={() => undefined} />);
    const dialog = await screen.findByRole('dialog', { name: 'Add to album' });
    expect(await within(dialog).findByRole('checkbox', { name: /Secret/ })).toBeInTheDocument();
    expect(within(dialog).queryByRole('checkbox', { name: /Holiday/ })).not.toBeInTheDocument();
    first.unmount();

    stub(false);
    const second = renderPage(<AlbumPickerDialog open assetIds={['a']} excludeAlbumId="al-1" onClose={() => undefined} />);
    expect(await screen.findByRole('checkbox', { name: /Secret/ })).toBeInTheDocument();
    expect(screen.queryByRole('checkbox', { name: /Holiday/ })).not.toBeInTheDocument();
    second.unmount();

    stub(false, []);
    renderPage(<AlbumPickerDialog open assetIds={['a']} excludeAlbumId="al-1" onClose={() => undefined} />);
    expect(await screen.findByText('No other albums yet. Create one below.')).toBeInTheDocument();
    expect(screen.queryByRole('checkbox', { name: /Holiday/ })).not.toBeInTheDocument();
  });

  it('adds to a hidden album and says the photos were hidden', async () => {
    const added: string[][] = [];
    const { dialog } = await renderPicker(true, {
      '/api/v1/albums/al-h/assets': (init) => {
        added.push((JSON.parse(String(init?.body)) as IdsRequest).ids);
        return jsonResponse({ ...secret, assetCount: 3 });
      },
    });

    await userEvent.click(await within(dialog).findByRole('checkbox', { name: /Secret/ }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Apply' }));

    await waitFor(() => expect(added).toEqual([['a']]));
    expect(await screen.findByText('Added to Secret and hidden')).toBeInTheDocument();
  });

  it('creates a hidden album with one POST {hidden: true} and checks it', async () => {
    const bodies: CreateAlbumRequest[] = [];
    const created = makeAlbum({ id: 'al-new', name: 'Vault', assetCount: 0, hidden: true });
    const albums = [holiday, secret];
    const { dialog } = await renderPicker(true, {
      '/api/v1/albums': (init) => {
        if (init?.method === 'POST') {
          bodies.push(JSON.parse(String(init.body)) as CreateAlbumRequest);
          albums.push(created);
          return jsonResponse(created, 201);
        }
        return jsonResponse(albums);
      },
    });

    await within(dialog).findByRole('checkbox', { name: /Secret/ });
    await userEvent.type(within(dialog).getByRole('textbox', { name: 'New album name' }), 'Vault');
    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'hidden' }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create new album' }));

    await waitFor(() => expect(bodies).toEqual([{ name: 'Vault', hidden: true }]));
    expect(await within(dialog).findByRole('checkbox', { name: /Vault/ })).toBeChecked();
  });
});
