import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError, setUnauthorizedHandler } from '../api/client';
import type { Me } from '../api/types';

interface AuthState {
  /** undefined while the initial /me request is pending. */
  user: Me | null | undefined;
  /** Stores a fresh Me; null clears the session. */
  setUser: (user: Me | null) => void;
  /** Reloads /me into state. */
  refresh: () => Promise<Me>;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUserState] = useState<Me | null | undefined>(undefined);
  const queryClient = useQueryClient();

  const setUser = useCallback(
    (next: Me | null) => {
      if (next === null) {
        queryClient.clear();
      }
      setUserState(next);
    },
    [queryClient],
  );

  const refresh = useCallback(async () => {
    const me = await api.me();
    setUserState(me);
    return me;
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => setUser(null));
    return () => setUnauthorizedHandler(null);
  }, [setUser]);

  useEffect(() => {
    let cancelled = false;
    api
      .me()
      .then((me) => {
        if (!cancelled) setUserState(me);
      })
      .catch((error: unknown) => {
        if (!cancelled) setUserState(null);
        if (!isApiError(error, 401)) console.error('Loading current user failed', error);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const value = useMemo<AuthState>(() => ({ user, setUser, refresh }), [user, setUser, refresh]);
  return <AuthContext value={value}>{children}</AuthContext>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (ctx === null) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
