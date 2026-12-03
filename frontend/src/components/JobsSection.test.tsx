import { describe, expect, it, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { JobsSection } from './JobsSection';
import { jsonResponse, makeJob, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const admin = makeUser({ id: 'user-0', username: 'admin', displayName: 'Admin', admin: true });

function stubJobs(jobs: () => Response) {
  const fetchMock = vi.fn(mockFetch({ '/api/v1/me': () => jsonResponse(admin), '/api/v1/admin/jobs': jobs }));
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

const running = makeJob({
  id: 'job-run',
  kind: 'LIBRARY_DATE_REREAD',
  title: 'Re-read dates of library NAS photos',
  state: 'RUNNING',
  finishedAt: null,
  done: 1234,
  total: 5000,
});
const queued = makeJob({ id: 'job-queued', title: 'Scan library Archive', state: 'SCHEDULED', startedAt: null, finishedAt: null });
const timed = makeJob({
  id: 'job-timed',
  kind: 'TRASH_PURGE',
  title: 'Purge expired trash',
  state: 'SCHEDULED',
  scheduledFor: '2026-10-21T09:00:00Z',
  startedAt: null,
  finishedAt: null,
});
const completed = makeJob({ id: 'job-ok', message: '42 files, 3 indexed, 0 duplicates, 0 removed, 0 failed' });
const failed = makeJob({ id: 'job-bad', title: 'Scan library Broken', state: 'FAILED', message: 'Scan stopped: Permission denied' });

describe('JobsSection', () => {
  it('lists running, scheduled, completed and failed jobs with progress and result', async () => {
    stubJobs(() => jsonResponse([running, queued, timed, completed, failed]));
    renderPage(<JobsSection />, '/admin');

    const section = await screen.findByRole('region', { name: 'Jobs' });
    const rows = (await within(section).findAllByRole('row')).slice(1);
    expect(rows).toHaveLength(5);
    const row = (index: number): HTMLElement => {
      const found = rows[index];
      if (found === undefined) throw new Error(`No row ${index}`);
      return found;
    };

    expect(rows[0]).toHaveTextContent('Re-read dates of library NAS photos');
    expect(rows[0]).toHaveTextContent('Running');
    expect(rows[0]).toHaveTextContent('1,234 of 5,000');
    expect(rows[0]).toHaveTextContent('started 21 Oct 2026');
    const bar = within(row(0)).getByRole('progressbar', { name: 'Progress of Re-read dates of library NAS photos' });
    expect(bar).toHaveAttribute('value', '1234');
    expect(bar).toHaveAttribute('max', '5000');

    expect(rows[1]).toHaveTextContent('Scheduled');
    expect(rows[1]).toHaveTextContent('waiting since 21 Oct 2026');
    expect(within(row(1)).queryByRole('progressbar')).not.toBeInTheDocument();
    expect(rows[2]).toHaveTextContent('Purge expired trash');
    expect(rows[2]).toHaveTextContent('due 21 Oct 2026');

    expect(rows[3]).toHaveTextContent('Completed');
    expect(rows[3]).toHaveTextContent('took 5:00');
    expect(rows[3]).toHaveTextContent('42 files, 3 indexed, 0 duplicates, 0 removed, 0 failed');
    expect(rows[4]).toHaveTextContent('Failed');
    expect(within(row(4)).getByText('Scan stopped: Permission denied')).toHaveClass('error-text');
  });

  it('filters by state and shows the counts', async () => {
    stubJobs(() => jsonResponse([running, queued, timed, completed, failed]));
    renderPage(<JobsSection />, '/admin');

    const filter = await screen.findByRole('group', { name: 'Job filter' });
    expect(within(filter).getByRole('button', { name: 'All (5)' })).toHaveAttribute('aria-pressed', 'true');
    expect(within(filter).getByRole('button', { name: 'Running (1)' })).toBeInTheDocument();
    expect(within(filter).getByRole('button', { name: 'Completed (1)' })).toBeInTheDocument();

    await userEvent.click(within(filter).getByRole('button', { name: 'Scheduled (2)' }));
    const scheduled = screen.getAllByRole('row').slice(1);
    expect(scheduled).toHaveLength(2);
    expect(scheduled[0]).toHaveTextContent('Scan library Archive');

    await userEvent.click(within(filter).getByRole('button', { name: 'Failed (1)' }));
    expect(screen.getAllByRole('row').slice(1)).toHaveLength(1);
    expect(screen.getByText('Scan library Broken')).toBeInTheDocument();
  });

  it('shows an unknown or outrun total as a plain count', async () => {
    stubJobs(() =>
      jsonResponse([
        makeJob({ id: 'a', title: 'Scan library New', state: 'RUNNING', finishedAt: null, done: 17, total: null }),
        makeJob({ id: 'b', title: 'Scan library Grown', state: 'RUNNING', finishedAt: null, done: 120, total: 100 }),
        makeJob({ id: 'c', title: 'Generate missing thumbnails', state: 'RUNNING', finishedAt: null }),
      ]),
    );
    renderPage(<JobsSection />, '/admin');

    const rows = (await screen.findAllByRole('row')).slice(1);
    expect(rows[0]).toHaveTextContent('17 so far');
    expect(rows[1]).toHaveTextContent('120 so far');
    for (const row of rows) {
      expect(within(row).getByRole('progressbar')).not.toHaveAttribute('value');
    }
  });

  it('says so when there are no jobs, or none in the chosen state', async () => {
    const fetchMock = stubJobs(() => jsonResponse([]));
    const { unmount } = renderPage(<JobsSection />, '/admin');
    expect(await screen.findByText('No jobs yet.')).toBeInTheDocument();
    unmount();

    fetchMock.mockImplementation(mockFetch({ '/api/v1/me': () => jsonResponse(admin), '/api/v1/admin/jobs': () => jsonResponse([completed]) }));
    renderPage(<JobsSection />, '/admin');
    await userEvent.click(await screen.findByRole('button', { name: 'Failed (0)' }));
    expect(screen.getByText('No jobs in this state.')).toBeInTheDocument();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });

  it('shows a load error and retries', async () => {
    let broken = true;
    stubJobs(() => (broken ? jsonResponse({ error: 'INTERNAL', message: 'Job list unavailable' }, 500) : jsonResponse([completed])));
    renderPage(<JobsSection />, '/admin');

    expect(await screen.findByText('Job list unavailable')).toBeInTheDocument();
    broken = false;
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    await waitFor(() => expect(screen.getByText('Scan library NAS photos')).toBeInTheDocument());
  });
});
