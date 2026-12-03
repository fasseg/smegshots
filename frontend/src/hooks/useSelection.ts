import { useCallback, useRef, useState } from 'react';

/** Range context for shift+click: the ids in display order. */
export interface ToggleOptions {
  shift: boolean;
  order: readonly string[];
}

/** Ids between `anchor` and `target` (inclusive) in display order, or null if either is not in it. */
export function rangeBetween(order: readonly string[], anchor: string, target: string): string[] | null {
  const from = order.indexOf(anchor);
  const to = order.indexOf(target);
  if (from < 0 || to < 0) return null;
  return order.slice(Math.min(from, to), Math.max(from, to) + 1);
}

/** Multi-select state keyed by asset id; shift+click selects the range from the last clicked item. */
export function useSelection() {
  const [selected, setSelected] = useState<ReadonlySet<string>>(() => new Set());
  const anchor = useRef<string | null>(null);

  const toggle = useCallback((id: string, options?: ToggleOptions) => {
    const range = options?.shift && anchor.current !== null ? rangeBetween(options.order, anchor.current, id) : null;
    anchor.current = id;
    setSelected((current) => {
      const next = new Set(current);
      if (range !== null) {
        for (const rangeId of range) next.add(rangeId);
      } else if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  }, []);

  const addAll = useCallback((ids: readonly string[]) => {
    setSelected((current) => {
      const next = new Set(current);
      const allSelected = ids.every((id) => next.has(id));
      for (const id of ids) {
        if (allSelected) next.delete(id);
        else next.add(id);
      }
      return next;
    });
  }, []);

  const clear = useCallback(() => {
    anchor.current = null;
    setSelected(new Set());
  }, []);

  return { selected, toggle, addAll, clear, ids: [...selected] };
}
