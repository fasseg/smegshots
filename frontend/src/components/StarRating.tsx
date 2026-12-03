import type { Rating } from '../api/types';
import { RATINGS, starsLabel } from '../util/rating';

interface StarRatingProps {
  value: Rating;
  /** Clicking the current rating clears it (0); omit for a display-only rating. */
  onChange?: ((rating: Rating) => void) | undefined;
}

/** Five star buttons; filled up to the current rating. */
export function StarRating({ value, onChange }: StarRatingProps) {
  if (onChange === undefined) {
    const label = value > 0 ? `Rated ${starsLabel(value)}` : 'Not rated';
    return (
      <div className="star-rating star-rating-readonly" role="img" aria-label={label} title={label}>
        {RATINGS.map((n) => (
          <span key={n} className={`star${n <= value ? ' star-on' : ''}`} aria-hidden="true">
            ★
          </span>
        ))}
      </div>
    );
  }
  return (
    <div className="star-rating" role="group" aria-label="Rating">
      {RATINGS.map((n) => (
        <button
          key={n}
          type="button"
          className={`star${n <= value ? ' star-on' : ''}`}
          aria-label={starsLabel(n)}
          aria-pressed={value === n}
          title={value === n ? 'Clear rating (0)' : `Rate ${starsLabel(n)} (${n})`}
          onClick={() => onChange(value === n ? 0 : n)}
        >
          ★
        </button>
      ))}
    </div>
  );
}
