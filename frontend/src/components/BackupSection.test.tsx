import { describe, expect, it, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { BackupSection } from './BackupSection';
import type { Backup, BackupSettings, BackupSnapshot } from '../api/types';
import { jsonResponse, makeBackup, makeLibrary, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const admin = makeUser({ id: 'user-0', username: 'admin', displayName: 'Admin', admin: true });
const KEY = 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIEexample smegshots-backup';
const snapshot: BackupSnapshot = { id: '1a2b3c4d5e6f7a8b', time: '2026-11-27T02:00:01Z', paths: ['/data'], files: 1234, bytes: 5 * 1024 ** 3, bytesAdded: 1024 ** 2 };

type Handlers = Parameters<typeof mockFetch>[0];

function stub(backup: () => Backup, extra: Handlers = {}) {
  const fetchMock = vi.fn(
    mockFetch({
      '/api/v1/me': () => jsonResponse(admin),
      '/api/v1/admin/backup': () => jsonResponse(backup()),
      '/api/v1/admin/backup/ssh-key': () => jsonResponse({ publicKey: KEY }),
      '/api/v1/admin/backup/snapshots': () => jsonResponse([snapshot]),
      '/api/v1/admin/libraries': () => jsonResponse([makeLibrary()]),
      ...extra,
    }),
  );
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

const bodyOf = (init?: RequestInit) => JSON.parse(String(init?.body)) as BackupSettings;

describe('BackupSection', () => {
  it('offers the setup form with the server key while nothing is saved', async () => {
    stub(() => makeBackup({ settings: null }));

    renderPage(<BackupSection />, '/admin');

    const section = await screen.findByRole('region', { name: 'Backup' });
    expect(await within(section).findByText('No backup is set up yet. Fill in the settings and save them.')).toBeInTheDocument();
    expect(within(section).getByText('restic 0.18.1 on the server.')).toBeInTheDocument();
    expect(within(section).queryByRole('button', { name: 'Back up now' })).not.toBeInTheDocument();
    expect(within(section).getByLabelText('Port')).toHaveValue(23);
    expect(within(section).getByLabelText('Encryption password')).toBeRequired();
    expect(await within(section).findByLabelText('Public SSH key of the server')).toHaveTextContent(KEY);
    expect(within(section).getByRole('checkbox', { name: /NAS photos/ })).not.toBeChecked();
  });

  it('warns when restic is missing on the server', async () => {
    stub(() => makeBackup({ status: { resticVersion: null } }));

    renderPage(<BackupSection />, '/admin');

    expect(await screen.findByRole('alert')).toHaveTextContent('restic cannot be run on the server');
    expect(screen.getByRole('button', { name: 'Back up now' })).toBeDisabled();
  });

  it('saves a storage box destination with a generated password and the chosen library', async () => {
    let saved: BackupSettings | null = null;
    stub(() => makeBackup({ settings: null }), {
      '/api/v1/admin/backup': (init) => {
        if (init?.method !== 'PUT') return jsonResponse(makeBackup({ settings: null }));
        saved = bodyOf(init);
        return jsonResponse(makeBackup());
      },
    });
    const user = userEvent.setup();

    renderPage(<BackupSection />, '/admin');

    await user.type(await screen.findByLabelText('Host'), 'u123456.your-storagebox.de');
    await user.type(screen.getByLabelText('User'), 'u123456');
    expect(screen.getByText(/ssh -p23 u123456@u123456\.your-storagebox\.de install-ssh-key/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Generate a password' }));
    const password = (screen.getByLabelText<HTMLInputElement>('Encryption password')).value;
    expect(password).toHaveLength(32);
    expect(screen.getByLabelText('Encryption password')).toHaveAttribute('type', 'text');
    await user.click(screen.getByRole('checkbox', { name: /NAS photos/ }));
    await user.click(screen.getByRole('button', { name: 'Saturday' }));
    await user.click(screen.getByRole('button', { name: 'Save backup settings' }));

    await waitFor(() => expect(saved).not.toBeNull());
    expect(saved).toMatchObject({
      destination: { type: 'SFTP', host: 'u123456.your-storagebox.de', port: 23, user: 'u123456', path: 'smegshots' },
      password,
      contents: { database: true, libraryIds: ['lib-1'] },
      schedule: { enabled: true, time: '03:00', days: ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SUNDAY'] },
    });
    // The saved state replaces the form, so the password is gone from the page.
    await waitFor(() => expect(screen.getByLabelText('Encryption password')).toHaveValue(''));
    expect(screen.getByLabelText('Encryption password')).not.toBeRequired();
    expect(await screen.findByRole('button', { name: 'Back up now' })).toBeEnabled();
  });

  it('shows the server explanation when saving is refused', async () => {
    stub(() => makeBackup(), {
      '/api/v1/admin/backup': (init) =>
        init?.method === 'PUT' ? jsonResponse({ error: 'BAD_REQUEST', message: 'The path is missing' }, 400) : jsonResponse(makeBackup()),
    });
    const user = userEvent.setup();

    renderPage(<BackupSection />, '/admin');

    await user.type(await screen.findByLabelText('Host'), 'x');
    // Actions work on what is saved.
    expect(screen.getByRole('button', { name: 'Back up now' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Save backup settings' }));

    expect(await screen.findByText('The path is missing')).toBeInTheDocument();
  });

  it('shows the fields of the chosen kind of storage and keeps a stored secret key optional', async () => {
    const s3 = makeBackup({ secretKeySet: true });
    if (s3.settings !== null) {
      s3.settings.destination = { ...s3.settings.destination, type: 'S3', host: null, port: null, user: null, endpoint: 's3.example', bucket: 'b', accessKey: 'KEYID' };
    }
    stub(() => s3);
    const user = userEvent.setup();

    renderPage(<BackupSection />, '/admin');

    expect(await screen.findByLabelText('Endpoint')).toHaveValue('s3.example');
    expect(screen.getByLabelText('Secret key')).not.toBeRequired();
    expect(screen.queryByLabelText('Host')).not.toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Kind of storage'), 'B2');
    // Another kind of storage needs its own secret.
    expect(screen.getByLabelText('Application key')).toBeRequired();
    await user.selectOptions(screen.getByLabelText('Kind of storage'), 'CUSTOM');
    expect(screen.getByLabelText('Repository, as restic takes it')).toBeRequired();
  });

  it('shows how the last runs went, the next run and the snapshots', async () => {
    stub(() =>
      makeBackup({
        status: {
          lastBackupFinishedAt: '2026-11-27T02:10:00Z',
          lastBackupOk: false,
          lastBackupMessage: 'Cannot reach the repository: connection refused',
          lastSuccessAt: '2026-11-26T02:10:00Z',
          lastCheckFinishedAt: '2026-11-22T02:30:00Z',
          lastCheckOk: true,
          lastCheckMessage: 'No errors found; structure checked',
          repositoryBytes: 2 * 1024 ** 4,
        },
      }),
    );

    renderPage(<BackupSection />, '/admin');

    const section = await screen.findByRole('region', { name: 'Backup' });
    expect(await within(section).findByText('Cannot reach the repository: connection refused')).toHaveClass('error-text');
    expect(within(section).getByText('Last successful backup')).toBeInTheDocument();
    expect(within(section).getByText('No errors found; structure checked')).toBeInTheDocument();
    expect(within(section).getByText('2.0 TB')).toBeInTheDocument();
    const row = (await within(section).findAllByRole('row'))[1];
    expect(row).toHaveTextContent('5.0 GB in 1,234 files');
    expect(row).toHaveTextContent('1.0 MB');
    expect(row).toHaveTextContent('1a2b3c4d');
  });

  it('starts a backup, shows its progress and cancels it', async () => {
    let running = false;
    const fetchMock = stub(
      () =>
        makeBackup({
          status: {
            running: running
              ? { kind: 'BACKUP', phase: 'Uploading', startedAt: '2026-11-27T08:00:00Z', percent: 0.25, filesDone: 250, totalFiles: 1000, bytesDone: 1024 ** 3, totalBytes: 4 * 1024 ** 3, secondsRemaining: 125 }
              : null,
          },
        }),
      {
        '/api/v1/admin/backup/run': () => {
          running = true;
          return new Response(null, { status: 202 });
        },
        '/api/v1/admin/backup/cancel': () => {
          running = false;
          return new Response(null, { status: 204 });
        },
      },
    );
    const user = userEvent.setup();

    renderPage(<BackupSection />, '/admin');

    await user.click(await screen.findByRole('button', { name: 'Back up now' }));

    const status = await screen.findByRole('status', { name: 'Backup running' });
    expect(status).toHaveTextContent('Backup running: Uploading');
    expect(status).toHaveTextContent('1.0 GB of 4.0 GB · 250 of 1,000 files · about 2:05 left');
    expect(within(status).getByRole('progressbar')).toHaveAttribute('value', '0.25');
    expect(screen.getByRole('button', { name: 'Back up now' })).toBeDisabled();
    await user.click(within(status).getByRole('button', { name: 'Cancel' }));
    await waitFor(() => expect(screen.queryByRole('status', { name: 'Backup running' })).not.toBeInTheDocument());
    expect(fetchMock).toHaveBeenCalledWith('/api/v1/admin/backup/cancel', expect.objectContaining({ method: 'POST' }));
  });

  it('reports what the connection test found', async () => {
    stub(() => makeBackup(), {
      '/api/v1/admin/backup/test': () => jsonResponse({ ok: false, repositoryExists: true, message: 'There is a repository, but the encryption password does not open it.' }),
    });
    const user = userEvent.setup();

    renderPage(<BackupSection />, '/admin');

    await user.click(await screen.findByRole('button', { name: 'Test connection' }));

    expect(await screen.findByText('There is a repository, but the encryption password does not open it.')).toHaveClass('form-error');
  });
});
