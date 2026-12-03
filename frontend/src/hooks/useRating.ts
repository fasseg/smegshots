import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import type { Asset, Rating } from '../api/types';
import { useToast } from '../components/Toast';
import { errorMessage } from '../util/errors';
import { isAssetListKey, replaceInAllPages, type PagesData } from './useAssetPages';

export interface RateVariables {
  ids: string[];
  rating: Rating;
}

const SINGLE_ASSET_KEY = 'asset';
const isRatedCache = (key: QueryKey) => isAssetListKey(key) || key[0] === SINGLE_ASSET_KEY;

/**
 * Rates assets with an optimistic update of every cached list and single-asset query, rolled back with a toast on
 * error. Lists are only marked stale, so items that leave an active filter stay visible until the next refetch.
 */
export function useRateAssets(onDone?: (assets: Asset[], variables: RateVariables) => void) {
  const queryClient = useQueryClient();
  const toast = useToast();

  return useMutation({
    mutationFn: ({ ids, rating }: RateVariables) => api.rateAssets(ids, rating),
    onMutate: ({ ids, rating }) => {
      const snapshot = queryClient.getQueriesData<unknown>({ predicate: (query) => isRatedCache(query.queryKey) });
      const targets = new Set(ids);
      const rate = (asset: Asset): Asset => (targets.has(asset.id) ? { ...asset, rating } : asset);
      queryClient.setQueriesData<PagesData>({ predicate: (query) => isAssetListKey(query.queryKey) }, (data) =>
        data === undefined ? data : { ...data, pages: data.pages.map((page) => ({ ...page, items: page.items.map(rate) })) },
      );
      queryClient.setQueriesData<Asset>({ queryKey: [SINGLE_ASSET_KEY] }, (asset) => (asset === undefined ? asset : rate(asset)));
      return { snapshot };
    },
    onError: (error, _variables, context) => {
      for (const [key, data] of context?.snapshot ?? []) queryClient.setQueryData(key, data);
      toast.show(errorMessage(error), 'error');
    },
    onSuccess: (assets, variables) => {
      replaceInAllPages(queryClient, assets);
      for (const asset of assets) {
        if (queryClient.getQueryData([SINGLE_ASSET_KEY, asset.id]) !== undefined) queryClient.setQueryData([SINGLE_ASSET_KEY, asset.id], asset);
      }
      // Filtered lists may be out of date now; refetch them lazily, not under the cursor.
      void queryClient.invalidateQueries({ predicate: (query) => isAssetListKey(query.queryKey), refetchType: 'none' });
      onDone?.(assets, variables);
    },
  });
}
