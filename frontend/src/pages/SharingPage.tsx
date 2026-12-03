import { useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import type { UserSummary } from '../api/types';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { ErrorBlock, LoadingBlock } from '../components/Status';
import { useToast } from '../components/Toast';
import {
  useDirectoryUsers,
  useGrantPartner,
  useIncomingShares,
  useLeaveIncoming,
  usePartners,
  useRevokePartner,
  useUpdateIncoming,
} from '../hooks/useSharing';
import { formatInstant } from '../util/format';

const nameOf = (user: UserSummary) => `${user.displayName} (${user.username})`;

/** Partners the user shares their library with, and owners sharing theirs with the user. */
export function SharingPage() {
  return (
    <div className="narrow">
      <h1>Sharing</h1>
      <OutgoingSection />
      <IncomingSection />
    </div>
  );
}

function OutgoingSection() {
  const toast = useToast();
  const partners = usePartners();
  const users = useDirectoryUsers();
  const [picked, setPicked] = useState('');
  const [revoking, setRevoking] = useState<UserSummary | null>(null);
  const grant = useGrantPartner();
  const revoke = useRevokePartner(() => setRevoking(null));

  const partnerIds = new Set((partners.data ?? []).map((s) => s.partner.id));
  const candidates = (users.data ?? []).filter((u) => !partnerIds.has(u.id));

  const submit = (event: FormEvent) => {
    event.preventDefault();
    const user = candidates.find((u) => u.id === picked);
    if (user === undefined) return;
    grant.mutate(user.id, {
      onSuccess: () => {
        setPicked('');
        toast.show(`Sharing with ${user.displayName}`);
      },
    });
  };

  return (
    <section className="hidden-section" aria-labelledby="outgoing-heading">
      <h2 id="outgoing-heading">Shared by you</h2>
      <p className="hint">Partners can view and download your photos, videos and albums but cannot change them. Hidden items are never shared.</p>
      {partners.isPending && <LoadingBlock label="Loading partners" />}
      {partners.isError && <ErrorBlock error={partners.error} onRetry={() => void partners.refetch()} />}
      {partners.isSuccess && partners.data.length === 0 && <p className="muted">You don't share your library with anyone.</p>}
      {partners.isSuccess && partners.data.length > 0 && (
        <ul className="share-list" aria-label="Partners">
          {partners.data.map((share) => (
            <li key={share.partner.id} className="share-row">
              <span className="share-row-name">{nameOf(share.partner)}</span>
              <span className="hint">since {formatInstant(share.createdAt)}</span>
              <button type="button" className="btn btn-small" onClick={() => setRevoking(share.partner)}>
                Stop sharing
              </button>
            </li>
          ))}
        </ul>
      )}
      {users.isError && <ErrorBlock error={users.error} onRetry={() => void users.refetch()} />}
      {users.isSuccess && partners.isSuccess && (
        candidates.length === 0 ? (
          <p className="hint">{users.data.length === 0 ? 'There are no other users to share with.' : 'You share with every other user.'}</p>
        ) : (
          <form className="share-add" onSubmit={submit}>
            <label className="field">
              Share with
              <select value={picked} onChange={(e) => setPicked(e.target.value)}>
                <option value="">Choose a user…</option>
                {candidates.map((u) => (
                  <option key={u.id} value={u.id}>
                    {nameOf(u)}
                  </option>
                ))}
              </select>
            </label>
            <button type="submit" className="btn btn-primary" disabled={picked === '' || grant.isPending}>
              Share
            </button>
          </form>
        )
      )}
      <ConfirmDialog
        open={revoking !== null}
        title={`Stop sharing with ${revoking?.displayName ?? ''}?`}
        message={`${revoking?.displayName ?? ''} will no longer see your photos, videos and albums.`}
        confirmLabel="Stop sharing"
        busy={revoke.isPending}
        onConfirm={() => {
          if (revoking !== null) revoke.mutate(revoking.id);
        }}
        onCancel={() => setRevoking(null)}
      />
    </section>
  );
}

function IncomingSection() {
  const incoming = useIncomingShares();
  const update = useUpdateIncoming();
  const [leaving, setLeaving] = useState<UserSummary | null>(null);
  const leave = useLeaveIncoming(() => setLeaving(null));

  return (
    <section className="hidden-section" aria-labelledby="incoming-heading">
      <h2 id="incoming-heading">Shared with you</h2>
      {incoming.isPending && <LoadingBlock label="Loading shares" />}
      {incoming.isError && <ErrorBlock error={incoming.error} onRetry={() => void incoming.refetch()} />}
      {incoming.isSuccess && incoming.data.length === 0 && <p className="muted">Nobody shares their library with you yet.</p>}
      {incoming.isSuccess && incoming.data.length > 0 && (
        <ul className="share-list" aria-label="Shared with you">
          {incoming.data.map((share) => (
            <li key={share.owner.id} className="share-row">
              <Link className="share-row-name" to={`/shared/${share.owner.id}`}>
                {nameOf(share.owner)}
              </Link>
              <label className="field field-inline">
                <input
                  type="checkbox"
                  checked={share.showInTimeline}
                  disabled={update.isPending}
                  onChange={(e) => update.mutate({ ownerId: share.owner.id, showInTimeline: e.target.checked })}
                  aria-label={`Show ${share.owner.displayName}'s photos in my timeline`}
                />
                <span>Show in my timeline</span>
              </label>
              <button type="button" className="btn btn-small" onClick={() => setLeaving(share.owner)}>
                Leave
              </button>
            </li>
          ))}
        </ul>
      )}
      <ConfirmDialog
        open={leaving !== null}
        title={`Leave ${leaving?.displayName ?? ''}'s library?`}
        message={`You will no longer see ${leaving?.displayName ?? ''}'s photos, videos and albums unless they share with you again.`}
        confirmLabel="Leave"
        busy={leave.isPending}
        onConfirm={() => {
          if (leaving !== null) leave.mutate(leaving.id);
        }}
        onCancel={() => setLeaving(null)}
      />
    </section>
  );
}
