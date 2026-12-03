import type { QueryKey } from '@tanstack/react-query';

/** Marks query keys of data fetched with hidden items included; such entries are dropped when "Show hidden" goes off. */
export const WITH_HIDDEN = 'with-hidden';

export const isWithHiddenKey = (key: QueryKey): boolean => key.includes(WITH_HIDDEN);

/** Appends the marker while hidden items are included, so on and off never share a cache entry. */
export const withHiddenKey = <K extends readonly unknown[]>(key: K, withHidden: boolean) => (withHidden ? ([...key, WITH_HIDDEN] as const) : key);
