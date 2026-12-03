import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { OriginFilterControl } from './OriginFilterControl';

const LIB = '11111111-2222-3333-4444-555555555555';
const libraries = [{ id: LIB, name: 'Archive', fileCount: 2 }];

describe('OriginFilterControl', () => {
  it('offers all origins, the default store and each library by name and reports the choice', async () => {
    const onChange = vi.fn();
    render(<OriginFilterControl value="default" libraries={libraries} onChange={onChange} />);
    const select = screen.getByRole('combobox', { name: 'Origin' });
    expect(within(select).getAllByRole('option').map((o) => o.textContent)).toEqual(['All origins', 'Default', 'Archive']);
    expect(select).toHaveValue('default');

    await userEvent.selectOptions(select, 'Archive');
    expect(onChange).toHaveBeenCalledWith(LIB);
  });

  it('renders nothing without libraries', () => {
    const { container } = render(<OriginFilterControl value="all" libraries={[]} onChange={() => undefined} />);
    expect(container).toBeEmptyDOMElement();
  });
});
