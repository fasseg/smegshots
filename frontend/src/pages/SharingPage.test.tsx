import { describe, expect, it, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { SharingPage } from './SharingPage';
import type { IncomingShare, IncomingShareRequest, OutgoingShare } from '../api/types';
import { jsonResponse, makeIncomingShare, makeOutgoingShare, makeUser, makeUserSummary } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const bob = makeUserSummary({ id: 'u-bob', username: 'bob', displayName: 'Bob' });
const carol = makeUserSummary({ id: 'u-carol', username: 'carol', displayName: 'Carol' });
const dave = makeUserSummary({ id: 'u-dave', username: 'dave', displayName: 'Dave' });

describe('SharingPage', () => {
  it('grants a partner picked from the other users and revokes one after confirming', async () => {
    let partners: OutgoingShare[] = [makeOutgoingShare(bob)];
    const calls: string[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/users': () => jsonResponse([bob, carol, dave]),
          '/api/v1/sharing/partners': () => jsonResponse(partners),
          '/api/v1/sharing/incoming': () => jsonResponse([]),
          '/api/v1/sharing/partners/u-carol': (init) => {
            calls.push(`${init?.method} carol`);
            partners = [...partners, makeOutgoingShare(carol)];
            return jsonResponse(partners.at(-1), 201);
          },
          '/api/v1/sharing/partners/u-bob': (init) => {
            calls.push(`${init?.method} bob`);
            partners = partners.filter((s) => s.partner.id !== 'u-bob');
            return new Response(null, { status: 204 });
          },
        }),
      ),
    );

    renderPage(<SharingPage />, '/sharing');

    const list = await screen.findByRole('list', { name: 'Partners' });
    expect(within(list).getByText('Bob (bob)')).toBeInTheDocument();
    expect(screen.getByText('Nobody shares their library with you yet.')).toBeInTheDocument();
    // Existing partners are not offered again.
    const select = await screen.findByLabelText('Share with');
    expect(within(select).getAllByRole('option').map((o) => o.textContent)).toEqual(['Choose a user…', 'Carol (carol)', 'Dave (dave)']);
    expect(screen.getByRole('button', { name: 'Share' })).toBeDisabled();

    await userEvent.selectOptions(select, 'u-carol');
    await userEvent.click(screen.getByRole('button', { name: 'Share' }));
    await waitFor(() => expect(calls).toEqual(['PUT carol']));
    expect(await within(list).findByText('Carol (carol)')).toBeInTheDocument();
    expect(screen.getByText('Sharing with Carol')).toBeInTheDocument();
    await waitFor(() => expect(within(screen.getByLabelText('Share with')).getAllByRole('option')).toHaveLength(2));

    const bobRow = within(list).getByText('Bob (bob)').closest('li') as HTMLElement;
    await userEvent.click(within(bobRow).getByRole('button', { name: 'Stop sharing' }));
    const dialog = screen.getByRole('dialog', { name: 'Stop sharing with Bob?' });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Stop sharing' }));
    await waitFor(() => expect(calls).toEqual(['PUT carol', 'DELETE bob']));
    await waitFor(() => expect(within(list).queryByText('Bob (bob)')).not.toBeInTheDocument());
  });

  it('toggles "Show in my timeline" and leaves an incoming share', async () => {
    let incoming: IncomingShare[] = [makeIncomingShare(bob), makeIncomingShare(carol, true)];
    const updates: { owner: string; body: IncomingShareRequest }[] = [];
    const left: string[] = [];
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/users': () => jsonResponse([bob, carol]),
        '/api/v1/sharing/partners': () => jsonResponse([]),
        '/api/v1/sharing/incoming': () => jsonResponse(incoming),
        '/api/v1/sharing/incoming/u-bob': (init) => {
          if (init?.method === 'DELETE') {
            left.push('u-bob');
            incoming = incoming.filter((s) => s.owner.id !== 'u-bob');
            return new Response(null, { status: 204 });
          }
          const body = JSON.parse(String(init?.body)) as IncomingShareRequest;
          updates.push({ owner: 'u-bob', body });
          incoming = incoming.map((s) => (s.owner.id === 'u-bob' ? { ...s, showInTimeline: body.showInTimeline } : s));
          return jsonResponse(incoming[0]);
        },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    renderPage(<SharingPage />, '/sharing');

    const list = await screen.findByRole('list', { name: 'Shared with you' });
    expect(within(list).getByRole('link', { name: 'Bob (bob)' })).toHaveAttribute('href', '/shared/u-bob');
    const bobBox = within(list).getByRole('checkbox', { name: "Show Bob's photos in my timeline" });
    expect(bobBox).not.toBeChecked();
    expect(within(list).getByRole('checkbox', { name: "Show Carol's photos in my timeline" })).toBeChecked();

    await userEvent.click(bobBox);
    await waitFor(() => expect(updates).toEqual([{ owner: 'u-bob', body: { showInTimeline: true } }]));
    await waitFor(() => expect(within(list).getByRole('checkbox', { name: "Show Bob's photos in my timeline" })).toBeChecked());

    const bobRow = within(list).getByRole('link', { name: 'Bob (bob)' }).closest('li') as HTMLElement;
    await userEvent.click(within(bobRow).getByRole('button', { name: 'Leave' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: "Leave Bob's library?" })).getByRole('button', { name: 'Leave' }));
    await waitFor(() => expect(left).toEqual(['u-bob']));
    await waitFor(() => expect(within(list).queryByRole('link', { name: 'Bob (bob)' })).not.toBeInTheDocument());
    expect(within(list).getByRole('link', { name: 'Carol (carol)' })).toBeInTheDocument();
  });
});
