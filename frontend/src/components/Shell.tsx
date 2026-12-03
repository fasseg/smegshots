import { useState } from 'react';
import { NavLink, Outlet, useMatch } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { useIncomingShares } from '../hooks/useSharing';
import { ShowHiddenToggle } from './ShowHiddenToggle';
import { UploadBadge } from './UploadBadge';
import { UploadDialog } from './UploadDialog';
import { UserMenu } from './UserMenu';

export function Shell() {
  const { user } = useAuth();
  const [uploadOpen, setUploadOpen] = useState(false);
  // Uploads started while viewing an album are added to it.
  const albumMatch = useMatch('/albums/:id');
  const albumId = albumMatch?.params.id ?? null;
  const linkClass = ({ isActive }: { isActive: boolean }) => (isActive ? 'nav-link active' : 'nav-link');
  // "Shared" opens the first shared library; the partner page links to the others.
  const incoming = useIncomingShares();
  const firstOwner = incoming.data?.[0]?.owner.id;
  const inShared = useMatch('/shared/*') !== null;
  return (
    <div className="shell">
      <header className="topbar">
        <NavLink to="/" className="brand">
          <img src="/favicon.svg" alt="" className="brand-logo" width={24} height={24} />
          smegshots
        </NavLink>
        <nav className="nav">
          <NavLink to="/" end className={linkClass}>
            Photos
          </NavLink>
          <NavLink to="/albums" className={linkClass}>
            Albums
          </NavLink>
          <NavLink to="/map" className={linkClass}>
            Map
          </NavLink>
          <NavLink to="/trash" className={linkClass}>
            Trash
          </NavLink>
          {firstOwner !== undefined && (
            <NavLink to={`/shared/${firstOwner}`} className={() => linkClass({ isActive: inShared })}>
              Shared
            </NavLink>
          )}
          {user?.admin && (
            <NavLink to="/admin" className={linkClass}>
              Admin
            </NavLink>
          )}
        </nav>
        <div className="topbar-actions">
          <UploadBadge onOpen={() => setUploadOpen(true)} />
          <button type="button" className="btn btn-small" onClick={() => setUploadOpen(true)}>
            Upload
          </button>
          <ShowHiddenToggle />
        </div>
        {user != null && <UserMenu user={user} />}
      </header>
      <main className="content">
        <Outlet />
      </main>
      <UploadDialog open={uploadOpen} onClose={() => setUploadOpen(false)} albumId={albumId} />
    </div>
  );
}
