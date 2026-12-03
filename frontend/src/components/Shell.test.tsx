import type { ReactElement } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router';
import { Shell } from './Shell';
import { App } from '../App';
import { attemptsKey, localPin, pinKey, showHiddenKey } from '../auth/localPin';
import { TimelinePage } from '../pages/TimelinePage';
import { jsonResponse, makeAsset, makeIncomingShare, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

function renderShell(fetchMock: typeof fetch, home: ReactElement = <p>home page</p>) {
  vi.stubGlobal('fetch', fetchMock);
  return renderPage(
    <Routes>
      <Route element={<Shell />}>
        <Route index element={home} />
        <Route path="/info" element={<p>info page</p>} />
        <Route path="/sharing" element={<p>sharing page</p>} />
        <Route path="/shared/:ownerId" element={<p>partner page</p>} />
      </Route>
      <Route path="/login" element={<p>login page</p>} />
    </Routes>,
  );
}

describe('Shell user menu', () => {
  it('opens from the username button and closes on Escape and outside click', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) })));

    const button = await screen.findByRole('button', { name: 'alice' });
    expect(button).toHaveAttribute('aria-haspopup', 'menu');
    expect(button).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();

    await userEvent.click(button);
    expect(button).toHaveAttribute('aria-expanded', 'true');
    const items = screen.getAllByRole('menuitem');
    expect(items.map((item) => item.textContent)).toEqual(['Profile', 'Sharing', 'Info', 'Log out']);
    expect(items[0]).toHaveFocus();

    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(button).toHaveFocus();

    await userEvent.click(button);
    expect(screen.getByRole('menu')).toBeInTheDocument();
    await userEvent.click(screen.getByText('home page'));
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
  });

  it('opens the profile dialog from the menu', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) })));

    await userEvent.click(await screen.findByRole('button', { name: 'alice' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Profile' }));
    const dialog = screen.getByRole('dialog', { name: 'Profile' });
    expect(dialog).toHaveTextContent('alice');
    expect(dialog).toHaveTextContent('Alice');
    expect(screen.getByRole('heading', { name: 'Change password' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Hidden items PIN' })).toBeInTheDocument();
  });

  it('has no Hidden nav link and no /hidden route', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) })));
    await screen.findByRole('button', { name: 'alice' });
    expect(screen.queryByRole('link', { name: 'Hidden' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Show hidden' })).toBeInTheDocument();
  });

  it('links to the map between Albums and Trash', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) })));
    await screen.findByRole('button', { name: 'alice' });
    const links = within(screen.getByRole('navigation')).getAllByRole('link');
    expect(links.map((link) => link.textContent)).toEqual(['Photos', 'Albums', 'Map', 'Trash']);
    expect(screen.getByRole('link', { name: 'Map' })).toHaveAttribute('href', '/map');
  });

  it('no longer routes /hidden', async () => {
    const fetchMock = vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) }));
    vi.stubGlobal('fetch', fetchMock);
    vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    renderPage(<App />, '/hidden');
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    expect(document.querySelector('.topbar')).toBeNull();
    expect(screen.queryByRole('form', { name: 'Unlock hidden items' })).not.toBeInTheDocument();
  });

  it('shows the Shared nav link only with incoming shares, opening the first one', async () => {
    renderShell(
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/sharing/incoming': () => jsonResponse([makeIncomingShare({ id: 'u-bob' }), makeIncomingShare({ id: 'u-carol', displayName: 'Carol' })]),
        }),
      ),
    );
    const link = await screen.findByRole('link', { name: 'Shared' });
    expect(link).toHaveAttribute('href', '/shared/u-bob');
    await userEvent.click(link);
    expect(await screen.findByText('partner page')).toBeInTheDocument();
    expect(link).toHaveClass('active');
  });

  it('hides the Shared nav link without incoming shares', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()), '/api/v1/sharing/incoming': () => jsonResponse([]) })));
    await screen.findByRole('button', { name: 'alice' });
    await waitFor(() => expect(screen.queryByRole('link', { name: 'Shared' })).not.toBeInTheDocument());
  });

  it('opens the sharing page from the menu', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) })));
    await userEvent.click(await screen.findByRole('button', { name: 'alice' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Sharing' }));
    expect(await screen.findByText('sharing page')).toBeInTheDocument();
  });

  it('navigates to the info page from the menu', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) })));

    await userEvent.click(await screen.findByRole('button', { name: 'alice' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Info' }));
    expect(await screen.findByText('info page')).toBeInTheDocument();
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
  });

  it('logs out through the API and goes to /login', async () => {
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/auth/logout': () => new Response(null, { status: 204 }),
      }),
    );
    renderShell(fetchMock);

    await userEvent.click(await screen.findByRole('button', { name: 'alice' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Log out' }));

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/v1/auth/logout', expect.objectContaining({ method: 'POST' })));
    expect(await screen.findByText('login page')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'alice' })).not.toBeInTheDocument();
  });
});

