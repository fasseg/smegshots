import { useQuery } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import { isWithHiddenKey, withHiddenKey } from '../auth/hiddenKeys';
import { useShowHidden } from '../auth/ShowHiddenContext';
import { formatArea, type Area, type Grid } from '../map/geo';

/** Prefix of every clusters query. */
export const MAP_CLUSTERS_KEY = 'map-clusters';

/** What to ask the server for: a grid and the box to look in, null for the whole world. */
export interface ClusterRequest {
  grid: Grid;
  box: Area | null;
}

/**
 * The markers of one view of the map; includes hidden items while "Show hidden" is on. While the next view loads, the
 * previous markers stay. Null asks for nothing yet.
 */
export function useMapClusters(wanted: ClusterRequest | null) {
  const { showHidden } = useShowHidden();
  const key = wanted === null ? ['none'] : [wanted.grid.cellLon, wanted.grid.cellLat, wanted.box === null ? 'world' : formatArea(wanted.box)];
  return useQuery({
    queryKey: withHiddenKey([MAP_CLUSTERS_KEY, ...key], showHidden),
    queryFn: () => {
      if (wanted === null) throw new Error('No view yet');
      return api.mapClusters(wanted.grid, wanted.box, showHidden ? 'all' : 'visible');
    },
    // Markers with hidden covers must not linger once "Show hidden" is off.
    placeholderData: (previous, previousQuery) =>
      previousQuery !== undefined && isWithHiddenKey(previousQuery.queryKey) && !showHidden ? undefined : previous,
    retry: (count, error) => !isApiError(error) && count < 2,
    // Counts change with every trash, hide and upload; a remounted map asks again.
    staleTime: 0,
    enabled: wanted !== null,
  });
}
