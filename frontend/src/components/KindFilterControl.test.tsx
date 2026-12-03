import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { KindFilterControl } from './KindFilterControl';
import { filteredEmptyMessage, isKindFilter } from '../util/kind';

describe('KindFilterControl', () => {
  it('offers All, Photos and Videos as pressed buttons and reports the choice', async () => {
    const onChange = vi.fn();
    render(<KindFilterControl value="photo" onChange={onChange} />);
    const group = screen.getByRole('group', { name: 'Media type filter' });
    const buttons = within(group).getAllByRole('button');
    expect(buttons.map((b) => b.textContent)).toEqual(['All', 'Photos', 'Videos']);
    expect(buttons.map((b) => b.getAttribute('aria-pressed'))).toEqual(['false', 'true', 'false']);

    await userEvent.click(within(group).getByRole('button', { name: 'Videos' }));
    expect(onChange).toHaveBeenCalledWith('video');
  });
});

describe('kind filter util', () => {
  it('validates stored values', () => {
    expect(['all', 'photo', 'video'].every(isKindFilter)).toBe(true);
    expect(isKindFilter('PHOTO')).toBe(false);
    expect(isKindFilter(null)).toBe(false);
  });

  it('names kind and rating in empty states', () => {
    expect(filteredEmptyMessage('all', 'video')).toBe('No videos.');
    expect(filteredEmptyMessage('all', 'photo')).toBe('No photos.');
    expect(filteredEmptyMessage('2', 'video', 'hidden')).toBe('No hidden videos rated ★★ or more.');
    expect(filteredEmptyMessage('unrated', 'all', '', 'in this album')).toBe('No photos in this album without a rating.');
  });
});
