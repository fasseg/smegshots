import { describe, expect, it } from 'vitest';
import { nextAfter } from './listOrder';

describe('nextAfter', () => {
  const order = ['a', 'b', 'c', 'd', 'e'];

  it('lands on the first remaining item after the last removed one', () => {
    expect(nextAfter(order, new Set(['b']))).toBe('c');
    expect(nextAfter(order, new Set(['a', 'c']))).toBe('d');
    expect(nextAfter(order, new Set(['b', 'c', 'd']))).toBe('e');
  });

  it('falls back to the nearest remaining item before when nothing follows', () => {
    expect(nextAfter(order, new Set(['e']))).toBe('d');
    expect(nextAfter(order, new Set(['b', 'd', 'e']))).toBe('c');
  });

  it('has no target when nothing was removed or nothing remains', () => {
    expect(nextAfter(order, new Set())).toBeNull();
    expect(nextAfter(order, new Set(['x']))).toBeNull();
    expect(nextAfter(order, new Set(order))).toBeNull();
    expect(nextAfter([], new Set(['a']))).toBeNull();
  });
});
