import { beforeEach, describe, expect, it, vi } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { render } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ToastProvider } from './Toast';
import { UploadDialog } from './UploadDialog';
import { UploadProvider } from '../upload/UploadContext';
import { UploadQueue } from '../upload/queue';
import { makeAsset } from '../test/fixtures';
import { FakeXhr } from '../test/fakeXhr';

function renderDialog(queue: UploadQueue, albumId: string | null = null) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const onClose = vi.fn();
  render(
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <UploadProvider queue={queue}>
          <UploadDialog open onClose={onClose} albumId={albumId} />
        </UploadProvider>
      </ToastProvider>
    </QueryClientProvider>,
  );
  return onClose;
}

describe('UploadDialog', () => {
  beforeEach(() => FakeXhr.install());

  it('renders queue rows with their states, cancels one and clears finished ones', async () => {
    const queue = new UploadQueue();
    renderDialog(queue);
    expect(screen.getByRole('dialog', { name: 'Upload' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Clear finished' })).toBeDisabled();

    await userEvent.upload(screen.getByLabelText('Choose files'), [
      new File(['a'], 'a.jpg', { type: 'image/jpeg' }),
      new File(['b'], 'b.mp4', { type: 'video/mp4' }),
      new File(['c'], 'c.jpg', { type: 'image/jpeg' }),
      new File(['d'], 'd.jpg', { type: 'image/jpeg' }),
    ]);
    const rows = await screen.findAllByTestId('upload-row');
    expect(rows).toHaveLength(4);
    expect(rows[3]).toHaveTextContent('Waiting');

    const first = await FakeXhr.sent('a.jpg');
    first.progress(42, 100);
    expect(await within(rows[0] as HTMLElement).findByText('Uploading 42%')).toBeInTheDocument();
    expect(within(rows[0] as HTMLElement).getByRole('progressbar')).toHaveAttribute('aria-valuenow', '42');

    first.respond(201, makeAsset({ id: 'a' }));
    (await FakeXhr.sent('b.mp4')).respond(200, makeAsset({ id: 'b' }));
    (await FakeXhr.sent('c.jpg')).respond(410, makeAsset({ id: 'c', status: 'DELETED' }));
    expect(await within(rows[0] as HTMLElement).findByText('Stored')).toBeInTheDocument();
    expect(await within(rows[1] as HTMLElement).findByText('Already present')).toBeInTheDocument();
    expect(await within(rows[2] as HTMLElement).findByText('Deleted earlier on the server, skipped')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Cancel d.jpg' }));
    expect(within(rows[3] as HTMLElement).getByText('Cancelled')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Cancel / })).not.toBeInTheDocument();
    expect(await screen.findByText('1 uploaded, 1 already present, 1 deleted earlier')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Clear finished' }));
    expect(screen.queryAllByTestId('upload-row')).toHaveLength(0);
  });

  it('shows the API message for a failed upload and the album hint', async () => {
    const queue = new UploadQueue();
    renderDialog(queue, 'album-1');
    expect(screen.getByText('Uploads will be added to this album.')).toBeInTheDocument();

    await userEvent.upload(screen.getByLabelText('Choose files'), new File(['a'], 'a.jpg', { type: 'image/jpeg' }));
    (await FakeXhr.sent('a.jpg')).respond(400, { error: 'BAD_REQUEST', message: 'Checksum mismatch' });
    expect(await screen.findByText('Failed: Checksum mismatch')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByText('0 uploaded, 1 failed')).toBeInTheDocument());
  });
});
