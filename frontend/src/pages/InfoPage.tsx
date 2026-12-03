import { useQuery } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { ServerInfo, Stats } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { ErrorBlock, LoadingBlock } from '../components/Status';
import { formatInstant, humanSize } from '../util/format';

const HEALTH_POLL_MS = 30_000;

export function InfoPage() {
  const { user } = useAuth();
  const health = useQuery({ queryKey: ['health'], queryFn: api.health, retry: false, refetchInterval: HEALTH_POLL_MS });
  const stats = useQuery({ queryKey: ['me', 'stats'], queryFn: api.stats, retry: (count, error) => !isApiError(error) && count < 2 });
  const connected = health.isSuccess && health.data.status === 'UP';
  const healthLabel = health.isPending ? 'Checking…' : connected ? 'Connected' : 'Unreachable';

  return (
    <div className="wide">
      <h1>Info</h1>
      <section className="card" aria-labelledby="host-heading">
        <h2 id="host-heading">Host connection</h2>
        <dl className="kv">
          <div className="kv-row">
            <dt>Host</dt>
            <dd>
              <code>{window.location.origin}</code>
            </dd>
          </div>
          <div className="kv-row">
            <dt>Backend</dt>
            <dd className={connected ? 'health-up' : health.isPending ? undefined : 'error-text'}>{healthLabel}</dd>
          </div>
          <div className="kv-row">
            <dt>Backend address</dt>
            <dd>
              {stats.isSuccess ? <BackendAddress server={stats.data.server} /> : <span className="muted">unknown</span>}
            </dd>
          </div>
          <div className="kv-row">
            <dt>Signed in as</dt>
            <dd>{user?.username}</dd>
          </div>
          <div className="kv-row">
            <dt>Role</dt>
            <dd>{user?.admin ? 'admin' : 'user'}</dd>
          </div>
        </dl>
      </section>
      <section className="card" aria-labelledby="library-heading">
        <h2 id="library-heading">Library</h2>
        {stats.isPending && <LoadingBlock label="Loading figures" />}
        {stats.isError && <ErrorBlock error={stats.error} onRetry={() => void stats.refetch()} />}
        {stats.isSuccess && <Figures stats={stats.data} />}
      </section>
      <section className="card" aria-labelledby="ro-libraries-heading">
        <h2 id="ro-libraries-heading">Read-only libraries</h2>
        {stats.isPending && <LoadingBlock label="Loading libraries" />}
        {stats.isError && <ErrorBlock error={stats.error} onRetry={() => void stats.refetch()} />}
        {stats.isSuccess && stats.data.libraries.length === 0 && <p className="muted">No read-only libraries.</p>}
        {stats.isSuccess && stats.data.libraries.length > 0 && (
          <table className="table">
            <thead>
              <tr>
                <th>Name</th>
                <th>Path</th>
                <th>Files</th>
                <th>Last scan finished</th>
                <th>Error</th>
              </tr>
            </thead>
            <tbody>
              {stats.data.libraries.map((library) => (
                <tr key={library.id}>
                  <td>{library.name}</td>
                  <td>
                    <code>{library.path}</code>
                  </td>
                  <td>{library.fileCount}</td>
                  <td>{library.lastScanFinishedAt === null ? 'never' : formatInstant(library.lastScanFinishedAt)}</td>
                  <td className="error-text">{library.lastScanError ?? ''}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </div>
  );
}

function Figures({ stats }: { stats: Stats }) {
  const hasDisk = stats.storageTotalBytes > 0;
  const used = Math.max(0, stats.storageTotalBytes - stats.storageFreeBytes);
  const usedPercent = hasDisk ? Math.min(100, Math.round((used / stats.storageTotalBytes) * 100)) : 0;
  const diskLabel = hasDisk ? `${humanSize(stats.storageFreeBytes)} free of ${humanSize(stats.storageTotalBytes)}` : 'unavailable';
  return (
    <>
      <dl className="stat-grid">
        <Figure label="Photos" value={stats.photos.toLocaleString('en-GB')} />
        <Figure label="Videos" value={stats.videos.toLocaleString('en-GB')} />
        <Figure label="In trash" value={stats.trashed.toLocaleString('en-GB')} />
        <Figure label="Hidden" value={stats.hidden.toLocaleString('en-GB')} />
        <Figure label="Uploads" value={humanSize(stats.uploadedBytes)} />
        <Figure label="Read-only libraries" value={humanSize(stats.externalBytes)} />
      </dl>
      <div className="disk">
        <div className="disk-label">
          <span>Server disk</span>
          <span>{diskLabel}</span>
        </div>
        <div className="meter" role="meter" aria-label="Server disk used" aria-valuemin={0} aria-valuemax={100} aria-valuenow={usedPercent} aria-valuetext={`${usedPercent}% used`}>
          <div className="meter-fill" style={{ width: `${usedPercent}%` }} />
        </div>
      </div>
    </>
  );
}

function Figure({ label, value }: { label: string; value: string }) {
  return (
    <div className="stat">
      <dt>{label}</dt>
      <dd>{value}</dd>
    </div>
  );
}

function BackendAddress({ server }: { server: ServerInfo }) {
  const port = server.port > 0 ? String(server.port) : '?';
  const endpoints = server.addresses.map((address) => (address.includes(':') ? `[${address}]:${port}` : `${address}:${port}`));
  return (
    <>
      {server.hostname && <span>{server.hostname} </span>}
      {endpoints.length === 0 && <span className="muted">no addresses reported</span>}
      {endpoints.map((endpoint) => (
        <code key={endpoint} className="endpoint">
          {endpoint}
        </code>
      ))}
    </>
  );
}
