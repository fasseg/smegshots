import { useState, type FormEvent } from 'react';
import { Dialog } from './Dialog';

export interface AlbumFormValues {
  name: string;
  description: string;
}

interface AlbumFormDialogProps {
  open: boolean;
  title: string;
  submitLabel: string;
  initial?: AlbumFormValues;
  busy?: boolean;
  error?: string | null;
  onSubmit: (values: AlbumFormValues) => void;
  onCancel: () => void;
}

const empty: AlbumFormValues = { name: '', description: '' };

/** Name and description form used to create and edit albums. */
export function AlbumFormDialog({ open, title, submitLabel, initial = empty, busy = false, error = null, onSubmit, onCancel }: AlbumFormDialogProps) {
  return (
    <Dialog open={open} title={title} onClose={onCancel}>
      <AlbumForm initial={initial} submitLabel={submitLabel} busy={busy} error={error} onSubmit={onSubmit} onCancel={onCancel} />
    </Dialog>
  );
}

// Separate component so its state resets with every mount (the dialog unmounts its content when closed).
function AlbumForm({ initial, submitLabel, busy, error, onSubmit, onCancel }: Required<Pick<AlbumFormDialogProps, 'initial' | 'submitLabel' | 'busy' | 'error' | 'onSubmit' | 'onCancel'>>) {
  const [form, setForm] = useState(initial);
  const submit = (event: FormEvent) => {
    event.preventDefault();
    onSubmit({ name: form.name.trim(), description: form.description.trim() });
  };
  return (
    <form onSubmit={submit} className="dialog-form">
      <label className="field">
        <span>Name</span>
        <input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required maxLength={128} autoComplete="off" autoFocus />
      </label>
      <label className="field">
        <span>Description (optional)</span>
        <textarea value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} rows={3} maxLength={1024} />
      </label>
      {error !== null && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <div className="dialog-actions">
        <button type="button" className="btn" onClick={onCancel} disabled={busy}>
          Cancel
        </button>
        <button type="submit" className="btn btn-primary" disabled={busy || form.name.trim() === ''}>
          {busy ? 'Saving…' : submitLabel}
        </button>
      </div>
    </form>
  );
}
