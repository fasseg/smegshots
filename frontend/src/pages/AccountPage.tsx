import { useLogout } from '../auth/useLogout';
import { ProfilePanel } from '../components/ProfileDialog';

/** Page variant of the profile dialog, kept for the /account URL. */
export function AccountPage() {
  const logout = useLogout();
  return (
    <div className="narrow">
      <h1>Profile</h1>
      <section className="card">
        <ProfilePanel />
        <div className="form-actions">
          <button type="button" className="btn" onClick={() => void logout()}>
            Log out
          </button>
        </div>
      </section>
    </div>
  );
}
