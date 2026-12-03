import { useAuth } from '../auth/AuthContext';
import { Dialog } from './Dialog';
import { HiddenPinSection } from './HiddenPinSection';
import { PasswordForm } from './PasswordForm';

/** Username, display name, password change and the local hidden items PIN; shared by the dialog and /account. */
export function ProfilePanel() {
  const { user } = useAuth();
  if (user == null) return null;
  return (
    <div className="profile">
      <dl className="kv">
        <div className="kv-row">
          <dt>Username</dt>
          <dd>{user.username}</dd>
        </div>
        <div className="kv-row">
          <dt>Display name</dt>
          <dd>{user.displayName}</dd>
        </div>
        <div className="kv-row">
          <dt>Role</dt>
          <dd>{user.admin ? 'admin' : 'user'}</dd>
        </div>
      </dl>
      <PasswordForm />
      <HiddenPinSection key={user.id} userId={user.id} />
    </div>
  );
}

export function ProfileDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  return (
    <Dialog open={open} title="Profile" onClose={onClose} wide>
      <ProfilePanel />
      <div className="dialog-actions">
        <button type="button" className="btn" onClick={onClose}>
          Close
        </button>
      </div>
    </Dialog>
  );
}
