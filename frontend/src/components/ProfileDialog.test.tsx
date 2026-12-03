import { describe, expect, it, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ProfileDialog } from './ProfileDialog';
import { localPin, pinKey } from '../auth/localPin';
import { jsonResponse, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

/** Renders the dialog; returns a check that nothing PIN-related went to the server. */
function renderProfile() {
  const fetchMock = vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) }));
  vi.stubGlobal('fetch', fetchMock);
  renderPage(<ProfileDialog open onClose={() => undefined} />);
  return { serverCalls: () => fetchMock.mock.calls.map(([url]) => String(url)).filter((url) => url !== '/api/v1/me') };
}

async function fill(form: HTMLElement, values: Record<string, string>) {
  for (const [label, value] of Object.entries(values)) {
    const input = within(form).getByLabelText(label);
    await userEvent.clear(input);
    await userEvent.type(input, value);
  }
}

describe('ProfileDialog PIN', () => {
  it('sets a local PIN with matching confirmation and reports a mismatch', async () => {
    const { serverCalls } = renderProfile();

    const form = await screen.findByRole('form', { name: 'Set PIN' });
    await fill(form, { 'New PIN': '1234', 'Repeat new PIN': '1235' });
    await userEvent.click(within(form).getByRole('button', { name: 'Set PIN' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('PINs do not match');
    expect(localPin.hasPin('user-1')).toBe(false);

    await fill(form, { 'Repeat new PIN': '1234' });
    await userEvent.click(within(form).getByRole('button', { name: 'Set PIN' }));

    expect(await screen.findByText('PIN set')).toBeInTheDocument();
    expect(await screen.findByRole('form', { name: 'Change PIN' })).toBeInTheDocument();
    expect(screen.getByRole('form', { name: 'Remove PIN' })).toBeInTheDocument();
    expect(screen.getByText(/Forgot the PIN\? Log out/)).toBeInTheDocument();
    expect(localStorage.getItem(pinKey('user-1'))).not.toContain('1234');
    expect(await localPin.verify('user-1', '1234')).toEqual({ status: 'ok' });
    expect(serverCalls()).toEqual([]);
  });

  it('rejects PINs that are not 4 to 12 digits', async () => {
    renderProfile();
    const form = await screen.findByRole('form', { name: 'Set PIN' });
    await fill(form, { 'New PIN': '12a', 'Repeat new PIN': '12a' });
    await userEvent.click(within(form).getByRole('button', { name: 'Set PIN' }));

    expect(await within(form).findByRole('alert')).toHaveTextContent('The PIN must be 4 to 12 digits');
    expect(localPin.hasPin('user-1')).toBe(false);
  });

  it('changes the PIN only with the current one', async () => {
    await localPin.set('user-1', '1234');
    const { serverCalls } = renderProfile();
    const form = await screen.findByRole('form', { name: 'Change PIN' });

    await fill(form, { 'Current PIN': '9999', 'New PIN': '567890', 'Repeat new PIN': '567890' });
    await userEvent.click(within(form).getByRole('button', { name: 'Change PIN' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Wrong PIN (4 more before a lockout)');

    await fill(form, { 'Current PIN': '1234' });
    await userEvent.click(within(form).getByRole('button', { name: 'Change PIN' }));
    expect(await screen.findByText('PIN changed')).toBeInTheDocument();
    expect(await localPin.verify('user-1', '567890')).toEqual({ status: 'ok' });
    expect((await localPin.verify('user-1', '1234')).status).toBe('wrong');
    expect(serverCalls()).toEqual([]);
  });

  it('removes the PIN only with the current one, after confirming', async () => {
    await localPin.set('user-1', '1234');
    renderProfile();
    const form = await screen.findByRole('form', { name: 'Remove PIN' });

    await fill(form, { 'Current PIN': '0000' });
    await userEvent.click(within(form).getByRole('button', { name: 'Remove PIN' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Remove the hidden items PIN?' })).getByRole('button', { name: 'Remove PIN' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Wrong PIN');
    expect(localPin.hasPin('user-1')).toBe(true);

    await fill(form, { 'Current PIN': '1234' });
    await userEvent.click(within(form).getByRole('button', { name: 'Remove PIN' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Remove the hidden items PIN?' })).getByRole('button', { name: 'Remove PIN' }));
    expect(await screen.findByText('PIN removed')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('form', { name: 'Set PIN' })).toBeInTheDocument());
    expect(localPin.hasPin('user-1')).toBe(false);
  });
});
