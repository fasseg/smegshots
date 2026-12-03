import type { OriginFilter } from '../api/endpoints';
import type { MyLibrary } from '../api/types';
import { originLabel } from '../util/origin';

interface OriginFilterControlProps {
  value: OriginFilter;
  libraries: readonly MyLibrary[];
  onChange: (origin: OriginFilter) => void;
}

/** Select: all origins, the default (read-write) store or one read-only library. Nothing without libraries. */
export function OriginFilterControl({ value, libraries, onChange }: OriginFilterControlProps) {
  if (libraries.length === 0) return null;
  return (
    <select className="origin-filter" aria-label="Origin" value={value} onChange={(e) => onChange(e.target.value)}>
      {['all', 'default', ...libraries.map((library) => library.id)].map((origin) => (
        <option key={origin} value={origin}>
          {originLabel(origin, libraries)}
        </option>
      ))}
    </select>
  );
}
