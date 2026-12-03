import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Backup, BackupConnectionTest, BackupRunning, BackupStatus } from '../api/types';
import { BACKUP_KEY, BACKUP_SNAPSHOTS_KEY, LIBRARIES_KEY } from '../hooks/adminKeys';
import { JOBS_KEY } from '../hooks/jobs';
import { toBackupForm, toBackupSettings, type BackupForm } from '../util/backupForm';
import { errorMessage } from '../util/errors';
import { formatDuration, formatInstant, humanSize } from '../util/format';
import { BackupSettingsForm } from './BackupSettingsForm';
import { ErrorBlock, LoadingBlock } from './Status';
import { useToast } from './Toast';

const RUNNING_POLL_MS = 2000;
const IDLE_POLL_MS = 30000;
const numbers = new Intl.NumberFormat('en-GB');
const retry = (count: number, error: unknown) => !isApiError(error) && count < 2;

/** "1.2 GB of 30 GB · 1,234 of 5,000 files · about 12:34 left"; parts restic has not reported yet are left out. */
function progressText(running: BackupRunning): string {
  const parts: string[] = [];
  if (running.bytesDone !== null && running.totalBytes !== null) parts.push(`${humanSize(running.bytesDone)} of ${humanSize(running.totalBytes)}`);
  if (running.filesDone !== null && running.totalFiles !== null) {
    parts.push(`${numbers.format(running.filesDone)} of ${numbers.format(running.totalFiles)} files`);
  }
  if (running.secondsRemaining !== null && running.secondsRemaining > 0) parts.push(`about ${formatDuration(running.secondsRemaining * 1000)} left`);
  return parts.join(' · ');
}

function RunningPanel({ running, onCancel, cancelling }: { running: BackupRunning; onCancel: () => void; cancelling: boolean }) {
  const label = running.kind === 'BACKUP' ? 'Backup running' : 'Check running';
  const detail = progressText(running);
  return (
    <div className="backup-running" role="status" aria-label={label}>
      <strong>
        {label}: {running.phase}
      </strong>
      {running.percent !== null ? <progress value={running.percent} max={1} aria-label={label} /> : <progress aria-label={label} />}
      {detail !== '' && <span className="hint">{detail}</span>}
      <span className="hint">Started {formatInstant(running.startedAt)}</span>
      <button type="button" className="btn btn-small" disabled={cancelling} onClick={onCancel}>
        Cancel
      </button>
    </div>
  );
}

function Outcome({ at, ok, message, never }: { at: string | null; ok: boolean | null; message: string | null; never: string }) {
  if (at === null || ok === null) return <dd className="muted">{never}</dd>;
  return (
    <dd>
      <span className={`kind-badge ${ok ? 'job-succeeded' : 'job-failed'}`}>{ok ? 'OK' : 'Failed'}</span> {formatInstant(at)}
      {message !== null && <span className={ok ? 'backup-message' : 'backup-message error-text'}>{message}</span>}
    </dd>
  );
}

function StatusList({ status }: { status: BackupStatus }) {
  const failedSinceSuccess = status.lastBackupOk === false && status.lastSuccessAt !== null;
  return (
    <dl className="backup-status">
      <dt>Last backup</dt>
      <Outcome at={status.lastBackupFinishedAt} ok={status.lastBackupOk} message={status.lastBackupMessage} never="none yet" />
      {failedSinceSuccess && status.lastSuccessAt !== null && (
        <>
          <dt>Last successful backup</dt>
          <dd>{formatInstant(status.lastSuccessAt)}</dd>
        </>
      )}
      <dt>Next backup</dt>
      <dd className={status.nextRunAt === null ? 'muted' : undefined}>
        {status.nextRunAt === null ? 'not scheduled' : formatInstant(status.nextRunAt)}
      </dd>
      <dt>Last check</dt>
      <Outcome at={status.lastCheckFinishedAt} ok={status.lastCheckOk} message={status.lastCheckMessage} never="none yet" />
      <dt>Size in the storage</dt>
      <dd className={status.repositoryBytes === null ? 'muted' : undefined}>
        {status.repositoryBytes === null ? 'unknown until the first backup' : humanSize(status.repositoryBytes)}
      </dd>
    </dl>
  );
}

