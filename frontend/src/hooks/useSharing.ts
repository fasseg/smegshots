import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { IncomingShare } from '../api/types';
import { useToast } from '../components/Toast';
import { errorMessage } from '../util/errors';
import { ASSET_DAYS_KEY, assetQueryKey, isAssetListKey } from './useAssetPages';

export const sharingKeys = {
  users: ['users'] as const,
  partners: ['sharing', 'partners'] as const,
  incoming: ['sharing', 'incoming'] as const,
  albums: (ownerId: string) => ['shared-albums', ownerId] as const,
};

const retry = (count: number, error: unknown) => !isApiError(error) && count < 2;

/** Other users to pick a partner from. */
export function useDirectoryUsers(enabled = true) {
  return useQuery({ queryKey: sharingKeys.users, queryFn: api.users, retry, enabled });
}

export function usePartners() {
  return useQuery({ queryKey: sharingKeys.partners, queryFn: api.listPartners, retry });
}

export function useIncomingShares() {
  return useQuery({ queryKey: sharingKeys.incoming, queryFn: api.listIncoming, retry, staleTime: 60_000 });
}

export function useSharedAlbums(ownerId: string, enabled = true) {
  return useQuery({ queryKey: sharingKeys.albums(ownerId), queryFn: () => api.sharedAlbums(ownerId), retry, enabled });
}

/** The merged timeline and its days depend on the incoming shares; refetch every asset list and day list. */
function invalidateMerged(queryClient: QueryClient): void {
  void queryClient.invalidateQueries({ predicate: (query) => isAssetListKey(query.queryKey) });
  void queryClient.invalidateQueries({ queryKey: [ASSET_DAYS_KEY] });
}

export function useGrantPartner(onDone?: () => void) {
  const queryClient = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: (userId: string) => api.grantPartner(userId),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: sharingKeys.partners });
      onDone?.();
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}

export function useRevokePartner(onDone?: () => void) {
  const queryClient = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: (userId: string) => api.revokePartner(userId),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: sharingKeys.partners });
      onDone?.();
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}

/** Toggles "Show in my timeline" for one owner. */
export function useUpdateIncoming() {
  const queryClient = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: ({ ownerId, showInTimeline }: { ownerId: string; showInTimeline: boolean }) => api.updateIncoming(ownerId, showInTimeline),
    onSuccess: (share) => {
      queryClient.setQueryData<IncomingShare[]>(sharingKeys.incoming, (list) => list?.map((s) => (s.owner.id === share.owner.id ? share : s)));
      void queryClient.invalidateQueries({ queryKey: sharingKeys.incoming });
      invalidateMerged(queryClient);
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}

/** Stops seeing an owner's library; drops its cached lists. */
export function useLeaveIncoming(onDone?: () => void) {
  const queryClient = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: (ownerId: string) => api.leaveIncoming(ownerId),
    onSuccess: (_, ownerId) => {
      queryClient.setQueryData<IncomingShare[]>(sharingKeys.incoming, (list) => list?.filter((s) => s.owner.id !== ownerId));
      queryClient.removeQueries({ queryKey: assetQueryKey({ shared: ownerId }) });
      queryClient.removeQueries({ queryKey: sharingKeys.albums(ownerId) });
      void queryClient.invalidateQueries({ queryKey: sharingKeys.incoming });
      invalidateMerged(queryClient);
      onDone?.();
    },
    onError: (error) => toast.show(errorMessage(error), 'error'),
  });
}
