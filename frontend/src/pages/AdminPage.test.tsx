import { describe, expect, it, onTestFinished, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AdminPage } from './AdminPage';
import { App } from '../App';
import type { Job, LibraryIssue } from '../api/types';
import { jsonResponse, makeJob, makeLibrary, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const admin = makeUser({ id: 'user-0', username: 'admin', displayName: 'Admin', admin: true });
const alice = makeUser();

describe('AdminPage', () => {
  it('renders libraries with owner, count, scan time and status', async () => {
    const libraries = [
      makeLibrary(),
      makeLibrary({ id: 'lib-2', name: 'Scanning one', scanning: true, lastScanFinishedAt: null, fileCount: 0 }),
      makeLibrary({ id: 'lib-3', name: 'Broken one', lastScanError: 'Permission denied' }),
    ];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(admin),
          '/api/v1/admin/users': () => jsonResponse([admin, alice]),
          '/api/v1/admin/libraries': () => jsonResponse(libraries),
        }),
      ),
    );

    renderPage(<AdminPage />, '/admin');

    const section = await screen.findByRole('region', { name: 'Libraries' });
    const [nas, scanning, broken] = (await within(section).findAllByRole('row')).slice(1);
    expect(nas).toHaveTextContent('NAS photos');
    expect(nas).toHaveTextContent('alice');
    expect(nas).toHaveTextContent('/srv/photos/alice');
    expect(nas).toHaveTextContent('42');
    expect(nas).toHaveTextContent('ok');
    expect(screen.getByRole('button', { name: 'Rescan NAS photos' })).toBeEnabled();
    expect(scanning).toHaveTextContent('never');
    expect(scanning).toHaveTextContent('scanning');
    expect(screen.getByRole('button', { name: 'Rescan Scanning one' })).toBeDisabled();
    expect(broken).toHaveTextContent('Permission denied');
  });

  it('submits the create form and shows API errors verbatim', async () => {
    const created = makeLibrary({ id: 'lib-9', name: 'Archive', path: '/srv/archive', ownerId: alice.id, scanning: true });
    let attempt = 0;
    const fetchMock = vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(admin),
        '/api/v1/admin/users': () => jsonResponse([admin, alice]),
        '/api/v1/admin/libraries': (init) => {
          if (init?.method !== 'POST') return jsonResponse(attempt >= 2 ? [created] : []);
          attempt += 1;
          return attempt === 1
            ? jsonResponse({ error: 'CONFLICT', message: 'Path overlaps library "NAS photos"' }, 409)
            : jsonResponse(created, 201);
        },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    renderPage(<AdminPage />, '/admin');

    const form = await screen.findByRole('form', { name: 'Add library' });
    await waitFor(() => expect(within(form).getByRole('option', { name: 'alice' })).toBeInTheDocument());
    await userEvent.selectOptions(within(form).getByLabelText('Owner'), alice.id);
    await userEvent.type(within(form).getByLabelText('Name'), 'Archive');
    await userEvent.type(within(form).getByLabelText('Absolute path on the server'), '/srv/archive');
    await userEvent.click(within(form).getByRole('button', { name: 'Add library' }));

    expect(await within(form).findByRole('alert')).toHaveTextContent('Path overlaps library "NAS photos"');
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/admin/libraries',
      expect.objectContaining({ method: 'POST', body: JSON.stringify({ ownerId: alice.id, name: 'Archive', path: '/srv/archive' }) }),
    );

    await userEvent.click(within(form).getByRole('button', { name: 'Add library' }));
    const section = screen.getByRole('region', { name: 'Libraries' });
    await waitFor(() => expect(within(section).getByText('Archive')).toBeInTheDocument());
    expect(within(form).queryByRole('alert')).not.toBeInTheDocument();
    expect(within(form).getByLabelText('Name')).toHaveValue('');
  });

  describe('re-reading capture dates', () => {
    function stubReread(handlers: Parameters<typeof mockFetch>[0] = {}) {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(admin),
          '/api/v1/admin/users': () => jsonResponse([admin, alice]),
          '/api/v1/admin/libraries': () => jsonResponse([makeLibrary()]),
          ...handlers,
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      return fetchMock;
    }

    it('queues a re-read for one library', async () => {
      const fetchMock = stubReread({ '/api/v1/admin/libraries/lib-1/reread-dates': () => new Response(null, { status: 202 }) });
      renderPage(<AdminPage />, '/admin');

      await userEvent.click(await screen.findByRole('button', { name: 'Re-read dates of NAS photos' }));

      expect(await screen.findByText('Re-reading capture dates of NAS photos')).toBeInTheDocument();
      expect(fetchMock).toHaveBeenCalledWith('/api/v1/admin/libraries/lib-1/reread-dates', expect.objectContaining({ method: 'POST' }));
    });

    it('shows the error when the library is gone', async () => {
      stubReread({
        '/api/v1/admin/libraries/lib-1/reread-dates': () => jsonResponse({ error: 'NOT_FOUND', message: 'Library not found' }, 404),
      });
      renderPage(<AdminPage />, '/admin');

      await userEvent.click(await screen.findByRole('button', { name: 'Re-read dates of NAS photos' }));

      expect(await screen.findByText('Library not found')).toBeInTheDocument();
      expect(screen.queryByText('Re-reading capture dates of NAS photos')).not.toBeInTheDocument();
    });

    it('queues a re-read for all uploads', async () => {
      const fetchMock = stubReread({ '/api/v1/admin/assets/reread-dates': () => new Response(null, { status: 202 }) });
      renderPage(<AdminPage />, '/admin');

      const section = await screen.findByRole('region', { name: 'Maintenance' });
      await userEvent.click(within(section).getByRole('button', { name: 'Re-read dates of uploads' }));

      expect(await screen.findByText('Re-reading capture dates of uploads')).toBeInTheDocument();
      expect(fetchMock).toHaveBeenCalledWith('/api/v1/admin/assets/reread-dates', expect.objectContaining({ method: 'POST' }));
    });
  });

  it('lists the server jobs and refreshes them when a rescan is queued', async () => {
    let jobs: Job[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(admin),
          '/api/v1/admin/users': () => jsonResponse([admin, alice]),
          '/api/v1/admin/libraries': () => jsonResponse([makeLibrary()]),
          '/api/v1/admin/jobs': () => jsonResponse(jobs),
          '/api/v1/admin/libraries/lib-1/scan': () => {
            jobs = [makeJob({ state: 'SCHEDULED', startedAt: null, finishedAt: null })];
            return new Response(null, { status: 202 });
          },
        }),
      ),
    );
    renderPage(<AdminPage />, '/admin');

    const section = await screen.findByRole('region', { name: 'Jobs' });
    expect(await within(section).findByText('No jobs yet.')).toBeInTheDocument();

    await userEvent.click(await screen.findByRole('button', { name: 'Rescan NAS photos' }));

    const row = (await within(section).findByText('Scan library NAS photos')).closest('tr');
    expect(row).toHaveTextContent('Scheduled');
  });

  describe('scan log', () => {
    const issues: LibraryIssue[] = [
      { kind: 'ERROR', path: '/srv/photos/alice/locked.jpg', message: 'Permission denied: /srv/photos/alice/locked.jpg', occurredAt: '2026-10-21T08:01:00Z' },
      { kind: 'ERROR', path: '/srv/photos/alice/broken.nef', message: 'Unreadable RAW file', occurredAt: '2026-10-21T08:02:00Z' },
      { kind: 'DUPLICATE', path: '/srv/photos/alice/copy.jpg', message: 'Same content as upload IMG_0001.jpg', occurredAt: '2026-10-21T08:03:00Z' },
    ];

    function stubLibraries() {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(admin),
          '/api/v1/admin/users': () => jsonResponse([admin, alice]),
          '/api/v1/admin/libraries': () => jsonResponse([makeLibrary({ errorCount: 2, duplicateCount: 1 }), makeLibrary({ id: 'lib-2', name: 'Clean' })]),
          '/api/v1/admin/libraries/lib-1/issues': () => jsonResponse(issues),
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      return fetchMock;
    }

    it('shows issue counts next to the status and lists the log with a kind filter', async () => {
      stubLibraries();
      renderPage(<AdminPage />, '/admin');

      const section = await screen.findByRole('region', { name: 'Libraries' });
      const [nas, clean] = (await within(section).findAllByRole('row')).slice(1);
      expect(nas).toHaveTextContent('ok · 2 errors · 1 duplicate');
      expect(clean).not.toHaveTextContent('error');

      await userEvent.click(screen.getByRole('button', { name: 'View log of NAS photos' }));
      const dialog = screen.getByRole('dialog', { name: 'Scan log: NAS photos' });
      const table = await within(dialog).findByRole('table', { name: 'Scan issues' });
      const rows = within(table).getAllByRole('row').slice(1);
      expect(rows).toHaveLength(3);
      expect(rows[0]).toHaveTextContent('Error');
      expect(rows[0]).toHaveTextContent('/srv/photos/alice/locked.jpg');
      expect(rows[0]).toHaveTextContent('Permission denied');
      expect(rows[0]).toHaveTextContent('21 Oct 2026');
      expect(rows[2]).toHaveTextContent('Duplicate');
      expect(rows[2]).toHaveTextContent('Same content as upload IMG_0001.jpg');

      await userEvent.click(within(dialog).getByRole('button', { name: 'Errors (2)' }));
      expect(within(table).getAllByRole('row').slice(1)).toHaveLength(2);
      expect(within(dialog).queryByText('/srv/photos/alice/copy.jpg')).not.toBeInTheDocument();

      await userEvent.click(within(dialog).getByRole('button', { name: 'Duplicates (1)' }));
      const duplicates = within(within(dialog).getByRole('table', { name: 'Scan issues' })).getAllByRole('row').slice(1);
      expect(duplicates).toHaveLength(1);
      expect(duplicates[0]).toHaveTextContent('/srv/photos/alice/copy.jpg');

      await userEvent.click(within(dialog).getByRole('button', { name: 'Close' }));
      expect(screen.queryByRole('dialog', { name: 'Scan log: NAS photos' })).not.toBeInTheDocument();
    });

    it('copies the filtered log as plain text lines', async () => {
      stubLibraries();
      const writeText = vi.fn(() => Promise.resolve());
      Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
      onTestFinished(() => {
        Reflect.deleteProperty(navigator, 'clipboard');
      });
      renderPage(<AdminPage />, '/admin');

      await userEvent.click(await screen.findByRole('button', { name: 'View log of NAS photos' }));
      const dialog = screen.getByRole('dialog', { name: 'Scan log: NAS photos' });
      await within(dialog).findByRole('table', { name: 'Scan issues' });
      await userEvent.click(within(dialog).getByRole('button', { name: 'Errors (2)' }));
      fireEvent.click(within(dialog).getByRole('button', { name: 'Copy as text' }));

      await waitFor(() =>
        expect(writeText).toHaveBeenCalledWith(
          '2026-10-21T08:01:00Z\tERROR\t/srv/photos/alice/locked.jpg\tPermission denied: /srv/photos/alice/locked.jpg\n' +
            '2026-10-21T08:02:00Z\tERROR\t/srv/photos/alice/broken.nef\tUnreadable RAW file',
        ),
      );
      expect(await screen.findByText('Copied 2 lines')).toBeInTheDocument();
    });
  });

  describe('editing users', () => {
    function stubUsers(handlers: Parameters<typeof mockFetch>[0] = {}, me = admin) {
      const fetchMock = vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(me),
          '/api/v1/admin/users': () => jsonResponse([admin, alice]),
          '/api/v1/admin/libraries': () => jsonResponse([]),
          ...handlers,
        }),
      );
      vi.stubGlobal('fetch', fetchMock);
      return fetchMock;
    }

    async function openEdit(username: string) {
      await userEvent.click(await screen.findByRole('button', { name: `Edit ${username}` }));
      return screen.getByRole('dialog', { name: `Edit user ${username}` });
    }

    it('prefills the dialog, submits the body and updates the row', async () => {
      const fetchMock = stubUsers({
        '/api/v1/admin/users/user-1': (init) => jsonResponse({ ...alice, ...(JSON.parse(String(init?.body)) as object) }),
      });
      renderPage(<AdminPage />, '/admin');

      const dialog = await openEdit('alice');
      expect(within(dialog).getByLabelText('Username')).toHaveValue('alice');
      expect(within(dialog).getByLabelText('Display name')).toHaveValue('Alice');
      const adminBox = within(dialog).getByLabelText('Administrator');
      expect(adminBox).not.toBeChecked();
      expect(adminBox).toBeEnabled();

      await userEvent.clear(within(dialog).getByLabelText('Display name'));
      await userEvent.type(within(dialog).getByLabelText('Display name'), 'Alice Liddell');
      await userEvent.click(adminBox);
      await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }));

      expect(fetchMock).toHaveBeenCalledWith(
        '/api/v1/admin/users/user-1',
        expect.objectContaining({ method: 'PUT', body: JSON.stringify({ username: 'alice', displayName: 'Alice Liddell', admin: true }) }),
      );
      const row = (await screen.findByText('Alice Liddell')).closest('tr');
      expect(row).toHaveTextContent('admin');
      expect(screen.queryByRole('dialog', { name: 'Edit user alice' })).not.toBeInTheDocument();
    });

    it('validates the username and shows a 409 verbatim', async () => {
      const fetchMock = stubUsers({
        '/api/v1/admin/users/user-1': () => jsonResponse({ error: 'CONFLICT', message: 'Username bob is already taken' }, 409),
      });
      renderPage(<AdminPage />, '/admin');

      const dialog = await openEdit('alice');
      const username = within(dialog).getByLabelText('Username');
      await userEvent.clear(username);
      await userEvent.type(username, 'bad name');
      await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }));
      expect(within(dialog).getByRole('alert')).toHaveTextContent('Username must be 1 to 64 characters');
      expect(fetchMock).not.toHaveBeenCalledWith('/api/v1/admin/users/user-1', expect.anything());

      await userEvent.clear(username);
      await userEvent.type(username, 'bob');
      await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }));
      await waitFor(() => expect(within(dialog).getByRole('alert')).toHaveTextContent('Username bob is already taken'));
      expect(screen.getByRole('dialog', { name: 'Edit user alice' })).toBeInTheDocument();
    });

    it('disables the admin checkbox on your own account', async () => {
      stubUsers();
      renderPage(<AdminPage />, '/admin');

      const dialog = await openEdit('admin');
      const adminBox = within(dialog).getByLabelText('Administrator');
      expect(adminBox).toBeChecked();
      expect(adminBox).toBeDisabled();
      expect(within(dialog).getByText('You cannot remove your own admin role.')).toBeInTheDocument();
    });

    it('validates a password reset and calls the endpoint after confirming', async () => {
      const fetchMock = stubUsers({ '/api/v1/admin/users/user-1/password': () => new Response(null, { status: 204 }) });
      renderPage(<AdminPage />, '/admin');

      const dialog = await openEdit('alice');
      await userEvent.type(within(dialog).getByLabelText('New password'), 'correct horse');
      await userEvent.type(within(dialog).getByLabelText('Repeat new password'), 'correct house');
      await userEvent.click(within(dialog).getByRole('button', { name: 'Reset password' }));
      expect(within(dialog).getByRole('alert')).toHaveTextContent('Passwords do not match');
      expect(screen.queryByRole('dialog', { name: 'Reset password for alice?' })).not.toBeInTheDocument();

      await userEvent.clear(within(dialog).getByLabelText('Repeat new password'));
      await userEvent.type(within(dialog).getByLabelText('Repeat new password'), 'correct horse');
      await userEvent.click(within(dialog).getByRole('button', { name: 'Reset password' }));
      const confirm = screen.getByRole('dialog', { name: 'Reset password for alice?' });
      expect(confirm).toHaveTextContent('signed out on all devices');
      expect(fetchMock).not.toHaveBeenCalledWith('/api/v1/admin/users/user-1/password', expect.anything());

      await userEvent.click(within(confirm).getByRole('button', { name: 'Reset password' }));
      expect(await screen.findByText('Password for alice reset')).toBeInTheDocument();
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/v1/admin/users/user-1/password',
        expect.objectContaining({ method: 'PUT', body: JSON.stringify({ newPassword: 'correct horse' }) }),
      );
      expect(within(dialog).getByLabelText('New password')).toHaveValue('');
    });

    it('sends an admin to the login page after resetting their own password', async () => {
      stubUsers({ '/api/v1/admin/users/user-0/password': () => new Response(null, { status: 204 }) });
      renderPage(<App />, '/admin');

      const dialog = await openEdit('admin');
      await userEvent.type(within(dialog).getByLabelText('New password'), 'correct horse');
      await userEvent.type(within(dialog).getByLabelText('Repeat new password'), 'correct horse');
      await userEvent.click(within(dialog).getByRole('button', { name: 'Reset password' }));
      const confirm = screen.getByRole('dialog', { name: 'Reset password for admin?' });
      expect(confirm).toHaveTextContent('including this one');
      await userEvent.click(within(confirm).getByRole('button', { name: 'Reset password' }));

      expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument();
      expect(screen.getByText('Password reset. Sign in with the new password.')).toBeInTheDocument();
    });
  });
});
