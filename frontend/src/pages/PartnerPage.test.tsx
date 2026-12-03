import { describe, expect, it, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { PartnerPage } from './PartnerPage';
import { ViewerPage } from './ViewerPage';
import type { DayCount } from '../api/types';
import { jsonResponse, makeAlbum, makeIncomingShare, makeSharedAsset, makeUser, makeUserSummary } from '../test/fixtures';
import { mockFetch, renderPage, renderRoutes } from '../test/render';

const bob = makeUserSummary({ id: 'u-bob', displayName: 'Bob' });
const carol = makeUserSummary({ id: 'u-carol', username: 'carol', displayName: 'Carol' });
const shared = [
  makeSharedAsset({ id: 's1', fileName: 's1.jpg', ownerId: 'u-bob', rating: 2, takenAtLocal: '2026-05-02T10:00:00' }),
  makeSharedAsset({ id: 's2', fileName: 's2.jpg', ownerId: 'u-bob', takenAtLocal: '2026-05-01T10:00:00' }),
];
const notFound = () => jsonResponse({ error: 'NOT_FOUND', message: 'Not found' }, 404);

/** Stubs Bob's shared library; returns the requested URLs. */
function stubPartner(handlers: Parameters<typeof mockFetch>[0] = {}) {
  const fetchMock = vi.fn(
    mockFetch({
      '/api/v1/me': () => jsonResponse(makeUser()),
      '/api/v1/sharing/incoming': () => jsonResponse([makeIncomingShare(bob), makeIncomingShare(carol)]),
      '/api/v1/shared/u-bob/assets': () => jsonResponse({ items: shared, nextCursor: null }),
      ...handlers,
    }),
  );
  vi.stubGlobal('fetch', fetchMock);
  return () => fetchMock.mock.calls.map(([input]) => String(input));
}

describe('PartnerPage', () => {
  it("shows the owner's photos read-only with owner badges and no selection", async () => {
    stubPartner();
    renderPage(<PartnerPage />, '/shared/u-bob', '/shared/:ownerId');

    expect(await screen.findByRole('heading', { name: 'Bob' })).toBeInTheDocument();
    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(2);
    expect(screen.getAllByLabelText('Shared by Bob')).toHaveLength(2);
    expect(screen.getByLabelText('Rated 2 stars')).toBeInTheDocument();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Select day' })).not.toBeInTheDocument();
    // Other shared libraries are one click away.
    expect(within(screen.getByRole('navigation', { name: 'Other shared libraries' })).getByRole('link', { name: 'Carol' })).toHaveAttribute(
      'href',
      '/shared/u-carol',
    );
  });

  it('filters by rating and jumps to a date with the shared days', async () => {
    const days: DayCount[] = [
      { day: '2026-05-02', count: 1 },
      { day: '2026-05-01', count: 1 },
    ];
    const urls = stubPartner({ '/api/v1/shared/u-bob/assets/days': () => jsonResponse(days) });
    renderPage(<PartnerPage />, '/shared/u-bob', '/shared/:ownerId');
    await screen.findByRole('button', { name: 's1.jpg' });

    await userEvent.click(screen.getByRole('button', { name: '2 stars or more' }));
    await waitFor(() => expect(urls().at(-1)).toBe('/api/v1/shared/u-bob/assets?limit=200&rating=2'));
    expect(sessionStorage.getItem('smegshots.ratingFilter.shared')).toBe('2');

    await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
    const dialog = screen.getByRole('dialog', { name: 'Jump to month' });
    await userEvent.click(within(dialog).getByText('Pick exact day…'));
    expect(await within(dialog).findByRole('button', { name: 'Friday, 1 May 2026, 1 item' })).toBeInTheDocument();
    expect(urls()).toContain('/api/v1/shared/u-bob/assets/days?rating=2');

    fireEvent.change(within(dialog).getByLabelText('Date'), { target: { value: '2026-05-01' } });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Jump' }));
    await waitFor(() => expect(urls().at(-1)).toBe('/api/v1/shared/u-bob/assets?limit=200&day=2026-05-01&rating=2'));
    expect(await screen.findByRole('button', { name: /Back to newest/ })).toBeInTheDocument();

    // The month list shows the shared counts; "Newest" leaves the jumped list.
    await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
    const months = within(screen.getByRole('dialog', { name: 'Jump to month' })).getByRole('region', { name: 'Months with photos' });
    expect(await within(months).findByRole('button', { name: 'May 2026, 2 items' })).toBeInTheDocument();
    await userEvent.click(within(months).getByRole('button', { name: 'Newest' }));
    await waitFor(() => expect(screen.queryByRole('button', { name: /Back to newest/ })).not.toBeInTheDocument());
  });

  it('filters by kind and passes it to the shared days and the jump', async () => {
    const days: DayCount[] = [{ day: '2026-05-01', count: 1 }];
    const urls = stubPartner({ '/api/v1/shared/u-bob/assets/days': () => jsonResponse(days) });
    renderPage(<PartnerPage />, '/shared/u-bob', '/shared/:ownerId');
    await screen.findByRole('button', { name: 's1.jpg' });

    await userEvent.click(within(screen.getByRole('group', { name: 'Media type filter' })).getByRole('button', { name: 'Videos' }));
    await waitFor(() => expect(urls().at(-1)).toBe('/api/v1/shared/u-bob/assets?limit=200&kind=video'));
    expect(sessionStorage.getItem('smegshots.kindFilter.shared')).toBe('video');

    await userEvent.click(screen.getByRole('button', { name: 'Jump to month' }));
    const dialog = screen.getByRole('dialog', { name: 'Jump to month' });
    await userEvent.click(within(dialog).getByText('Pick exact day…'));
    expect(await within(dialog).findByRole('button', { name: 'Friday, 1 May 2026, 1 item' })).toBeInTheDocument();
    expect(urls()).toContain('/api/v1/shared/u-bob/assets/days?kind=video');

    fireEvent.change(within(dialog).getByLabelText('Date'), { target: { value: '2026-05-01' } });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Jump' }));
    await waitFor(() => expect(urls().at(-1)).toBe('/api/v1/shared/u-bob/assets?limit=200&day=2026-05-01&kind=video'));
  });

  it('opens the viewer within the shared library', async () => {
    stubPartner();
    const router = renderRoutes(
      [
        { path: '/shared/:ownerId', element: <PartnerPage /> },
        { path: '/shared/:ownerId/photos/:id', element: <ViewerPage /> },
      ],
      ['/shared/u-bob'],
    );

    await userEvent.click(await screen.findByRole('button', { name: 's1.jpg' }));
    expect(await screen.findByText('s1.jpg', { selector: '.viewer-title' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/shared/u-bob/photos/s1');
    await userEvent.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/shared/u-bob/photos/s2'));
  });

  it('lists the shared albums linking to their read-only pages', async () => {
    stubPartner({
      '/api/v1/shared/u-bob/albums': () =>
        jsonResponse([makeAlbum({ id: 'al-b', name: 'Bob trip', ownerId: 'u-bob', ownerName: 'Bob', shared: true, coverAssetId: 's1' })]),
    });
    renderPage(<PartnerPage />, '/shared/u-bob?tab=albums', '/shared/:ownerId');

    const card = await screen.findByRole('link', { name: 'Bob trip' });
    expect(card).toHaveAttribute('href', '/shared/u-bob/albums/al-b');
    expect(screen.getByRole('link', { name: 'Albums' })).toHaveAttribute('aria-current', 'page');
    expect(screen.queryByTestId('asset-tile')).not.toBeInTheDocument();
  });

  it('says so when the library is no longer shared (404)', async () => {
    stubPartner({ '/api/v1/shared/u-bob/assets': notFound });
    renderPage(<PartnerPage />, '/shared/u-bob', '/shared/:ownerId');
    expect(await screen.findByText('No longer shared with you.')).toBeInTheDocument();
  });

  it('says so when the owner is not among the incoming shares', async () => {
    stubPartner({ '/api/v1/sharing/incoming': () => jsonResponse([makeIncomingShare(carol)]) });
    renderPage(<PartnerPage />, '/shared/u-bob', '/shared/:ownerId');
    expect(await screen.findByText('No longer shared with you.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Sharing' })).toHaveAttribute('href', '/sharing');
  });
});
