import { useEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api, type OriginFilter } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { MyLibrary } from '../api/types';
import { effectiveOrigin, isOriginValue } from '../util/origin';
import { readStoredFilter, useStoredFilter, type FilterPage } from './useStoredFilter';

export const MY_LIBRARIES_KEY = ['me', 'libraries'] as const;

const NO_LIBRARIES: readonly MyLibrary[] = [];

const storageKey = (page: FilterPage) => `smegshots.originFilter.${page}`;

export function readOriginFilter(page: FilterPage): OriginFilter {
  return readStoredFilter(storageKey(page), isOriginValue, 'all');
}

/** The caller's read-only libraries; an old server without the endpoint counts as none. */
export function useMyLibraries() {
  return useQuery({
    queryKey: MY_LIBRARIES_KEY,
    queryFn: () => api.myLibraries(),
    retry: (count, error) => !isApiError(error) && count < 2,
    staleTime: 5 * 60_000,
  });
}

/**
 * Origin filter of a page, remembered per browser tab. Applies only while the caller has libraries to choose from; a
 * stored library that is gone falls back to 'all', also in storage so the viewer pages the same list.
 */
export function useOriginFilter(page: FilterPage): { origin: OriginFilter; setOrigin: (origin: OriginFilter) => void; libraries: readonly MyLibrary[] } {
  const key = storageKey(page);
  const [stored, setOrigin] = useStoredFilter(key, isOriginValue, 'all');
  const query = useMyLibraries();
  const libraries = query.data ?? NO_LIBRARIES;
  // While the libraries load the stored choice applies, so a reload asks for the right list at once.
  const origin = query.isPending ? stored : effectiveOrigin(stored, libraries);
  useEffect(() => {
    if (origin === stored) return;
    try {
      sessionStorage.setItem(key, origin);
    } catch {
      // Storage unavailable; the list still uses the fallback.
    }
  }, [key, origin, stored]);
  return { origin, setOrigin, libraries };
}
