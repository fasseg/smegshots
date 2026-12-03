import { describe, expect, it, vi } from 'vitest';
import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MetadataDialog } from './MetadataDialog';
import type { AssetMetadata } from '../api/types';
import { jsonResponse, makeUser } from '../test/fixtures';
import { mockFetch, renderPage } from '../test/render';

const METADATA: AssetMetadata = {
  assetId: 'a',
  fileName: 'FRK_5900.NEF',
  groups: [
    { name: 'Exif IFD0', tags: [{ id: 271, name: 'Make', value: 'NIKON CORPORATION' }, { id: 272, name: 'Model', value: 'NIKON Z 6_2' }] },
    { name: 'Exif SubIFD', tags: [{ id: 33434, name: 'Exposure Time', value: '1/500 sec' }] },
    { name: 'Exif SubIFD', tags: [{ id: 34855, name: 'ISO Speed Ratings', value: '500' }] },
    { name: 'XMP', tags: [{ id: 0, name: 'xmp:CreatorTool', value: 'Nikon' }] },
  ],
  errors: [],
};

function renderDialog(response: () => Response) {
  const calls: string[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(
      mockFetch({
        '/api/v1/me': () => jsonResponse(makeUser()),
        '/api/v1/assets/a/metadata': (_init, url) => {
          calls.push(url ?? '');
          return response();
        },
      }),
    ),
  );
  renderPage(<MetadataDialog open assetId="a" fileName="FRK_5900.NEF" onClose={() => undefined} />);
  return calls;
}

describe('MetadataDialog', () => {
  it('renders every group expanded with monospace values and collapses on click', async () => {
    const calls = renderDialog(() => jsonResponse(METADATA));

    const dialog = await screen.findByRole('dialog', { name: 'Metadata: FRK_5900.NEF' });
    expect(await within(dialog).findByText('NIKON CORPORATION', { selector: 'code' })).toBeInTheDocument();
    const toggles = within(dialog).getAllByRole('button', { expanded: true });
    expect(toggles.map((t) => t.textContent)).toEqual(['▾ Exif IFD0 (2)', '▾ Exif SubIFD (1)', '▾ Exif SubIFD (1)', '▾ XMP (1)']);
    expect(within(dialog).getByText('500', { selector: 'code' })).toBeInTheDocument();
    expect(within(dialog).getByText('xmp:CreatorTool')).toBeInTheDocument();
    expect(calls).toHaveLength(1);

    await userEvent.click(toggles[0] as HTMLElement);
    expect(within(dialog).queryByText('NIKON CORPORATION')).not.toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: /Exif IFD0/ })).toHaveAttribute('aria-expanded', 'false');
    expect(within(dialog).getByText('1/500 sec')).toBeInTheDocument();
  });

  it('filters tags by name or value, case-insensitively, and drops empty groups', async () => {
    renderDialog(() => jsonResponse(METADATA));
    const filter = await screen.findByRole('searchbox', { name: 'Filter metadata' });
    await screen.findByText('NIKON CORPORATION');

    await userEvent.type(filter, 'nikon');
    expect(screen.getByText('NIKON CORPORATION')).toBeInTheDocument();
    expect(screen.getByText('NIKON Z 6_2')).toBeInTheDocument();
    expect(screen.getByText('Nikon')).toBeInTheDocument();
    expect(screen.queryByText('1/500 sec')).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Exif SubIFD' })).not.toBeInTheDocument();

    await userEvent.clear(filter);
    await userEvent.type(filter, 'iso speed');
    expect(screen.getByText('500', { selector: 'code' })).toBeInTheDocument();
    expect(screen.queryByText('NIKON CORPORATION')).not.toBeInTheDocument();

    await userEvent.type(filter, 'zzz');
    expect(screen.getByText('No tags match the filter.')).toBeInTheDocument();
  });

  it('copies a single value', async () => {
    renderDialog(() => jsonResponse(METADATA));
    const user = userEvent.setup();
    const writeText = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue();

    await user.click(await screen.findByRole('button', { name: 'Copy Make' }));

    expect(writeText).toHaveBeenCalledWith('NIKON CORPORATION');
    expect(await screen.findByText('Copied')).toBeInTheDocument();
  });

  it('shows reader errors and an empty state for unsupported files', async () => {
    renderDialog(() => jsonResponse({ ...METADATA, groups: [], errors: ['File format could not be determined'] }));

    expect(await screen.findByText('No metadata found in this file.')).toBeInTheDocument();
    expect(within(screen.getByRole('list', { name: 'Metadata errors' })).getByText('File format could not be determined')).toBeInTheDocument();
  });

  it('shows an error with retry when the request fails', async () => {
    let fail = true;
    renderDialog(() =>
      fail ? jsonResponse({ error: 'INTERNAL', message: 'Boom' }, 500) : jsonResponse(METADATA),
    );

    expect(await screen.findByRole('alert')).toHaveTextContent('Boom');
    fail = false;
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByText('NIKON CORPORATION')).toBeInTheDocument();
  });
});
