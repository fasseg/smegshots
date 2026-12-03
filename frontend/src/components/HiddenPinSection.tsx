import { useState, type FormEvent } from 'react';
import { failureMessage, FORGOT_PIN_HINT, localPin, PIN_PATTERN, PIN_RULE, type VerifyResult } from '../auth/localPin';
import { errorMessage } from '../util/errors';
import { ConfirmDialog } from './ConfirmDialog';
import { useToast } from './Toast';

/** Sets, changes or removes the "Show hidden" PIN of this browser; nothing is sent to the server. */
export function HiddenPinSection({ userId }: { userId: string }) {
  const [pinSet, setPinSet] = useState(() => localPin.hasPin(userId));
  return (
    <section className="form-section" aria-labelledby="pin-heading">
      <h2 id="pin-heading">Hidden items PIN</h2>
      {pinSet ? (
        <>
          <p className="hint">
            This browser asks for the PIN before "Show hidden" turns on. It is stored only here, not on the server or in other browsers.{' '}
            {FORGOT_PIN_HINT}
          </p>
          <SetPinForm key="change" userId={userId} mode="change" onDone={() => setPinSet(true)} />
          <RemovePinForm userId={userId} onDone={() => setPinSet(false)} />
        </>
      ) : (
        <>
          <p className="hint">Optionally protect "Show hidden" in this browser with a PIN. It is not synced to other browsers or devices.</p>
          <SetPinForm key="set" userId={userId} mode="set" onDone={() => setPinSet(true)} />
        </>
      )}
    </section>
  );
}

function PinInput({ label, value, onChange, autoComplete }: { label: string; value: string; onChange: (value: string) => void; autoComplete: string }) {
  return (
    <label className="field">
      <span>{label}</span>
      <input
        type="password"
        inputMode="numeric"
        autoComplete={autoComplete}
        maxLength={12}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        required
      />
    </label>
  );
}

const failed = (result: VerifyResult): string | null => (result.status === 'ok' ? null : failureMessage(result, Date.now()));

function SetPinForm({ userId, mode, onDone }: { userId: string; mode: 'set' | 'change'; onDone: () => void }) {
  const toast = useToast();
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    if (!PIN_PATTERN.test(next)) {
      setError(PIN_RULE);
      return;
    }
    if (next !== confirm) {
      setError('PINs do not match');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      let failure: string | null = null;
      if (mode === 'change') failure = failed(await localPin.change(userId, current, next));
      else await localPin.set(userId, next);
      if (failure !== null) {
        setError(failure);
        setCurrent('');
        return;
      }
      toast.show(mode === 'change' ? 'PIN changed' : 'PIN set');
      setCurrent('');
      setNext('');
      setConfirm('');
      onDone();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <form onSubmit={(e) => void submit(e)} aria-label={mode === 'change' ? 'Change PIN' : 'Set PIN'}>
      {mode === 'change' && <PinInput label="Current PIN" value={current} onChange={setCurrent} autoComplete="current-password" />}
      <PinInput label="New PIN" value={next} onChange={setNext} autoComplete="new-password" />
      <PinInput label="Repeat new PIN" value={confirm} onChange={setConfirm} autoComplete="new-password" />
      {error !== null && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <div className="form-actions">
        <button type="submit" className="btn btn-primary" disabled={busy}>
          {busy ? 'Saving…' : mode === 'change' ? 'Change PIN' : 'Set PIN'}
        </button>
      </div>
    </form>
  );
}

function RemovePinForm({ userId, onDone }: { userId: string; onDone: () => void }) {
  const toast = useToast();
  const [current, setCurrent] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);

  const remove = async () => {
    setBusy(true);
    setError(null);
    try {
      const failure = failed(await localPin.remove(userId, current));
      setCurrent('');
      if (failure !== null) {
        setError(failure);
        return;
      }
      toast.show('PIN removed');
      onDone();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
      setConfirming(false);
    }
  };

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        setConfirming(true);
      }}
      aria-label="Remove PIN"
    >
      <PinInput label="Current PIN" value={current} onChange={setCurrent} autoComplete="current-password" />
      {error !== null && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <div className="form-actions">
        <button type="submit" className="btn btn-danger" disabled={busy}>
          Remove PIN
        </button>
      </div>
      <ConfirmDialog
        open={confirming}
        title="Remove the hidden items PIN?"
        message={'"Show hidden" will then turn on without a PIN in this browser.'}
        confirmLabel="Remove PIN"
        busy={busy}
        onConfirm={() => void remove()}
        onCancel={() => setConfirming(false)}
      />
    </form>
  );
}
