import type { KindFilter } from '../api/endpoints';
import { KIND_FILTERS, kindFilterLabel } from '../util/kind';

interface KindFilterControlProps {
  value: KindFilter;
  onChange: (filter: KindFilter) => void;
}

/** Segmented control: All, Photos, Videos. */
export function KindFilterControl({ value, onChange }: KindFilterControlProps) {
  return (
    <div className="segmented" role="group" aria-label="Media type filter">
      {KIND_FILTERS.map((filter) => (
        <button key={filter} type="button" className="segmented-option" aria-pressed={value === filter} onClick={() => onChange(filter)}>
          {kindFilterLabel(filter)}
        </button>
      ))}
    </div>
  );
}
