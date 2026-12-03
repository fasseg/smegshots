import type { KindFilter, OriginFilter, RatingFilter } from '../api/endpoints';
import { describeRatingFilter } from './rating';

export const KIND_FILTERS: readonly KindFilter[] = ['all', 'photo', 'video'];

const LABELS: Record<KindFilter, string> = { all: 'All', photo: 'Photos', video: 'Videos' };

/** Label of a filter option: "All", "Photos", "Videos". */
export const kindFilterLabel = (filter: KindFilter): string => LABELS[filter];

/** Plural noun for messages; "photos" stands for everything as before. */
export const kindNoun = (filter: KindFilter): string => (filter === 'video' ? 'videos' : 'photos');

export function isKindFilter(value: unknown): value is KindFilter {
  return KIND_FILTERS.includes(value as KindFilter);
}

/** True while a list filter narrows the list. */
export const isFiltered = (rating: RatingFilter, kind: KindFilter, origin: OriginFilter = 'all'): boolean =>
  rating !== 'all' || kind !== 'all' || origin !== 'all';

/** Empty state of a filtered list: "No videos.", "No photos on or before …", "No videos in this album without a rating." */
export function filteredEmptyMessage(rating: RatingFilter, kind: KindFilter, prefix = '', suffix = ''): string {
  const words = ['No', prefix, kindNoun(kind), suffix, describeRatingFilter(rating)].filter((w) => w !== '');
  return `${words.join(' ')}.`;
}
