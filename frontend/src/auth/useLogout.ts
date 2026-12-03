import { useCallback } from 'react';
import { useNavigate } from 'react-router';
import { api } from '../api/endpoints';
import { useAuth } from './AuthContext';
import { localPin } from './localPin';
import { useToast } from '../components/Toast';
import { errorMessage } from '../util/errors';
import { clearPosition, resetResume } from '../util/timelinePosition';

/** Ends the session on the server, clears local state (incl. this user's PIN, "Show hidden" and timeline position) and goes to /login. */
export function useLogout(): () => Promise<void> {
  const { user, setUser } = useAuth();
  const navigate = useNavigate();
  const toast = useToast();
  const userId = user?.id ?? null;
  return useCallback(async () => {
    try {
      await api.logout();
    } catch (e) {
      toast.show(errorMessage(e), 'error');
    } finally {
      if (userId !== null) localPin.wipe(userId);
      clearPosition(userId);
      resetResume();
      setUser(null);
      void navigate('/login', { replace: true });
    }
  }, [userId, setUser, navigate, toast]);
}
