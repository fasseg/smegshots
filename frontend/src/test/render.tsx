import type { ReactElement, ReactNode } from 'react';
import { render } from '@testing-library/react';
import { createMemoryRouter, MemoryRouter, Route, RouterProvider, Routes, type InitialEntry } from 'react-router';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { AuthProvider, useAuth } from '../auth/AuthContext';
import { ShowHiddenProvider } from '../auth/ShowHiddenContext';
import { ToastProvider } from '../components/Toast';
import { UploadProvider } from '../upload/UploadContext';

/** Like RequireAuth in the app: nothing renders before /me answered, so first requests see the user's settings. */
// eslint-disable-next-line react-refresh/only-export-components
function AuthReady({ children }: { children: ReactNode }) {
  return useAuth().user === undefined ? null : children;
}

/** Renders a page inside the real providers with a memory router. */
export function renderPage(element: ReactElement, path = '/', routePath = '*') {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <ToastProvider>
          <UploadProvider>
            <AuthProvider>
              <ShowHiddenProvider>
                <AuthReady>
                  <Routes>
                    <Route path={routePath} element={element} />
                  </Routes>
                </AuthReady>
              </ShowHiddenProvider>
            </AuthProvider>
          </UploadProvider>
        </ToastProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

/** Renders several routes inside the real providers; the last entry is current. Returns the router to inspect history. */
export function renderRoutes(routes: { path: string; element: ReactElement }[], initialEntries: InitialEntry[]) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter(routes, { initialEntries, initialIndex: initialEntries.length - 1 });
  render(
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <UploadProvider>
          <AuthProvider>
            <ShowHiddenProvider>
              <AuthReady>
                <RouterProvider router={router} />
              </AuthReady>
            </ShowHiddenProvider>
          </AuthProvider>
        </UploadProvider>
      </ToastProvider>
    </QueryClientProvider>,
  );
  return router;
}

/** Routes fetch calls by path to handlers (which also get the full URL); unmatched calls return 404. */
export function mockFetch(handlers: Record<string, (init?: RequestInit, url?: string) => Response | Promise<Response>>) {
  return async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
    const path = url.replace(/^https?:\/\/[^/]+/, '').split('?')[0] ?? url;
    const handler = handlers[path];
    if (handler === undefined) {
      return new Response(JSON.stringify({ error: 'NOT_FOUND', message: `No mock for ${path}` }), { status: 404 });
    }
    return handler(init, url);
  };
}
