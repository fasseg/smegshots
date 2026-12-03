import { useState, type FormEvent } from 'react';
import { failureMessage, FORGOT_PIN_HINT, localPin } from '../auth/localPin';
import { Dialog } from './Dialog';

interface PinDialogProps {
  open: boolean;
  userId: string;
  onVerified: () => void;
  onClose: () => void;
}

/** Asks for the local PIN before "Show hidden" turns on; checked in this browser only. */
export function PinDialog({ open, userId, onVerified, onClose }: PinDialogProps) {
  return (
    <Dialog open={open} title="Show hidden items" onClose={onClose}>
      <PinForm userId={userId} onVerified={onVerified} onCancel={onClose} />
    </Dialog>
  );
}

function PinForm({ userId, onVerified, onCancel }: { userId: string; onVerified: () => void; onCancel: () => void }) {
  const [pin, setPin] = useState('');
  const [error, setError] = useState<string | null>(() => {
    const until = localPin.lockedUntil(userId);
    return until === null ? null : failureMessage({ status: 'locked', until }, Date.now());
  });
  const [busy, setBusy] = useState(false);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const result = await localPin.verify(userId, pin);
      if (result.status === 'ok') {
        onVerified();
        return;
      }
      setError(failureMessage(result, Date.now()));
      setPin('');
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="pin-form" onSubmit={(e) => void submit(e)} aria-label="Enter PIN">
      <p className="muted">Enter your PIN to show hidden photos, videos and albums.</p>
      <label className="field">
        <span>PIN</span>
        <input
          type="password"
          inputMode="numeric"
          autoComplete="off"
          maxLength={12}
          value={pin}
          onChange={(e) => setPin(e.target.value)}
          required
          autoFocus
        />
      </label>
      {error !== null && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <p className="hint">{FORGOT_PIN_HINT}</p>
      <div className="form-actions">
        <button type="submit" className="btn btn-primary" disabled={busy}>
          {busy ? 'Checking…' : 'Unlock'}
        </button>
        <button type="button" className="btn" onClick={onCancel}>
          Cancel
        </button>
      </div>
    </form>
  );
}
