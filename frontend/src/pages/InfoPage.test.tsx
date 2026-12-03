import { describe, expect, it, vi } from 'vitest';
import { screen, within } from '@testing-library/react';
import { InfoPage } from './InfoPage';
import { jsonResponse, makeStats, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

describe('InfoPage', () => {
  it('shows host connection, figures and libraries', async () => {
    const stats = makeStats({
      libraries: [
        { id: 'lib-1', name: 'NAS photos', path: '/srv/photos/alice', fileCount: 42, lastScanFinishedAt: '2026-10-21T08:05:00Z', lastScanError: null },
        { id: 'lib-2', name: 'Broken one', path: '/srv/broken', fileCount: 0, lastScanFinishedAt: null, lastScanError: 'Permission denied' },
      ],
    });
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser({ admin: true })),
          '/api/v1/me/stats': () => jsonResponse(stats),
          '/actuator/health': () => jsonResponse({ status: 'UP' }),
        }),
      ),
    );

    renderPage(<InfoPage />, '/info');

    const host = await screen.findByRole('region', { name: 'Host connection' });
    expect(host).toHaveTextContent(window.location.origin);
    expect(await within(host).findByText('Connected')).toBeInTheDocument();
    expect(host).toHaveTextContent('alice');
    expect(host).toHaveTextContent('admin');

    const library = screen.getByRole('region', { name: 'Library' });
    expect(await within(library).findByText('1,200')).toBeInTheDocument();
    expect(library).toHaveTextContent('34');
    expect(library).toHaveTextContent('5');
    expect(library).toHaveTextContent('1.4 GB');
    expect(library).toHaveTextContent('6.5 GB');
    expect(library).toHaveTextContent('25 GB free of 100 GB');
    expect(within(library).getByRole('meter')).toHaveAttribute('aria-valuenow', '75');

    const section = screen.getByRole('region', { name: 'Read-only libraries' });
    const [nas, broken] = (await within(section).findAllByRole('row')).slice(1);
    expect(nas).toHaveTextContent('NAS photos');
    expect(nas).toHaveTextContent('/srv/photos/alice');
    expect(nas).toHaveTextContent('42');
    expect(nas).toHaveTextContent('21 Oct 2026');
    expect(broken).toHaveTextContent('never');
    expect(broken).toHaveTextContent('Permission denied');
  });

  it('shows Unreachable when health is not UP and an empty library state', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/me/stats': () => jsonResponse(makeStats({ storageTotalBytes: 0, storageFreeBytes: 0 })),
          '/actuator/health': () => jsonResponse({ status: 'DOWN' }, 503),
        }),
      ),
    );

    renderPage(<InfoPage />, '/info');

    const host = await screen.findByRole('region', { name: 'Host connection' });
    expect(await within(host).findByText('Unreachable')).toBeInTheDocument();
    expect(host).toHaveTextContent('user');
    expect(await screen.findByText('No read-only libraries.')).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Library' })).toHaveTextContent('unavailable');
  });

  it('shows an error block when stats fail', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        mockFetch({
          '/api/v1/me': () => jsonResponse(makeUser()),
          '/api/v1/me/stats': () => jsonResponse({ error: 'INTERNAL', message: 'boom' }, 500),
          '/actuator/health': () => jsonResponse({ status: 'UP' }),
        }),
      ),
    );

    renderPage(<InfoPage />, '/info');
    const alerts = await screen.findAllByRole('alert');
    expect(alerts[0]).toHaveTextContent('boom');
  });
});
