import { describe, expect, it, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { TrashPage } from './TrashPage';
import type { Asset, IdsRequest } from '../api/types';
import { jsonResponse, makeAsset, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const NOTE = 'Read-only library: the file cannot be deleted from here';
const upload = makeAsset({ id: 'u', fileName: 'u.jpg', status: 'TRASHED', trashedAt: '2026-05-03T10:00:00Z' });
const external = makeAsset({
  id: 'x',
  fileName: 'x.jpg',
  status: 'TRASHED',
  trashedAt: '2026-05-03T09:00:00Z',
  source: 'EXTERNAL',
  libraryId: 'lib-1',
  deletable: false,
});

/** A trash that behaves like the server: deleting and emptying leave read-only library items. */
function stubTrash(initial: Asset[]) {
  let items = initial;
  const deleted: string[][] = [];
  const restored: string[][] = [];
  let emptied = 0;
  vi.stubGlobal(
    'fetch',
    vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/trash': (init) => {
          if (init?.method !== 'DELETE') return jsonResponse({ items, nextCursor: null });
          emptied += 1;
          items = items.filter((a) => !a.deletable);
          return new Response(null, { status: 204 });
        },
        '/api/v1/assets/delete': (init) => {
          const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
          deleted.push(ids);
          items = items.filter((a) => !ids.includes(a.id) || !a.deletable);
          return new Response(null, { status: 204 });
        },
        '/api/v1/assets/restore': (init) => {
          const { ids } = JSON.parse(String(init?.body)) as IdsRequest;
          restored.push(ids);
          const back = items.filter((a) => ids.includes(a.id));
          items = items.filter((a) => !ids.includes(a.id));
          return jsonResponse(back.map((a) => ({ ...a, status: 'ACTIVE', trashedAt: null })));
        },
      }),
    ),
  );
  return { deleted, restored, emptied: () => emptied };
}

describe('TrashPage', () => {
  it('marks read-only library items with a warning sign and explains it', async () => {
    stubTrash([upload, external]);
    renderPage(<TrashPage />, '/trash');

    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
    expect(within(screen.getByRole('button', { name: 'x.jpg' })).getByRole('img', { name: NOTE })).toHaveAttribute('title', NOTE);
    expect(within(screen.getByRole('button', { name: 'u.jpg' })).queryByRole('img', { name: NOTE })).not.toBeInTheDocument();
    expect(screen.getByText(/Items from a read-only library \(marked with a warning sign\) stay until you restore them/)).toBeInTheDocument();
  });

  it('has no note about read-only items when there are none', async () => {
    stubTrash([upload]);
    renderPage(<TrashPage />, '/trash');

    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(1);
    expect(screen.getByText('Items are deleted permanently after 30 days.')).toBeInTheDocument();
    expect(screen.queryByText(/read-only library/)).not.toBeInTheDocument();
  });

  it('deletes only what can be deleted and keeps the read-only items in the trash', async () => {
    const { deleted } = stubTrash([upload, external]);
    renderPage(<TrashPage />, '/trash');
    await screen.findAllByTestId('asset-tile');

    await userEvent.click(screen.getByLabelText('Select x.jpg'));
    expect(screen.getByText('Read-only library items cannot be deleted')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Delete permanently' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Restore' })).toBeEnabled();

    await userEvent.click(screen.getByLabelText('Select u.jpg'));
    expect(screen.getByText('1 read-only item will be skipped')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Delete permanently' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete permanently?' });
    expect(dialog).toHaveTextContent('1 item(s) will be deleted permanently. This cannot be undone. 1 read-only library item will stay in the trash.');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete permanently' }));

    await waitFor(() => expect(deleted).toEqual([['u']]));
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
    expect(screen.getByRole('button', { name: 'x.jpg' })).toBeInTheDocument();
  });

  it('restores a read-only library item', async () => {
    const { restored } = stubTrash([upload, external]);
    renderPage(<TrashPage />, '/trash');
    await screen.findAllByTestId('asset-tile');

    await userEvent.click(screen.getByLabelText('Select x.jpg'));
    await userEvent.click(screen.getByRole('button', { name: 'Restore' }));

    await waitFor(() => expect(restored).toEqual([['x']]));
    expect(await screen.findByText('Restored 1 item')).toBeInTheDocument();
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
    expect(screen.getByRole('button', { name: 'u.jpg' })).toBeInTheDocument();
  });

  it('empties the trash except for the read-only items', async () => {
    const { emptied } = stubTrash([upload, external]);
    renderPage(<TrashPage />, '/trash');
    await screen.findAllByTestId('asset-tile');

    await userEvent.click(screen.getByRole('button', { name: 'Empty trash' }));
    const dialog = screen.getByRole('dialog', { name: 'Empty trash?' });
    expect(dialog).toHaveTextContent('Items from a read-only library stay in the trash.');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Empty trash' }));

    await waitFor(() => expect(emptied()).toBe(1));
    expect(await screen.findByText('Trash emptied; read-only library items stay')).toBeInTheDocument();
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
    expect(screen.getByRole('button', { name: 'x.jpg' })).toBeInTheDocument();
  });
});