describe('Shell uploads', () => {
  it('opens the upload dialog from the top bar button', async () => {
    renderShell(vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()) })));
    await screen.findByRole('button', { name: 'alice' });
    expect(screen.queryByRole('dialog', { name: 'Upload' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Upload' }));
    const dialog = screen.getByRole('dialog', { name: 'Upload' });
    expect(within(dialog).getByLabelText('Choose files')).toHaveAttribute('accept', expect.stringContaining('image/*,video/*,.nef'));
    expect(within(dialog).getByLabelText('Choose files')).toHaveAttribute('multiple');

    await userEvent.click(within(dialog).getByRole('button', { name: 'Close' }));
    expect(screen.queryByRole('dialog', { name: 'Upload' })).not.toBeInTheDocument();
  });
});

describe('Show hidden toggle', () => {
  const visible = makeAsset({ id: 'a', fileName: 'a.jpg', takenAtLocal: '2026-05-02T10:00:00' });
  const secret = makeAsset({ id: 'h', fileName: 'h.jpg', hidden: true, takenAtLocal: '2026-05-02T09:00:00' });
  const feed = (url = '') => jsonResponse({ items: url.includes('includeHidden=true') ? [visible, secret] : [visible], nextCursor: null });
  const toggle = () => screen.getByRole('button', { name: 'Show hidden' });
  const storedOn = () => localStorage.getItem(showHiddenKey('user-1'));
  const pinDialog = () => screen.queryByRole('dialog', { name: 'Show hidden items' });

  /** Renders the Shell around the timeline; returns the requests made so far. */
  function renderTimeline(handlers: Parameters<typeof mockFetch>[0] = {}) {
    const fetchMock = vi.fn(
      mockFetch({ '/api/v1/me': () => jsonResponse(makeUser()), '/api/v1/assets': (_, url) => feed(url), ...handlers }),
    );
    const view = renderShell(fetchMock, <TimelinePage />);
    const requests = () =>
      fetchMock.mock.calls.map(([input, init]) => ({ url: String(input), method: init?.method ?? 'GET', headers: (init?.headers ?? {}) as Record<string, string> }));
    return { view, requests, feedUrls: () => requests().map((r) => r.url).filter((url) => url.startsWith('/api/v1/assets?')) };
  }

  async function enterPin(pin: string) {
    const dialog = pinDialog();
    expect(dialog).not.toBeNull();
    await userEvent.type(within(dialog as HTMLElement).getByLabelText('PIN'), `${pin}{Enter}`);
  }

  it('sits in the top bar, is off by default and lists without hidden items or the header', async () => {
    const { requests, feedUrls } = renderTimeline();

    expect(await screen.findAllByTestId('asset-tile')).toHaveLength(1);
    expect(document.querySelector('.topbar')).toContainElement(toggle());
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
    expect(feedUrls()).toEqual(['/api/v1/assets?limit=200']);
    expect(requests().every((r) => r.headers['X-Show-Hidden'] === undefined)).toBe(true);
    expect(screen.queryByLabelText('Hidden')).not.toBeInTheDocument();
  });

  it('without a PIN switches on and off directly, with includeHidden=true while on and no server calls', async () => {
    const { requests, feedUrls } = renderTimeline();
    await screen.findAllByTestId('asset-tile');

    await userEvent.click(toggle());
    expect(pinDialog()).toBeNull();
    expect(toggle()).toHaveAttribute('aria-pressed', 'true');
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
    expect(feedUrls().at(-1)).toBe('/api/v1/assets?limit=200&includeHidden=true');
    expect(within(screen.getByRole('button', { name: 'h.jpg' })).getByLabelText('Hidden')).toBeInTheDocument();
    expect(storedOn()).toBe('true');

    await userEvent.click(toggle());
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
    // The cached plain list is still fresh, so no refetch is needed.
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(1));
    expect(storedOn()).toBeNull();
    expect(screen.queryByText('Hidden items hidden again')).not.toBeInTheDocument();
    // The origin filter asks for the libraries; nothing else under /me/ (no PIN calls).
    expect(requests().filter((r) => r.url.startsWith('/api/v1/me/') && r.url !== '/api/v1/me/libraries')).toEqual([]);
    expect(requests().every((r) => r.headers['X-Show-Hidden'] === undefined)).toBe(true);
  });

  it('with a PIN asks for it when switching on, rejects a wrong one and never asks when switching off', async () => {
    await localPin.set('user-1', '2468');
    const { feedUrls } = renderTimeline();
    await screen.findAllByTestId('asset-tile');

    await userEvent.click(toggle());
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
    await enterPin('1111');
    expect(await screen.findByRole('alert')).toHaveTextContent('Wrong PIN (4 more before a lockout)');
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
    expect(feedUrls().some((url) => url.includes('includeHidden'))).toBe(false);

    await enterPin('2468');
    await waitFor(() => expect(pinDialog()).toBeNull());
    expect(toggle()).toHaveAttribute('aria-pressed', 'true');
    await waitFor(() => expect(screen.getAllByLabelText('Hidden')).toHaveLength(1));
    expect(feedUrls().at(-1)).toContain('includeHidden=true');

    await userEvent.click(toggle());
    expect(pinDialog()).toBeNull();
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');

    // Cancel keeps it off.
    await userEvent.click(toggle());
    await userEvent.click(within(pinDialog() as HTMLElement).getByRole('button', { name: 'Cancel' }));
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
  });

  it('locks PIN entry for 30 s after 5 wrong PINs, even for the right one', async () => {
    await localPin.set('user-1', '2468');
    renderTimeline();
    await screen.findAllByTestId('asset-tile');
    await userEvent.click(toggle());

    for (let i = 0; i < 5; i++) await enterPin('0000');
    expect(await screen.findByRole('alert')).toHaveTextContent(/Too many wrong PINs\. Try again in (29|30) s\./);
    await enterPin('2468');
    expect(await screen.findByRole('alert')).toHaveTextContent('Too many wrong PINs');
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
    expect(localStorage.getItem(attemptsKey('user-1'))).toContain('"failures":5');

    // Reopening shows the lockout right away.
    await userEvent.click(within(pinDialog() as HTMLElement).getByRole('button', { name: 'Cancel' }));
    await userEvent.click(toggle());
    expect(within(pinDialog() as HTMLElement).getByRole('alert')).toHaveTextContent('Too many wrong PINs');
  });

  it('survives a reload and lists with hidden items from the first request', async () => {
    const first = renderTimeline();
    await screen.findAllByTestId('asset-tile');
    await userEvent.click(toggle());
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
    first.view.unmount();

    const second = renderTimeline();
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));
    expect(toggle()).toHaveAttribute('aria-pressed', 'true');
    expect(second.feedUrls()).toEqual(['/api/v1/assets?limit=200&includeHidden=true']);
  });

  it('is kept per user: another user starts off', async () => {
    localStorage.setItem(showHiddenKey('user-1'), 'true');
    renderTimeline({ '/api/v1/me': () => jsonResponse(makeUser({ id: 'user-2', username: 'bob' })) });
    await screen.findAllByTestId('asset-tile');
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
  });

  it('never switches off by itself: hours of idle time and failing requests leave it on', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      localStorage.setItem(showHiddenKey('user-1'), 'true');
      let fail = false;
      renderTimeline({ '/api/v1/assets': (_, url) => (fail ? jsonResponse({ error: 'FORBIDDEN', message: 'nope' }, 403) : feed(url)) });
      await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));

      for (let hour = 0; hour < 6; hour++) act(() => vi.advanceTimersByTime(60 * 60_000));
      fail = true;
      fireEvent(window, new Event('focus'));
      act(() => vi.advanceTimersByTime(24 * 60 * 60_000));

      expect(toggle()).toHaveAttribute('aria-pressed', 'true');
      expect(storedOn()).toBe('true');
      expect(screen.queryByText('Hidden items hidden again')).not.toBeInTheDocument();
    } finally {
      vi.useRealTimers();
    }
  });

  it('follows switches made in another tab', async () => {
    renderTimeline();
    await screen.findAllByTestId('asset-tile');

    localStorage.setItem(showHiddenKey('user-1'), 'true');
    act(() => window.dispatchEvent(new StorageEvent('storage', { key: showHiddenKey('user-1') })));
    expect(toggle()).toHaveAttribute('aria-pressed', 'true');
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));

    localStorage.removeItem(showHiddenKey('user-1'));
    act(() => window.dispatchEvent(new StorageEvent('storage', { key: showHiddenKey('user-1') })));
    expect(toggle()).toHaveAttribute('aria-pressed', 'false');
  });

  it('logging out wipes this user’s PIN, lockout and toggle, but not other users’', async () => {
    await localPin.set('user-1', '2468');
    await localPin.set('user-2', '1357');
    localStorage.setItem(attemptsKey('user-1'), JSON.stringify({ failures: 2, lockedUntil: 0 }));
    localStorage.setItem(showHiddenKey('user-1'), 'true');
    renderTimeline({ '/api/v1/auth/logout': () => new Response(null, { status: 204 }) });
    await waitFor(() => expect(screen.getAllByTestId('asset-tile')).toHaveLength(2));

    await userEvent.click(screen.getByRole('button', { name: 'alice' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Log out' }));

    expect(await screen.findByText('login page')).toBeInTheDocument();
    for (const key of [pinKey('user-1'), attemptsKey('user-1'), showHiddenKey('user-1')]) expect(localStorage.getItem(key)).toBeNull();
    expect(localPin.hasPin('user-2')).toBe(true);
  });
});
