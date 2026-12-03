import type { RatingFilter } from '../api/endpoints';
import { isRatingFilter } from '../util/rating';
import { readStoredFilter, useStoredFilter, type FilterPage } from './useStoredFilter';

export type RatingFilterPage = FilterPage;

const storageKey = (page: FilterPage) => `smegshots.ratingFilter.${page}`;

export function readRatingFilter(page: FilterPage): RatingFilter {
  return readStoredFilter(storageKey(page), isRatingFilter, 'all');
}

/** Rating filter of a page, remembered per browser tab. */
export function useRatingFilter(page: FilterPage): [RatingFilter, (filter: RatingFilter) => void] {
  return useStoredFilter(storageKey(page), isRatingFilter, 'all');
}
