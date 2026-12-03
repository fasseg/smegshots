import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Library, User } from '../api/types';
import { BackupSection } from '../components/BackupSection';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { EditUserDialog } from '../components/EditUserDialog';
import { JobsSection } from '../components/JobsSection';
import { ScanLogDialog } from '../components/ScanLogDialog';
import { ErrorBlock, LoadingBlock } from '../components/Status';
import { LIBRARIES_KEY } from '../hooks/adminKeys';
import { JOBS_KEY } from '../hooks/jobs';
import { MY_LIBRARIES_KEY } from '../hooks/useOriginFilter';
import { errorMessage } from '../util/errors';
import { formatInstant, plural } from '../util/format';
import { useToast } from '../components/Toast';

const emptyForm = { username: '', password: '', displayName: '', admin: false };
const emptyLibraryForm = { ownerId: '', name: '', path: '' };
const SCAN_POLL_MS = 5000;

export function AdminPage() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const users = useQuery({ queryKey: ['admin', 'users'], queryFn: api.listUsers, retry: (count, error) => !isApiError(error) && count < 2 });
  const [form, setForm] = useState(emptyForm);
  const [error, setError] = useState<string | null>(null);
  const [editing, setEditing] = useState<User | null>(null);

  const create = useMutation({
    mutationFn: api.createUser,
    onSuccess: (user) => {
      queryClient.setQueryData<User[]>(['admin', 'users'], (list) => [...(list ?? []), user]);
      toast.show(`User ${user.username} created`);
      setForm(emptyForm);
      setError(null);
    },
    onError: (e) => setError(isApiError(e, 409) ? 'Username taken' : errorMessage(e)),
  });

  const submit = (event: FormEvent) => {
    event.preventDefault();
    create.mutate({ ...form, displayName: form.displayName.trim() === '' ? form.username : form.displayName.trim() });
  };

  return (
    <div className="wide">
      <h1>Admin</h1>
      <section className="card">
        <h2>Users</h2>
        {users.isPending && <LoadingBlock label="Loading users" />}
        {users.isError && <ErrorBlock error={users.error} onRetry={() => void users.refetch()} />}
        {users.isSuccess && (
          <table className="table">
            <thead>
              <tr>
                <th>Username</th>
                <th>Display name</th>
                <th>Role</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {users.data.map((u) => (
                <tr key={u.id}>
                  <td>{u.username}</td>
                  <td>{u.displayName}</td>
                  <td>{u.admin ? 'admin' : 'user'}</td>
                  <td className="actions">
                    <button type="button" className="btn btn-small" onClick={() => setEditing(u)} aria-label={`Edit ${u.username}`}>
                      Edit
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
      <form className="card" onSubmit={submit}>
        <h2>Create user</h2>
        <label className="field">
          <span>Username</span>
          <input value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} required autoComplete="off" />
        </label>
        <label className="field">
          <span>Display name</span>
          <input value={form.displayName} onChange={(e) => setForm({ ...form, displayName: e.target.value })} autoComplete="off" />
        </label>
        <label className="field">
          <span>Password (min 8 characters)</span>
          <input type="password" minLength={8} value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} required autoComplete="new-password" />
        </label>
        <label className="field field-inline">
          <input type="checkbox" checked={form.admin} onChange={(e) => setForm({ ...form, admin: e.target.checked })} />
          <span>Administrator</span>
        </label>
        {error !== null && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="btn btn-primary" disabled={create.isPending}>
          {create.isPending ? 'Creating…' : 'Create user'}
        </button>
      </form>
      <LibrariesSection users={users.data ?? []} />
      <MaintenanceSection />
      <BackupSection />
      <JobsSection />
      <EditUserDialog user={editing} onClose={() => setEditing(null)} />
    </div>
  );
}

function MaintenanceSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const rereadUploads = useMutation({
    mutationFn: api.rereadUploadDates,
    onSuccess: () => {
      toast.show('Re-reading capture dates of uploads');
      void queryClient.invalidateQueries({ queryKey: JOBS_KEY });
    },
    onError: (e) => toast.show(errorMessage(e), 'error'),
  });

  return (
    <section className="card" aria-labelledby="maintenance-heading">
      <h2 id="maintenance-heading">Maintenance</h2>
      <p className="hint">
        Re-reads capture dates from EXIF, XMP or the file name for all uploads of all users. Fixes dates that came from file times. Runs in the
        background.
      </p>
      <button type="button" className="btn" disabled={rereadUploads.isPending} onClick={() => rereadUploads.mutate()}>
        Re-read dates of uploads
      </button>
    </section>
  );
}

function libraryStatus(library: Library): { label: string; className?: string } {
  if (library.scanning) return { label: 'scanning' };
  if (library.lastScanError !== null && library.lastScanError !== '') return { label: library.lastScanError, className: 'error-text' };
  return { label: 'ok' };
}

/** "3 errors · 12 duplicates"; zero counts are left out. */
function issueSummary(library: Library): string {
  const parts: string[] = [];
  if (library.errorCount > 0) parts.push(plural(library.errorCount, 'error'));
  if (library.duplicateCount > 0) parts.push(plural(library.duplicateCount, 'duplicate'));
  return parts.join(' · ');
}

function LibrariesSection({ users }: { users: readonly User[] }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const libraries = useQuery({
    queryKey: LIBRARIES_KEY,
    queryFn: api.listLibraries,
    retry: (count, error) => !isApiError(error) && count < 2,
    // Poll while any scan is running so file counts and status update.
    refetchInterval: (query) => (query.state.data?.some((l) => l.scanning) ? SCAN_POLL_MS : false),
  });
  const [form, setForm] = useState(emptyLibraryForm);
  const [error, setError] = useState<string | null>(null);
  const [removing, setRemoving] = useState<Library | null>(null);
  // The live row, so the dialog sees a rescan finish and refetches the log.
  const [logId, setLogId] = useState<string | null>(null);
  const logLibrary = libraries.data?.find((l) => l.id === logId) ?? null;
  const refetch = () => {
    // The origin filter lists the caller's own libraries.
    void queryClient.invalidateQueries({ queryKey: MY_LIBRARIES_KEY });
    // Creating, rescanning and removing a library start or drop jobs.
    void queryClient.invalidateQueries({ queryKey: JOBS_KEY });
    return queryClient.invalidateQueries({ queryKey: LIBRARIES_KEY });
  };

  const create = useMutation({
    mutationFn: api.createLibrary,
    onSuccess: (library) => {
      queryClient.setQueryData<Library[]>(LIBRARIES_KEY, (list) => [...(list ?? []), library]);
      toast.show(`Library ${library.name} created, scan started`);
      setForm(emptyLibraryForm);
      setError(null);
      void refetch();
    },
    // 400 and 409 carry the server's explanation; show it as is.
    onError: (e) => setError(errorMessage(e)),
  });
  const scan = useMutation({
    mutationFn: api.scanLibrary,
    onSuccess: () => {
      toast.show('Rescan queued');
      void refetch();
    },
    onError: (e) => toast.show(errorMessage(e), 'error'),
  });
  const rereadDates = useMutation({
    mutationFn: (library: Library) => api.rereadLibraryDates(library.id),
    onSuccess: (_, library) => {
      toast.show(`Re-reading capture dates of ${library.name}`);
      void queryClient.invalidateQueries({ queryKey: JOBS_KEY });
    },
    onError: (e) => toast.show(errorMessage(e), 'error'),
  });
  const remove = useMutation({
    mutationFn: api.deleteLibrary,
    onSuccess: (_, id) => {
      queryClient.setQueryData<Library[]>(LIBRARIES_KEY, (list) => (list ?? []).filter((l) => l.id !== id));
      toast.show('Library removed');
      setRemoving(null);
      void refetch();
    },
    onError: (e) => toast.show(errorMessage(e), 'error'),
  });

  const submit = (event: FormEvent) => {
    event.preventDefault();
    create.mutate({ ownerId: form.ownerId, name: form.name.trim(), path: form.path.trim() });
  };

  return (
    <>
      <section className="card" aria-labelledby="libraries-heading">
        <h2 id="libraries-heading">Libraries</h2>
        <p className="muted">Read-only directories on the server indexed in place for a user. Files there are never modified or deleted.</p>
        {libraries.isPending && <LoadingBlock label="Loading libraries" />}
        {libraries.isError && <ErrorBlock error={libraries.error} onRetry={() => void libraries.refetch()} />}
        {libraries.isSuccess && libraries.data.length === 0 && <p className="muted">No libraries yet.</p>}
        {libraries.isSuccess && libraries.data.length > 0 && (
          <table className="table">
            <thead>
              <tr>
                <th>Name</th>
                <th>Owner</th>
                <th>Path</th>
                <th>Files</th>
                <th>Last scan finished</th>
                <th>Status</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {libraries.data.map((library) => {
                const status = libraryStatus(library);
                const issues = issueSummary(library);
                return (
                  <tr key={library.id}>
                    <td>{library.name}</td>
                    <td>{library.ownerUsername}</td>
                    <td>
                      <code>{library.path}</code>
                    </td>
                    <td>{library.fileCount}</td>
                    <td>{library.lastScanFinishedAt === null ? 'never' : formatInstant(library.lastScanFinishedAt)}</td>
                    <td>
                      <span className={status.className}>{status.label}</span>
                      {issues !== '' && (
                        <span className={`scan-counts${library.errorCount > 0 ? ' scan-counts-error' : ''}`}> · {issues}</span>
                      )}
                    </td>
                    <td className="actions">
                      <button type="button" className="btn btn-small" onClick={() => setLogId(library.id)} aria-label={`View log of ${library.name}`}>
                        View log
                      </button>
                      <button
                        type="button"
                        className="btn btn-small"
                        disabled={library.scanning || scan.isPending}
                        onClick={() => scan.mutate(library.id)}
                        aria-label={`Rescan ${library.name}`}
                      >
                        Rescan
                      </button>
                      <button
                        type="button"
                        className="btn btn-small"
                        disabled={rereadDates.isPending}
                        onClick={() => rereadDates.mutate(library)}
                        aria-label={`Re-read dates of ${library.name}`}
                      >
                        Re-read dates
                      </button>
                      <button
                        type="button"
                        className="btn btn-small btn-danger"
                        disabled={remove.isPending}
                        onClick={() => setRemoving(library)}
                        aria-label={`Remove ${library.name}`}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </section>
      <form className="card" onSubmit={submit} aria-labelledby="create-library-heading">
        <h2 id="create-library-heading">Add library</h2>
        <label className="field">
          <span>Owner</span>
          <select value={form.ownerId} onChange={(e) => setForm({ ...form, ownerId: e.target.value })} required>
            <option value="" disabled>
              Select a user
            </option>
            {users.map((u) => (
              <option key={u.id} value={u.id}>
                {u.username}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          <span>Name</span>
          <input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required autoComplete="off" />
        </label>
        <label className="field">
          <span>Absolute path on the server</span>
          <input value={form.path} onChange={(e) => setForm({ ...form, path: e.target.value })} required autoComplete="off" placeholder="/srv/photos/alice" />
        </label>
        <p className="hint">
          The directory must be readable by the server process, lie outside the storage root and not overlap another library. A first scan starts right away.
        </p>
        {error !== null && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="btn btn-primary" disabled={create.isPending}>
          {create.isPending ? 'Adding…' : 'Add library'}
        </button>
      </form>
      <ConfirmDialog
        open={removing !== null}
        title={`Remove library ${removing?.name ?? ''}?`}
        message="The files on disk are untouched. Only the index is removed, so the assets disappear from the user's timeline and the generated thumbnails are deleted."
        confirmLabel="Remove library"
        busy={remove.isPending}
        onConfirm={() => {
          if (removing !== null) remove.mutate(removing.id);
        }}
        onCancel={() => setRemoving(null)}
      />
      <ScanLogDialog library={logLibrary} onClose={() => setLogId(null)} />
    </>
  );
}
