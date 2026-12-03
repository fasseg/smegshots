import { lazy, Suspense } from 'react';
import { Route, Routes } from 'react-router';
import { RequireAdmin, RequireAuth } from './auth/RequireAuth';
import { Shell } from './components/Shell';
import { LoadingBlock } from './components/Status';
import { AccountPage } from './pages/AccountPage';
import { AdminPage } from './pages/AdminPage';
import { AlbumPage } from './pages/AlbumPage';
import { AlbumsPage } from './pages/AlbumsPage';
import { InfoPage } from './pages/InfoPage';
import { LoginPage } from './pages/LoginPage';
import { PartnerPage } from './pages/PartnerPage';
import { SharingPage } from './pages/SharingPage';
import { TimelinePage } from './pages/TimelinePage';
import { TrashPage } from './pages/TrashPage';
import { ViewerPage } from './pages/ViewerPage';

// The map library is large; it loads when the map is first opened.
const MapPage = lazy(() => import('./pages/MapPage').then((module) => ({ default: module.MapPage })));

export function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route element={<RequireAuth />}>
        <Route path="/photos/:id" element={<ViewerPage />} />
        <Route path="/albums/:albumId/photos/:id" element={<ViewerPage />} />
        <Route path="/shared/:ownerId/photos/:id" element={<ViewerPage />} />
        <Route path="/shared/:ownerId/albums/:albumId/photos/:id" element={<ViewerPage />} />
        <Route path="/map/photos/:id" element={<ViewerPage place />} />
        <Route element={<Shell />}>
          <Route index element={<TimelinePage />} />
          <Route path="/albums" element={<AlbumsPage />} />
          <Route path="/albums/:id" element={<AlbumPage />} />
          <Route
            path="/map"
            element={
              <Suspense fallback={<LoadingBlock label="Loading map" />}>
                <MapPage />
              </Suspense>
            }
          />
          <Route path="/trash" element={<TrashPage />} />
          <Route path="/sharing" element={<SharingPage />} />
          <Route path="/shared/:ownerId" element={<PartnerPage />} />
          <Route path="/shared/:ownerId/albums/:albumId" element={<AlbumPage />} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/info" element={<InfoPage />} />
          <Route element={<RequireAdmin />}>
            <Route path="/admin" element={<AdminPage />} />
          </Route>
        </Route>
      </Route>
    </Routes>
  );
}
