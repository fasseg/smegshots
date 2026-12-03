import type { OriginFilter } from '../api/endpoints';
import type { MyLibrary } from '../api/types';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** True for 'all', 'default' or something shaped like a library id. */
export function isOriginValue(value: unknown): value is OriginFilter {
  return typeof value === 'string' && (value === 'all' || value === 'default' || UUID_PATTERN.test(value));
}

/** The stored choice if the caller's libraries still offer it, else 'all'; without libraries there is nothing to filter. */
export function effectiveOrigin(stored: OriginFilter, libraries: readonly MyLibrary[]): OriginFilter {
  if (libraries.length === 0) return 'all';
  return stored === 'all' || stored === 'default' || libraries.some((library) => library.id === stored) ? stored : 'all';
}

/** Label of a filter option: "All origins", "Default" or the library's name. */
export function originLabel(origin: OriginFilter, libraries: readonly MyLibrary[]): string {
  if (origin === 'all') return 'All origins';
  if (origin === 'default') return 'Default';
  return libraries.find((library) => library.id === origin)?.name ?? 'Unknown library';
}

/** For empty states: "", "in the default store" or "in <library>". */
export function describeOrigin(origin: OriginFilter, libraries: readonly MyLibrary[]): string {
  if (origin === 'all') return '';
  return origin === 'default' ? 'in the default store' : `in ${originLabel(origin, libraries)}`;
}
