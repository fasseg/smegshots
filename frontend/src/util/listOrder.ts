/**
 * The item to land on after [removed] left a list in [order]: the first remaining one after the last removed, else the
 * nearest remaining one before it; null when nothing was removed or nothing remains.
 */
export function nextAfter(order: readonly string[], removed: ReadonlySet<string>): string | null {
  let last = -1;
  for (let i = order.length - 1; i >= 0; i--) {
    if (removed.has(order[i] ?? '')) {
      last = i;
      break;
    }
  }
  if (last < 0) return null;
  for (let i = last + 1; i < order.length; i++) {
    const id = order[i];
    if (id !== undefined && !removed.has(id)) return id;
  }
  for (let i = last - 1; i >= 0; i--) {
    const id = order[i];
    if (id !== undefined && !removed.has(id)) return id;
  }
  return null;
}
