import type { RatingFilter } from '../api/endpoints';
import type { Rating } from '../api/types';
import { plural } from './format';

export const RATINGS: readonly Exclude<Rating, 0>[] = [1, 2, 3, 4, 5];
export const MAX_RATING = 5;
export const RATING_FILTERS: readonly RatingFilter[] = ['all', '1', '2', '3', '4', '5', 'unrated'];

/** The top filter admits exactly the highest rating, so it reads without "or more". */
const isTop = (filter: RatingFilter): boolean => Number(filter) === MAX_RATING;

/** 2 -> "★★". */
export const stars = (rating: number): string => '★'.repeat(rating);

/** 1 -> "1 star", 2 -> "2 stars". */
export const starsLabel = (rating: number): string => plural(rating, 'star');

/** Short label for the filter control: "All", "1★+" to "4★+", "5★", "Unrated". */
export function ratingFilterLabel(filter: RatingFilter): string {
  if (filter === 'all') return 'All';
  if (filter === 'unrated') return 'Unrated';
  return isTop(filter) ? `${filter}★` : `${filter}★+`;
}

/** Accessible name of a filter option. */
export function ratingFilterName(filter: RatingFilter): string {
  if (filter === 'all') return 'All';
  if (filter === 'unrated') return 'Unrated';
  return isTop(filter) ? starsLabel(MAX_RATING) : `${starsLabel(Number(filter))} or more`;
}

/** Phrase for empty states: "rated ★★ or more", "without a rating". */
export function describeRatingFilter(filter: RatingFilter): string {
  if (filter === 'unrated') return 'without a rating';
  if (filter === 'all') return '';
  return isTop(filter) ? `rated ${stars(MAX_RATING)}` : `rated ${stars(Number(filter))} or more`;
}

export function isRatingFilter(value: unknown): value is RatingFilter {
  return RATING_FILTERS.includes(value as RatingFilter);
}

/** Toast after rating a selection: "Rated 2 items ★★" or "Cleared the rating of 2 items". */
export function rateToast(count: number, rating: number): string {
  const items = plural(count, 'item');
  return rating === 0 ? `Cleared the rating of ${items}` : `Rated ${items} ${stars(rating)}`;
}