function Snapshots() {
  const queryClient = useQueryClient();
  const snapshots = useQuery({ queryKey: BACKUP_SNAPSHOTS_KEY, queryFn: () => api.backupSnapshots(), retry: false });
  const refresh = useMutation({
    mutationFn: () => api.backupSnapshots(true),
    onSuccess: (list) => queryClient.setQueryData(BACKUP_SNAPSHOTS_KEY, list),
  });
  const error = refresh.error ?? snapshots.error;
  return (
    <div className="backup-snapshots">
      <div className="backup-actions">
        <h3>Snapshots</h3>
        <button type="button" className="btn btn-small" disabled={refresh.isPending || snapshots.isPending} onClick={() => refresh.mutate()}>
          {refresh.isPending ? 'Reading…' : 'Refresh'}
        </button>
      </div>
      {snapshots.isPending && <p className="muted">Reading the repository…</p>}
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error)}
        </p>
      )}
      {snapshots.isSuccess && snapshots.data.length === 0 && <p className="muted">No snapshots yet.</p>}
      {snapshots.isSuccess && snapshots.data.length > 0 && (
        <div className="job-list">
          <table className="table">
            <thead>
              <tr>
                <th>Taken</th>
                <th>Contains</th>
                <th>Added to the storage</th>
                <th>Id</th>
              </tr>
            </thead>
            <tbody>
              {snapshots.data.map((snapshot) => (
                <tr key={snapshot.id}>
                  <td className="nowrap">{formatInstant(snapshot.time)}</td>
                  <td>
                    {snapshot.bytes === null ? '' : humanSize(snapshot.bytes)}
                    {snapshot.files === null ? '' : ` in ${numbers.format(snapshot.files)} files`}
                  </td>
                  <td>{snapshot.bytesAdded === null ? '' : humanSize(snapshot.bytesAdded)}</td>
                  <td>
                    <code>{snapshot.id.slice(0, 8)}</code>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

/** The admin's restic backup: how the last runs went, the actions, every setting and the snapshots. */
export function BackupSection() {
  const queryClient = useQueryClient();
  const toast = useToast();
  const backup = useQuery({
    queryKey: BACKUP_KEY,
    queryFn: api.getBackup,
    retry,
    refetchInterval: (query) => (query.state.data?.status.running ? RUNNING_POLL_MS : IDLE_POLL_MS),
  });
  const libraries = useQuery({ queryKey: LIBRARIES_KEY, queryFn: api.listLibraries, retry });
  // null while the form shows what the server has; set once the admin edits.
  const [edited, setEdited] = useState<BackupForm | null>(null);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [test, setTest] = useState<BackupConnectionTest | null>(null);

  const refreshAll = () => {
    void queryClient.invalidateQueries({ queryKey: BACKUP_KEY, exact: true });
    void queryClient.invalidateQueries({ queryKey: JOBS_KEY });
  };
  const save = useMutation({
    mutationFn: (form: BackupForm) => api.saveBackup(toBackupSettings(form)),
    onSuccess: (saved) => {
      queryClient.setQueryData<Backup>(BACKUP_KEY, saved);
      // Another destination has other snapshots.
      void queryClient.invalidateQueries({ queryKey: BACKUP_SNAPSHOTS_KEY });
      void queryClient.invalidateQueries({ queryKey: JOBS_KEY });
      setEdited(null);
      setSaveError(null);
      setTest(null);
      toast.show('Backup settings saved');
    },
    onError: (e) => setSaveError(errorMessage(e)),
  });
  const run = useMutation({
    mutationFn: api.runBackup,
    onSuccess: () => {
      toast.show('Backup started');
      refreshAll();
    },
    onError: (e) => toast.show(errorMessage(e), 'error'),
  });
  const check = useMutation({
    mutationFn: api.checkBackup,
    onSuccess: () => {
      toast.show('Check started');
      refreshAll();
    },
    onError: (e) => toast.show(errorMessage(e), 'error'),
  });
  const cancel = useMutation({
    mutationFn: api.cancelBackup,
    onSuccess: () => {
      toast.show('Stopping…');
      refreshAll();
    },
    onError: (e) => toast.show(errorMessage(e), 'error'),
  });
  const tryConnection = useMutation({
    mutationFn: api.testBackup,
    onSuccess: setTest,
    onError: (e) => setTest({ ok: false, repositoryExists: false, message: errorMessage(e) }),
  });

  const data = backup.data;
  const configured = data !== undefined && data.settings !== null;
  const running = data?.status.running ?? null;
  const wasRunning = useRef(false);
  useEffect(() => {
    // A run that just ended changed the snapshots and finished a job.
    if (wasRunning.current && running === null) {
      void queryClient.invalidateQueries({ queryKey: BACKUP_SNAPSHOTS_KEY });
      void queryClient.invalidateQueries({ queryKey: JOBS_KEY });
    }
    wasRunning.current = running !== null;
  }, [running, queryClient]);
  // Actions use what is saved, so unsaved edits come first.
  const blocked = !configured || running !== null || edited !== null || data.status.resticVersion === null;

  return (
    <section className="card" aria-labelledby="backup-heading">
      <h2 id="backup-heading">Backup</h2>
      <p className="hint">
        Encrypted, deduplicated backups of the whole server with restic to a storage of your choice: originals and edits of all users, the
        database and, if you like, the read-only libraries. Restoring is done with restic on the command line; the steps are in{' '}
        <code>docs/BACKUP.md</code>.
      </p>
      {backup.isPending && <LoadingBlock label="Loading backup" />}
      {backup.isError && <ErrorBlock error={backup.error} onRetry={() => void backup.refetch()} />}
      {data !== undefined && (
        <>
          {data.status.resticVersion === null ? (
            <p className="form-error" role="alert">
              restic cannot be run on the server, so backups will not work yet. Install it there (Arch Linux: <code>pacman -S restic</code>) or
              set <code>SMEGSHOTS_RESTIC</code> to its path.
            </p>
          ) : (
            <p className="hint">restic {data.status.resticVersion} on the server.</p>
          )}
          {!configured && <p className="muted">No backup is set up yet. Fill in the settings and save them.</p>}
          {configured && <StatusList status={data.status} />}
          {running !== null && <RunningPanel running={running} cancelling={cancel.isPending} onCancel={() => cancel.mutate()} />}
          {configured && (
            <>
              <div className="backup-actions">
                <button type="button" className="btn btn-primary" disabled={blocked || run.isPending} onClick={() => run.mutate()}>
                  Back up now
                </button>
                <button type="button" className="btn" disabled={blocked || check.isPending} onClick={() => check.mutate()}>
                  Check now
                </button>
                <button
                  type="button"
                  className="btn"
                  disabled={edited !== null || tryConnection.isPending || data.status.resticVersion === null}
                  onClick={() => {
                    setTest(null);
                    tryConnection.mutate();
                  }}
                >
                  {tryConnection.isPending ? 'Testing…' : 'Test connection'}
                </button>
                {edited !== null && <span className="hint">Save the settings first.</span>}
              </div>
              {test !== null && (
                <p className={test.ok ? 'backup-test' : 'form-error'} role="status">
                  {test.message}
                </p>
              )}
            </>
          )}
          <BackupSettingsForm
            backup={data}
            form={edited ?? toBackupForm(data.settings)}
            libraries={libraries.data ?? []}
            saving={save.isPending}
            error={saveError}
            onChange={setEdited}
            onSubmit={() => save.mutate(edited ?? toBackupForm(data.settings))}
          />
          {configured && data.status.resticVersion !== null && <Snapshots />}
        </>
      )}
    </section>
  );
}
