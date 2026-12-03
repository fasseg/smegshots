import { errorMessage } from '../util/errors';

export function LoadingBlock({ label = 'Loading' }: { label?: string }) {
  return (
    <div className="status-block" role="status">
      <span className="spinner" aria-hidden="true" />
      <span>{label}…</span>
    </div>
  );
}

export function ErrorBlock({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  return (
    <div className="status-block status-error" role="alert">
      <span>{errorMessage(error)}</span>
      {onRetry !== undefined && (
        <button type="button" className="btn" onClick={onRetry}>
          Retry
        </button>
      )}
    </div>
  );
}

export function EmptyBlock({ children }: { children: string }) {
  return <div className="status-block status-empty">{children}</div>;
}

/** Empty state of a filtered list with a button that drops the filter. */
export function FilteredEmptyBlock({ message, onShowAll }: { message: string; onShowAll: () => void }) {
  return (
    <div className="status-block status-empty">
      <span>{message}</span>
      <button type="button" className="btn" onClick={onShowAll}>
        Show all
      </button>
    </div>
  );
}
