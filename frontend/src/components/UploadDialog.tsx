import { useRef, type ChangeEvent, type DragEvent } from 'react';
import { Dialog } from './Dialog';
import { isActive, type UploadItem, type UploadStatus } from '../upload/queue';
import { useUploads } from '../upload/UploadContext';
import { humanSize } from '../util/format';
import { UPLOAD_ACCEPT } from '../util/mediaTypes';

interface UploadDialogProps {
  open: boolean;
  onClose: () => void;
  /** Album the page belongs to; uploads are added to it afterwards. */
  albumId?: string | null;
}

function statusLabel(status: UploadStatus): string {
  switch (status.kind) {
    case 'queued':
      return 'Waiting';
    case 'hashing':
      return 'Computing checksum';
    case 'uploading':
      return `Uploading ${Math.floor(status.progress * 100)}%`;
    case 'done':
      if (status.outcome === 'created') return 'Stored';
      if (status.outcome === 'duplicate') return 'Already present';
      return 'Deleted earlier on the server, skipped';
    case 'failed':
      return `Failed: ${status.message}`;
    case 'cancelled':
      return 'Cancelled';
  }
}

function UploadRow({ item, onCancel }: { item: UploadItem; onCancel: () => void }) {
  const { status } = item;
  const tone = status.kind === 'failed' ? 'upload-row-failed' : status.kind === 'done' && status.outcome === 'created' ? 'upload-row-done' : '';
  return (
    <li className={`upload-row ${tone}`} data-testid="upload-row">
      <div className="upload-row-main">
        <span className="upload-row-name" title={item.file.name}>
          {item.file.name}
        </span>
        <span className="upload-row-size">{humanSize(item.file.size)}</span>
        {isActive(item) && (
          <button type="button" className="btn btn-small btn-ghost" aria-label={`Cancel ${item.file.name}`} onClick={onCancel}>
            Cancel
          </button>
        )}
      </div>
      <span className="upload-row-status">{statusLabel(status)}</span>
      {status.kind === 'uploading' && (
        <div className="meter" role="progressbar" aria-label={`${item.file.name} progress`} aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.floor(status.progress * 100)}>
          <div className="meter-fill" style={{ width: `${status.progress * 100}%` }} />
        </div>
      )}
    </li>
  );
}

/** Upload picker and queue; closing it leaves running uploads untouched. */
export function UploadDialog({ open, onClose, albumId = null }: UploadDialogProps) {
  const uploads = useUploads();
  const inputRef = useRef<HTMLInputElement>(null);
  const finished = uploads.items.filter((item) => !isActive(item)).length;

  const onPick = (event: ChangeEvent<HTMLInputElement>) => {
    uploads.add(Array.from(event.target.files ?? []), albumId);
    event.target.value = '';
  };
  const onDrop = (event: DragEvent<HTMLDivElement>) => {
    event.preventDefault();
    // Handled here; keep the page-level drop listener from adding the files again.
    event.stopPropagation();
    uploads.add(Array.from(event.dataTransfer.files), albumId);
  };

  return (
    <Dialog open={open} title="Upload" onClose={onClose} wide>
      <div className="drop-zone" onDragOver={(e) => e.preventDefault()} onDrop={onDrop}>
        <p>Drop photos and videos here, or</p>
        <button type="button" className="btn btn-primary" onClick={() => inputRef.current?.click()}>
          Choose files
        </button>
        <input ref={inputRef} type="file" multiple accept={UPLOAD_ACCEPT} aria-label="Choose files" className="visually-hidden" onChange={onPick} />
        {albumId !== null && <p className="hint">Uploads will be added to this album.</p>}
      </div>
      {uploads.items.length > 0 && (
        <ul className="upload-list" aria-label="Upload queue">
          {uploads.items.map((item) => (
            <UploadRow key={item.id} item={item} onCancel={() => uploads.cancel(item.id)} />
          ))}
        </ul>
      )}
      <div className="dialog-actions">
        <button type="button" className="btn" disabled={finished === 0} onClick={uploads.clearFinished}>
          Clear finished
        </button>
        <button type="button" className="btn" onClick={onClose}>
          Close
        </button>
      </div>
    </Dialog>
  );
}
