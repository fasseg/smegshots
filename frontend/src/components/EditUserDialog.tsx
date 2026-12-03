import { useState, type FormEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import type { User } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { errorMessage } from '../util/errors';
import { ConfirmDialog } from './ConfirmDialog';
import { Dialog } from './Dialog';
import { useToast } from './Toast';

// Mirrors the backend validation of PUT /admin/users/{id} and /password.
const USERNAME_PATTERN = /^[a-zA-Z0-9._-]{1,64}$/;
const DISPLAY_NAME_MAX = 128;
const PASSWORD_MIN = 8;
const PASSWORD_MAX = 256;
const USERS_KEY = ['admin', 'users'] as const;

/** Edits username, display name and role of a user and resets their password. */
export function EditUserDialog({ user, onClose }: { user: User | null; onClose: () => void }) {
  return (
    <Dialog open={user !== null} title={`Edit user ${user?.username ?? ''}`} onClose={onClose} wide>
      {user !== null && (
        <>
          <div className="profile">
            <EditUserForm user={user} onSaved={onClose} />
            <ResetPasswordForm user={user} />
          </div>
          <div className="dialog-actions">
            <button type="button" className="btn" onClick={onClose}>
              Close
            </button>
          </div>
        </>
      )}
    </Dialog>
  );
}

function validateUser(username: string, displayName: string): string | null {
  if (!USERNAME_PATTERN.test(username)) return 'Username must be 1 to 64 characters: letters, digits, dot, underscore or hyphen';
  if (displayName.length < 1 || displayName.length > DISPLAY_NAME_MAX) return `Display name must be 1 to ${String(DISPLAY_NAME_MAX)} characters`;
  return null;
}

function EditUserForm({ user, onSaved }: { user: User; onSaved: () => void }) {
  const { user: me, refresh } = useAuth();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [form, setForm] = useState({ username: user.username, displayName: user.displayName, admin: user.admin });
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const self = me?.id === user.id;
  // The backend refuses to drop your own admin role.
  const lockAdmin = self && me.admin;

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const body = { username: form.username.trim(), displayName: form.displayName.trim(), admin: lockAdmin ? true : form.admin };
    const invalid = validateUser(body.username, body.displayName);
    if (invalid !== null) {
      setError(invalid);
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const saved = await api.updateUser(user.id, body);
      queryClient.setQueryData<User[]>(USERS_KEY, (list) => (list ?? []).map((u) => (u.id === saved.id ? saved : u)));
      toast.show(`User ${saved.username} saved`);
      // The top bar shows the current user's name.
      if (self) await refresh().catch(() => undefined);
      onSaved();
    } catch (e) {
      // 409 username taken and the 400 role rules carry the server's message.
      setError(errorMessage(e));
      setBusy(false);
    }
  };

  return (
    <form className="dialog-form" onSubmit={(e) => void submit(e)} aria-label="Edit user">
      <label className="field">
        <span>Username</span>
        <input value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} required maxLength={64} autoComplete="off" />
      </label>
      <label className="field">
        <span>Display name</span>
        <input value={form.displayName} onChange={(e) => setForm({ ...form, displayName: e.target.value })} required maxLength={DISPLAY_NAME_MAX} autoComplete="off" />
      </label>
      <label className="field field-inline">
        <input type="checkbox" checked={lockAdmin || form.admin} disabled={lockAdmin} onChange={(e) => setForm({ ...form, admin: e.target.checked })} />
        <span>Administrator</span>
      </label>
      {lockAdmin && <p className="hint">You cannot remove your own admin role.</p>}
      {error !== null && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <div className="form-actions">
        <button type="submit" className="btn btn-primary" disabled={busy}>
          {busy ? 'Saving…' : 'Save'}
        </button>
      </div>
    </form>
  );
}

function ResetPasswordForm({ user }: { user: User }) {
  const { user: me, setUser } = useAuth();
  const toast = useToast();
  const [next, setNext] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const self = me?.id === user.id;

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (next.length < PASSWORD_MIN || next.length > PASSWORD_MAX) {
      setError(`The password must be ${String(PASSWORD_MIN)} to ${String(PASSWORD_MAX)} characters`);
      return;
    }
    if (next !== confirm) {
      setError('Passwords do not match');
      return;
    }
    setError(null);
    setConfirming(true);
  };

  const reset = async () => {
    setBusy(true);
    setError(null);
    try {
      await api.resetUserPassword(user.id, next);
      setConfirming(false);
      if (self) {
        // The server revoked this session as well; go to the login page.
        toast.show('Password reset. Sign in with the new password.');
        setUser(null);
        return;
      }
      toast.show(`Password for ${user.username} reset`);
      setNext('');
      setConfirm('');
    } catch (e) {
      setError(errorMessage(e));
      setConfirming(false);
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="form-section" onSubmit={submit} aria-labelledby="reset-password-heading">
      <h2 id="reset-password-heading">Reset password</h2>
      <label className="field">
        <span>New password</span>
        <input type="password" autoComplete="new-password" minLength={PASSWORD_MIN} maxLength={PASSWORD_MAX} value={next} onChange={(e) => setNext(e.target.value)} required />
      </label>
      <label className="field">
        <span>Repeat new password</span>
        <input type="password" autoComplete="new-password" minLength={PASSWORD_MIN} maxLength={PASSWORD_MAX} value={confirm} onChange={(e) => setConfirm(e.target.value)} required />
      </label>
      {error !== null && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <div className="form-actions">
        <button type="submit" className="btn btn-danger" disabled={busy}>
          Reset password
        </button>
      </div>
      <ConfirmDialog
        open={confirming}
        title={`Reset password for ${user.username}?`}
        message={
          self
            ? 'You will be signed out on all devices, including this one, and must sign in again with the new password.'
            : `${user.username} will be signed out on all devices and must sign in again with the new password.`
        }
        confirmLabel="Reset password"
        busy={busy}
        onConfirm={() => void reset()}
        onCancel={() => setConfirming(false)}
      />
    </form>
  );
}
