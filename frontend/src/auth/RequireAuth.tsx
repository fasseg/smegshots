import { Navigate, Outlet, useLocation } from 'react-router';
import { useAuth } from './AuthContext';
import { LoadingBlock } from '../components/Status';

export function RequireAuth() {
  const { user } = useAuth();
  const location = useLocation();
  if (user === undefined) {
    return <LoadingBlock label="Signing in" />;
  }
  if (user === null) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }
  return <Outlet />;
}

export function RequireAdmin() {
  const { user } = useAuth();
  if (!user?.admin) {
    return <Navigate to="/" replace />;
  }
  return <Outlet />;
}
