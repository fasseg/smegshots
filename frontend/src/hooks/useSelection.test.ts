import { act, renderHook } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { rangeBetween, useSelection } from './useSelection';

const order = ['a', 'b', 'c', 'd', 'e'];

describe('rangeBetween', () => {
  it('returns the inclusive range in either direction', () => {
    expect(rangeBetween(order, 'b', 'd')).toEqual(['b', 'c', 'd']);
    expect(rangeBetween(order, 'd', 'b')).toEqual(['b', 'c', 'd']);
    expect(rangeBetween(order, 'c', 'c')).toEqual(['c']);
  });

  it('returns null when an id is not loaded', () => {
    expect(rangeBetween(order, 'x', 'b')).toBeNull();
  });
});

describe('useSelection shift+click', () => {
  it('selects the range from the last clicked item and keeps earlier picks', () => {
    const { result } = renderHook(() => useSelection());
    act(() => result.current.toggle('a'));
    act(() => result.current.toggle('c', { shift: false, order }));
    act(() => result.current.toggle('e', { shift: true, order }));
    expect([...result.current.selected].sort()).toEqual(['a', 'c', 'd', 'e']);
  });

  it('works upwards and treats a first shift+click as a plain toggle', () => {
    const { result } = renderHook(() => useSelection());
    act(() => result.current.toggle('d', { shift: true, order }));
    expect([...result.current.selected]).toEqual(['d']);
    act(() => result.current.toggle('b', { shift: true, order }));
    expect([...result.current.selected].sort()).toEqual(['b', 'c', 'd']);
  });

  it('forgets the anchor when the selection is cleared', () => {
    const { result } = renderHook(() => useSelection());
    act(() => result.current.toggle('a'));
    act(() => result.current.clear());
    act(() => result.current.toggle('c', { shift: true, order }));
    expect([...result.current.selected]).toEqual(['c']);
  });
});
