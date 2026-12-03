import type { KindFilter } from '../api/endpoints';
import { isKindFilter } from '../util/kind';
import { readStoredFilter, useStoredFilter, type FilterPage } from './useStoredFilter';

const storageKey = (page: FilterPage) => `smegshots.kindFilter.${page}`;

export function readKindFilter(page: FilterPage): KindFilter {
  return readStoredFilter(storageKey(page), isKindFilter, 'all');
}

/** Photos/videos filter of a page, remembered per browser tab. */
export function useKindFilter(page: FilterPage): [KindFilter, (filter: KindFilter) => void] {
  return useStoredFilter(storageKey(page), isKindFilter, 'all');
}
