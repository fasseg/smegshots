import type { RatingFilter } from '../api/endpoints';
import { RATING_FILTERS, ratingFilterLabel, ratingFilterName } from '../util/rating';

interface RatingFilterControlProps {
  value: RatingFilter;
  onChange: (filter: RatingFilter) => void;
}

/** Segmented control: All, 1★+ to 4★+, 5★, Unrated. */
export function RatingFilterControl({ value, onChange }: RatingFilterControlProps) {
  return (
    <div className="segmented" role="group" aria-label="Rating filter">
      {RATING_FILTERS.map((filter) => (
        <button
          key={filter}
          type="button"
          className="segmented-option"
          aria-pressed={value === filter}
          aria-label={ratingFilterName(filter)}
          title={ratingFilterName(filter)}
          onClick={() => onChange(filter)}
        >
          {ratingFilterLabel(filter)}
        </button>
      ))}
    </div>
  );
}
