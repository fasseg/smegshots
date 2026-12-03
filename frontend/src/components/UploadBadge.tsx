import { isActive, overallProgress } from '../upload/queue';
import { useUploads } from '../upload/UploadContext';

/** Small top bar indicator while the upload queue is running; opens the dialog on click. */
export function UploadBadge({ onOpen }: { onOpen: () => void }) {
  const uploads = useUploads();
  if (!uploads.active) return null;
  const total = uploads.items.length;
  const finished = uploads.items.filter((item) => !isActive(item)).length;
  const percent = Math.floor(overallProgress(uploads.items) * 100);
  return (
    <button type="button" className="upload-badge" onClick={onOpen} title="Show upload queue">
      <span>
        Uploading {finished}/{total}
      </span>
      <span className="meter" role="progressbar" aria-label="Upload progress" aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent}>
        <span className="meter-fill" style={{ width: `${percent}%` }} />
      </span>
    </button>
  );
}
