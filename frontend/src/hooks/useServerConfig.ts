import { useQuery } from '@tanstack/react-query';
import { api } from '../api/endpoints';

export const SERVER_CONFIG_KEY = ['server-config'] as const;

/** Server-wide settings; they only change with a server restart. */
export function useServerConfig() {
  return useQuery({ queryKey: SERVER_CONFIG_KEY, queryFn: api.serverConfig, staleTime: Infinity, retry: false });
}
