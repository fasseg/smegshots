import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Library, LibraryIssue, LibraryIssueKind } from '../api/types';
import { copyText } from '../util/clipboard';
import { formatInstant } from '../util/format';
import { Dialog } from './Dialog';
import { ErrorBlock, LoadingBlock } from './Status';
import { useToast } from './Toast';

type KindFilter = 'all' | LibraryIssueKind;

const FILTERS: readonly { value: KindFilter; label: string }[] = [
  { value: 'all', label: 'All' },
  { value: 'ERROR', label: 'Errors' },
  { value: 'DUPLICATE', label: 'Duplicates' },
];
const KIND_LABEL: Record<LibraryIssueKind, string> = { ERROR: 'Error', DUPLICATE: 'Duplicate' };
// The server keeps at most this many entries per scan.
const MAX_ISSUES = 2000;

/** Query key of a library's issue log; changes with every scan start and finish so the log refetches. */
const issuesKey = (library: Library) => ['admin', 'libraries', library.id, 'issues', library.lastScanStartedAt, library.lastScanFinishedAt] as const;

const issueLine = (issue: LibraryIssue) => `${issue.occurredAt}\t${issue.kind}\t${issue.path}\t${issue.message}`;

interface ScanLogDialogProps {
  /** The library whose log is shown; null closes the dialog. Pass the live row so a finished rescan refetches. */
  library: Library | null;
  onClose: () => void;
}

export function ScanLogDialog({ library, onClose }: ScanLogDialogProps) {
  return (
    <Dialog open={library !== null} title={`Scan log: ${library?.name ?? ''}`} onClose={onClose} className="dialog-log">
      {library !== null && <ScanLog library={library} onClose={onClose} />}
    </Dialog>
  );
}

function ScanLog({ library, onClose }: { library: Library; onClose: () => void }) {
  const toast = useToast();
  const [filter, setFilter] = useState<KindFilter>('all');
  const issues = useQuery({
    queryKey: issuesKey(library),
    queryFn: () => api.libraryIssues(library.id),
    retry: (count, error) => !isApiError(error) && count < 2,
  });
  const all = issues.data ?? [];
  const shown = filter === 'all' ? all : all.filter((issue) => issue.kind === filter);
  const count = (value: KindFilter) => (value === 'all' ? all.length : all.filter((issue) => issue.kind === value).length);

  const copy = async () => {
    try {
      await copyText(shown.map(issueLine).join('\n'));
      toast.show(`Copied ${shown.length} line${shown.length === 1 ? '' : 's'}`);
    } catch (error) {
      toast.show(error instanceof Error ? error.message : 'Copy failed', 'error');
    }
  };

  return (
    <>
      <p className="hint">
        {library.scanning
          ? 'A scan is running; the log refreshes when it finishes.'
          : library.lastScanFinishedAt === null
            ? 'No finished scan yet.'
            : `Latest scan finished ${formatInstant(library.lastScanFinishedAt)}.`}
      </p>
      <div className="scan-log-toolbar">
        <div className="segmented" role="group" aria-label="Issue filter">
          {FILTERS.map((option) => (
            <button key={option.value} type="button" className="segmented-option" aria-pressed={filter === option.value} onClick={() => setFilter(option.value)}>
              {option.label} ({count(option.value)})
            </button>
          ))}
        </div>
        <span className="spacer" />
        <button type="button" className="btn btn-small" disabled={shown.length === 0} onClick={() => void copy()}>
          Copy as text
        </button>
      </div>
      {issues.isPending && <LoadingBlock label="Loading log" />}
      {issues.isError && <ErrorBlock error={issues.error} onRetry={() => void issues.refetch()} />}
      {issues.isSuccess && shown.length === 0 && (
        <p className="muted scan-log-empty">{all.length === 0 ? 'No issues in the latest scan.' : 'No entries of this kind.'}</p>
      )}
      {issues.isSuccess && shown.length > 0 && (
        <div className="scan-log">
          <table className="table" aria-label="Scan issues">
            <thead>
              <tr>
                <th>Kind</th>
                <th>Path</th>
                <th>Message</th>
                <th>Time</th>
              </tr>
            </thead>
            <tbody>
              {shown.map((issue, index) => (
                <tr key={`${issue.kind}-${issue.path}-${index}`}>
                  <td>
                    <span className={`kind-badge kind-${issue.kind.toLowerCase()}`}>{KIND_LABEL[issue.kind]}</span>
                  </td>
                  <td>
                    <code>{issue.path}</code>
                  </td>
                  <td>{issue.message}</td>
                  <td className="nowrap">{formatInstant(issue.occurredAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {all.length >= MAX_ISSUES && <p className="hint">The server keeps the first {MAX_ISSUES} entries of a scan.</p>}
      <div className="dialog-actions">
        <button type="button" className="btn" onClick={onClose}>
          Close
        </button>
      </div>
    </>
  );
}
