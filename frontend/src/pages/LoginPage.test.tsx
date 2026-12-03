import { describe, expect, it, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { LoginPage } from './LoginPage';
import { jsonResponse, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const unauthorized = () => jsonResponse({ error: 'UNAUTHORIZED', message: 'nope' }, 401);

describe('LoginPage', () => {
  it('posts credentials with deviceName "web" and loads /me on success', async () => {
    const user = makeUser();
    let loggedIn = false;
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => (loggedIn ? jsonResponse(user) : unauthorized()),
        '/api/v1/auth/login': () => {
          loggedIn = true;
          return jsonResponse({ token: 'ignored', user });
        },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    renderPage(<LoginPage />, '/login');
    await userEvent.type(await screen.findByLabelText('Username'), 'alice');
    await userEvent.type(screen.getByLabelText('Password'), 'secret');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/v1/auth/login',
        expect.objectContaining({ method: 'POST', credentials: 'same-origin', body: JSON.stringify({ username: 'alice', password: 'secret', deviceName: 'web' }) }),
      );
    });
    await waitFor(() => expect(fetchMock.mock.calls.filter(([url]) => url === '/api/v1/me').length).toBeGreaterThanOrEqual(2));
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('shows an error on 401', async () => {
    vi.stubGlobal('fetch', vi.fn(mockFetch({ '/api/v1/me': unauthorized, '/api/v1/auth/login': unauthorized })));

    renderPage(<LoginPage />, '/login');
    await userEvent.type(await screen.findByLabelText('Username'), 'alice');
    await userEvent.type(screen.getByLabelText('Password'), 'wrong');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid username or password');
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeEnabled();
  });
});
