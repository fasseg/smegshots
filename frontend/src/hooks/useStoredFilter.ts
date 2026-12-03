import { useCallback, useState } from 'react';

/** Pages that remember their own list filters; the viewer reads those of the list it was opened from. */
export type FilterPage = 'timeline' | 'album' | 'shared';

/** Stored value of [key], or [fallback] when missing, invalid or storage is unavailable. */
export function readStoredFilter<T extends string>(key: string, valid: (value: unknown) => value is T, fallback: T): T {
  try {
    const value = sessionStorage.getItem(key);
    return valid(value) ? value : fallback;
  } catch {
    return fallback;
  }
}

/** A filter value remembered per browser tab under [key]. */
export function useStoredFilter<T extends string>(key: string, valid: (value: unknown) => value is T, fallback: T): [T, (value: T) => void] {
  const [value, setValueState] = useState(() => readStoredFilter(key, valid, fallback));
  const setValue = useCallback(
    (next: T) => {
      setValueState(next);
      try {
        sessionStorage.setItem(key, next);
      } catch {
        // Storage unavailable (private mode); the filter still works for this page load.
      }
    },
    [key],
  );
  return [value, setValue];
}
