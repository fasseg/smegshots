import { fireEvent, render, screen, within } from '@testing-library/react';
import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { useSelection } from '../hooks/useSelection';
import type { Asset } from '../api/types';
import { makeAsset, makeSharedAsset } from '../test/fixtures';
import { AssetGrid } from './AssetGrid';

const assets = ['one', 'two', 'three', 'four', 'five'].map((name, index) =>
  makeAsset({ id: `id-${name}`, fileName: `${name}.jpg`, takenAtLocal: `2026-05-0${5 - Math.floor(index / 3)}T12:0${index}:00` }),
);

function Harness({ items = assets }: { items?: Asset[] }) {
  const selection = useSelection();
  const [opened, setOpened] = useState<string | null>(null);
  return (
    <>
      <AssetGrid
        assets={items}
        selected={selection.selected}
        onToggle={selection.toggle}
        onSelectDay={selection.addAll}
        onOpen={(asset) => setOpened(asset.fileName)}
        hasMore={false}
        loadingMore={false}
        onLoadMore={() => undefined}
      />
      <output data-testid="selected">{selection.ids.length}</output>
      <output data-testid="opened">{opened ?? ''}</output>
    </>
  );
}

const tile = (name: string) => screen.getByRole('button', { name: `${name}.jpg` });

describe('AssetGrid shift+click', () => {
  it('selects a range across day groups and does not open the viewer', () => {
    render(<Harness />);
    fireEvent.click(tile('two'), { shiftKey: true });
    fireEvent.click(tile('five'), { shiftKey: true });
    expect(screen.getByTestId('selected')).toHaveTextContent('4');
    expect(screen.getByTestId('opened')).toHaveTextContent('');
    for (const name of ['two', 'three', 'four', 'five']) {
      expect(within(screen.getByLabelText(`Select ${name}.jpg`).closest('.tile') as HTMLElement).getByRole('checkbox')).toBeChecked();
    }
    expect(screen.getByLabelText('Select one.jpg')).not.toBeChecked();
  });

  it('extends a selection started with the checkbox', () => {
    render(<Harness />);
    fireEvent.click(screen.getByLabelText('Select one.jpg'));
    fireEvent.click(tile('three'), { shiftKey: true });
    expect(screen.getByTestId('selected')).toHaveTextContent('3');
  });

  it('opens the viewer on a plain click when nothing is selected', () => {
    render(<Harness />);
    fireEvent.click(tile('four'));
    expect(screen.getByTestId('opened')).toHaveTextContent('four.jpg');
    expect(screen.getByTestId('selected')).toHaveTextContent('0');
  });
});

describe('AssetGrid without selection', () => {
  it('offers no checkboxes or "Select day" and opens on every click, also with shift', () => {
    const opened: string[] = [];
    render(
      <AssetGrid assets={assets} selectable={false} onOpen={(asset) => opened.push(asset.fileName)} hasMore={false} loadingMore={false} onLoadMore={() => undefined} />,
    );

    expect(screen.queryByRole('checkbox')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Select day' })).toBeNull();
    fireEvent.click(tile('two'));
    fireEvent.click(tile('four'), { shiftKey: true });
    expect(opened).toEqual(['two.jpg', 'four.jpg']);
  });
});

describe('AssetGrid shared items', () => {
  // Day 1: own "one", shared "bob1", own "two"; day 2: shared "bob2" only.
  const mixed = [
    makeAsset({ id: 'id-one', fileName: 'one.jpg', takenAtLocal: '2026-05-05T12:03:00' }),
    makeSharedAsset({ id: 'id-bob1', fileName: 'bob1.jpg', takenAtLocal: '2026-05-05T12:02:00' }),
    makeAsset({ id: 'id-two', fileName: 'two.jpg', takenAtLocal: '2026-05-05T12:01:00' }),
    makeSharedAsset({ id: 'id-bob2', fileName: 'bob2.jpg', ownerName: null, takenAtLocal: '2026-05-04T12:00:00' }),
  ];

  it("badges shared tiles with the owner's initial and offers no checkbox", () => {
    render(<Harness items={mixed} />);
    const badge = within(tile('bob1')).getByLabelText('Shared by Bob');
    expect(badge).toHaveTextContent('B');
    expect(badge).toHaveAttribute('title', 'Shared by Bob');
    expect(within(tile('bob2')).getByLabelText('Shared by another user')).toBeInTheDocument();
    expect(within(tile('one')).queryByLabelText(/Shared by/)).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Select bob1.jpg')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Select one.jpg')).toBeInTheDocument();
  });

  it('skips shared items in ranges and "Select day", and opens them even in selection mode', () => {
    render(<Harness items={mixed} />);
    const days = screen.getAllByRole('region');
    // The day with only shared items has nothing to select.
    expect(within(days[1] as HTMLElement).queryByRole('button', { name: 'Select day' })).not.toBeInTheDocument();
    fireEvent.click(within(days[0] as HTMLElement).getByRole('button', { name: 'Select day' }));
    expect(screen.getByTestId('selected')).toHaveTextContent('2');
    fireEvent.click(within(days[0] as HTMLElement).getByRole('button', { name: 'Deselect day' }));

    fireEvent.click(tile('one'), { shiftKey: true });
    fireEvent.click(tile('two'), { shiftKey: true });
    expect(screen.getByTestId('selected')).toHaveTextContent('2');

    fireEvent.click(tile('bob1'), { shiftKey: true });
    expect(screen.getByTestId('selected')).toHaveTextContent('2');
    expect(screen.getByTestId('opened')).toHaveTextContent('bob1.jpg');
  });
});

describe('AssetGrid edited items', () => {
  it('versions thumbnails and badges edited tiles', () => {
    render(
      <Harness
        items={[
          makeAsset({ id: 'id-plain', fileName: 'plain.jpg' }),
          makeAsset({ id: 'id-edited', fileName: 'edited.jpg', edited: true, contentVersion: 5 }),
        ]}
      />,
    );
    const src = (name: string) => tile(name).querySelector('img')?.getAttribute('src');
    expect(src('plain')).toBe('/api/v1/assets/id-plain/thumbnail?v=0');
    expect(src('edited')).toBe('/api/v1/assets/id-edited/thumbnail?v=5');
    expect(within(tile('edited')).getByLabelText('Edited')).toHaveAttribute('title', 'Edited');
    expect(within(tile('plain')).queryByLabelText('Edited')).not.toBeInTheDocument();
  });
});
