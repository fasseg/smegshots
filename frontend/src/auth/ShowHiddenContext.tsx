import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient, type Query } from '@tanstack/react-query';
import { useAuth } from './AuthContext';
import { isWithHiddenKey } from './hiddenKeys';
import { localPin, showHiddenKey } from './localPin';

const isHiddenRecord = (data: unknown) => typeof data === 'object' && data !== null && 'hidden' in data && data.hidden === true;
const holdsHidden = (query: Query) => isWithHiddenKey(query.queryKey) || isHiddenRecord(query.state.data);

interface ShowHiddenState {
  /** True while every list includes hidden items ("Show hidden"). */
  showHidden: boolean;
  /** Switches and persists the toggle; the PIN check is up to the caller (ShowHiddenToggle). */
  setShowHidden: (on: boolean) => void;
}

const ShowHiddenContext = createContext<ShowHiddenState | null>(null);

const stored = (userId: string | null) => ({ userId, on: userId !== null && localPin.readShowHidden(userId) });

/**
 * Holds the global "Show hidden" toggle, a pure view filter persisted per user in localStorage. It only changes
 * when the user switches it (in any tab) or logs out; there are no timers.
 */
export function ShowHiddenProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth();
  const queryClient = useQueryClient();
  const userId = user?.id ?? null;
  const [state, setState] = useState(() => stored(userId));

  // Another (or no) user: load their state during render, so lists never fetch with the wrong one.
  if (state.userId !== userId) setState(stored(userId));
  const showHidden = state.userId === userId && state.on;

  const setShowHidden = useCallback(
    (on: boolean) => {
      if (userId === null) return;
      localPin.writeShowHidden(userId, on);
      setState({ userId, on });
    },
    [userId],
  );

  // Follows switches made in other tabs.
  useEffect(() => {
    if (userId === null) return;
    const key = showHiddenKey(userId);
    const onStorage = (event: StorageEvent) => {
      if (event.key === key || event.key === null) setState(stored(userId));
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, [userId]);

  // Do not keep hidden items in memory once the toggle is off.
  useEffect(() => {
    if (!showHidden) queryClient.removeQueries({ predicate: holdsHidden });
  }, [showHidden, queryClient]);

  const value = useMemo<ShowHiddenState>(() => ({ showHidden, setShowHidden }), [showHidden, setShowHidden]);
  return <ShowHiddenContext value={value}>{children}</ShowHiddenContext>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useShowHidden(): ShowHiddenState {
  const ctx = useContext(ShowHiddenContext);
  if (ctx === null) {
    throw new Error('useShowHidden must be used inside ShowHiddenProvider');
  }
  return ctx;
}
