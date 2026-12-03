import { useState, type FormEvent, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/endpoints';
import { isApiError } from '../api/client';
import type { Backup, BackupCompression, BackupDestinationType, DayOfWeek, Library } from '../api/types';
import { BACKUP_SSH_KEY } from '../hooks/adminKeys';
import { DAYS, generatePassword, type BackupForm } from '../util/backupForm';
import { errorMessage } from '../util/errors';
import { useToast } from './Toast';

const TYPES: readonly { value: BackupDestinationType; label: string }[] = [
  { value: 'SFTP', label: 'SFTP (Hetzner Storage Box, any SSH server)' },
  { value: 'S3', label: 'S3-compatible (Hetzner Object Storage, Backblaze B2, IDrive e2, OVHcloud, Wasabi, …)' },
  { value: 'B2', label: 'Backblaze B2 (native API)' },
  { value: 'REST', label: 'restic REST server' },
  { value: 'LOCAL', label: 'Directory on the server (mounted disk or NAS)' },
  { value: 'CUSTOM', label: 'Other (any restic repository)' },
];
const ALL_DAYS = DAYS.map((day) => day.value);

interface Props {
  backup: Backup;
  form: BackupForm;
  libraries: readonly Library[];
  saving: boolean;
  error: string | null;
  onChange: (form: BackupForm) => void;
  onSubmit: () => void;
}

function Text({
  label,
  value,
  onChange,
  ...input
}: { label: string; value: string; onChange: (value: string) => void } & Omit<React.InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange'>) {
  return (
    <label className="field">
      <span>{label}</span>
      <input value={value} onChange={(e) => onChange(e.target.value)} autoComplete="off" {...input} />
    </label>
  );
}

function Check({ label, checked, onChange }: { label: ReactNode; checked: boolean; onChange: (checked: boolean) => void }) {
  return (
    <label className="field field-inline">
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      <span>{label}</span>
    </label>
  );
}

/** The server's public SSH key with the command that installs it at the destination. */
function SshKeyPanel({ user, host, port }: { user: string; host: string; port: string }) {
  const toast = useToast();
  const key = useQuery({ queryKey: BACKUP_SSH_KEY, queryFn: api.backupSshKey, retry: (count, error) => !isApiError(error) && count < 2, staleTime: Infinity });
  const login = `${user.trim() === '' ? 'USER' : user.trim()}@${host.trim() === '' ? 'HOST' : host.trim()}`;
  const copy = () => {
    if (key.data === undefined) return;
    navigator.clipboard.writeText(key.data.publicKey).then(
      () => toast.show('Public key copied'),
      () => toast.show('Could not copy; select the key and copy it by hand', 'error'),
    );
  };
  return (
    <div className="backup-key">
      <p className="hint">
        The server logs in with its own SSH key, never with a password. Install this public key at the destination once; it is not a secret.
      </p>
      {key.isPending && <p className="muted">Creating the key…</p>}
      {key.isError && (
        <p className="form-error" role="alert">
          {errorMessage(key.error)}
        </p>
      )}
      {key.isSuccess && (
        <>
          <code className="backup-code" aria-label="Public SSH key of the server">
            {key.data.publicKey}
          </code>
          <button type="button" className="btn btn-small" onClick={copy}>
            Copy public key
          </button>
          <p className="hint">
            Hetzner Storage Box: enable SSH support for the box, then run this on any computer and enter the box&apos;s password once:
          </p>
          <code className="backup-code">{`echo '${key.data.publicKey}' | ssh -p${port.trim() === '' ? '23' : port.trim()} ${login} install-ssh-key`}</code>
          <p className="hint">
            Other SSH servers: append the key to <code>~/.ssh/authorized_keys</code> of the user. The host&apos;s key is trusted on the first
            connection and has to stay the same afterwards.
          </p>
        </>
      )}
    </div>
  );
}

function DestinationFields({ backup, form, set }: { backup: Backup; form: BackupForm; set: (patch: Partial<BackupForm>) => void }) {
  const stored = backup.secretKeySet && backup.settings?.destination.type === form.type;
  const secretPlaceholder = stored ? 'stored; enter a new one to replace it' : undefined;
  switch (form.type) {
    case 'SFTP':
      return (
        <>
          <div className="backup-grid">
            <Text label="Host" value={form.host} onChange={(host) => set({ host })} required placeholder="u123456.your-storagebox.de" />
            <Text label="Port" value={form.port} onChange={(port) => set({ port })} type="number" min={1} max={65535} placeholder="22" />
            <Text label="User" value={form.user} onChange={(user) => set({ user })} required placeholder="u123456" />
            <Text label="Path of the repository" value={form.path} onChange={(path) => set({ path })} required placeholder="smegshots" />
          </div>
          <p className="hint">
            Hetzner Storage Box: host <code>&lt;user&gt;.your-storagebox.de</code>, port 23. A path without a leading slash is relative to the
            login directory.
          </p>
          <SshKeyPanel user={form.user} host={form.host} port={form.port} />
        </>
      );
    case 'S3':
      return (
        <>
          <div className="backup-grid">
            <Text label="Endpoint" value={form.endpoint} onChange={(endpoint) => set({ endpoint })} required placeholder="fsn1.your-objectstorage.com" />
            <Text label="Bucket" value={form.bucket} onChange={(bucket) => set({ bucket })} required />
            <Text label="Path inside the bucket (optional)" value={form.path} onChange={(path) => set({ path })} />
            <Text label="Region (optional)" value={form.region} onChange={(region) => set({ region })} />
            <Text label="Access key" value={form.accessKey} onChange={(accessKey) => set({ accessKey })} required />
            <Text
              label="Secret key"
              value={form.secretKey}
              onChange={(secretKey) => set({ secretKey })}
              type="password"
              required={!stored}
              placeholder={secretPlaceholder}
              autoComplete="new-password"
            />
          </div>
          <p className="hint">
            The endpoint is the provider&apos;s S3 address without the bucket, e.g. <code>s3.eu-central-003.backblazeb2.com</code> for Backblaze B2
            or <code>s3.eu-central-1.wasabisys.com</code> for Wasabi.
          </p>
        </>
      );
    case 'B2':
      return (
        <>
          <div className="backup-grid">
            <Text label="Bucket" value={form.bucket} onChange={(bucket) => set({ bucket })} required />
            <Text label="Path inside the bucket (optional)" value={form.path} onChange={(path) => set({ path })} />
            <Text label="Key id" value={form.accessKey} onChange={(accessKey) => set({ accessKey })} required />
            <Text
              label="Application key"
              value={form.secretKey}
              onChange={(secretKey) => set({ secretKey })}
              type="password"
              required={!stored}
              placeholder={secretPlaceholder}
              autoComplete="new-password"
            />
          </div>
          <p className="hint">restic&apos;s documentation recommends reaching Backblaze B2 through its S3-compatible API instead; choose that above.</p>
        </>
      );
    case 'REST':
      return (
        <div className="backup-grid">
          <Text label="URL of the repository" value={form.url} onChange={(url) => set({ url })} required type="url" placeholder="https://backup.example:8000/smegshots" />
          <Text label="User (optional)" value={form.accessKey} onChange={(accessKey) => set({ accessKey })} />
          <Text
            label="Password of that user"
            value={form.secretKey}
            onChange={(secretKey) => set({ secretKey })}
            type="password"
            placeholder={secretPlaceholder}
            autoComplete="new-password"
          />
        </div>
      );
    case 'LOCAL':
      return (
        <>
          <Text label="Absolute path on the server" value={form.path} onChange={(path) => set({ path })} required placeholder="/mnt/backup/smegshots" />
          <p className="hint">
            The server process must be able to write there. A directory on the same disk as the photos does not protect against losing that disk.
          </p>
        </>
      );
    case 'CUSTOM':
      return (
        <>
          <Text label="Repository, as restic takes it" value={form.repository} onChange={(repository) => set({ repository })} required placeholder="rclone:remote:smegshots" />
          <p className="hint">
            For backends without a form here, e.g. <code>rclone:</code>, <code>azure:</code>, <code>gs:</code> or <code>swift:</code>. Their
            credentials go into the environment variables under Advanced.
          </p>
        </>
      );
  }
}

/** Every setting of the backup; the parent holds the form state and saves it. */
export function BackupSettingsForm({ backup, form, libraries, saving, error, onChange, onSubmit }: Props) {
  const [showPassword, setShowPassword] = useState(false);
  const set = (patch: Partial<BackupForm>) => onChange({ ...form, ...patch });
  const submit = (event: FormEvent) => {
    event.preventDefault();
    onSubmit();
  };
  const activeDays = form.days.length === 0 ? ALL_DAYS : form.days;
  const toggleDay = (day: DayOfWeek) => {
    const next = ALL_DAYS.filter((d) => (d === day ? !activeDays.includes(d) : activeDays.includes(d)));
    // At least one day stays; all seven are stored as "every day".
    if (next.length > 0) set({ days: next.length === ALL_DAYS.length ? [] : next });
  };
  const toggleLibrary = (id: string, checked: boolean) =>
    set({ libraryIds: checked ? [...form.libraryIds, id] : form.libraryIds.filter((other) => other !== id) });

  return (
    <form className="backup-form" onSubmit={submit} aria-label="Backup settings">
      <fieldset className="backup-group">
        <legend>Destination</legend>
        <label className="field">
          <span>Kind of storage</span>
          <select value={form.type} onChange={(e) => set({ type: e.target.value as BackupDestinationType, secretKey: '' })}>
            {TYPES.map((type) => (
              <option key={type.value} value={type.value}>
                {type.label}
              </option>
            ))}
          </select>
        </label>
        <DestinationFields backup={backup} form={form} set={set} />
      </fieldset>

      <fieldset className="backup-group">
        <legend>Encryption</legend>
        <label className="field">
          <span>Encryption password</span>
          <input
            type={showPassword ? 'text' : 'password'}
            value={form.password}
            onChange={(e) => set({ password: e.target.value })}
            required={!backup.passwordSet}
            placeholder={backup.passwordSet ? 'stored; enter a new one to replace it' : undefined}
            autoComplete="new-password"
          />
        </label>
        <div className="backup-actions">
          <button
            type="button"
            className="btn btn-small"
            onClick={() => {
              set({ password: generatePassword() });
              setShowPassword(true);
            }}
          >
            Generate a password
          </button>
          <button type="button" className="btn btn-small" onClick={() => setShowPassword(!showPassword)} aria-pressed={showPassword}>
            {showPassword ? 'Hide' : 'Show'}
          </button>
        </div>
        <p className="hint">
          restic encrypts everything on this server before it is uploaded, file names included; the storage provider only ever holds
          ciphertext. <strong>Keep a copy of this password somewhere else.</strong> Without it the backup cannot be restored, and the server
          never shows it again. Entering a new one here does not change the password of a repository that already exists.
        </p>
      </fieldset>

      <fieldset className="backup-group">
        <legend>What to back up</legend>
        <p className="hint">Originals and saved edits of all users are always included.</p>
        <Check
          label="Database (users, albums, ratings, hidden and trash state; needs pg_dump on the server)"
          checked={form.database}
          onChange={(database) => set({ database })}
        />
        <Check
          label="Thumbnails and previews (can be generated again after a restore, which takes a while)"
          checked={form.derivatives}
          onChange={(derivatives) => set({ derivatives })}
        />
        {libraries.length > 0 && (
          <div className="backup-libraries" role="group" aria-label="Read-only libraries to include">
            <span className="hint">Read-only libraries, if they have no backup of their own:</span>
            {libraries.map((library) => (
              <Check
                key={library.id}
                label={
                  <>
                    {library.name} <code>{library.path}</code>
                  </>
                }
                checked={form.libraryIds.includes(library.id)}
                onChange={(checked) => toggleLibrary(library.id, checked)}
              />
            ))}
          </div>
        )}
        <label className="field">
          <span>Exclude patterns, one per line (optional)</span>
          <textarea rows={2} value={form.excludes} onChange={(e) => set({ excludes: e.target.value })} placeholder="*.tmp" />
        </label>
      </fieldset>

      <fieldset className="backup-group">
        <legend>Schedule</legend>
        <Check label="Back up automatically" checked={form.scheduleEnabled} onChange={(scheduleEnabled) => set({ scheduleEnabled })} />
        <div className="backup-row">
          <Text label="Time of day (server time)" value={form.time} onChange={(time) => set({ time })} type="time" required />
          <div className="field">
            <span id="backup-days-label">Days</span>
            <div className="segmented" role="group" aria-labelledby="backup-days-label">
              {DAYS.map((day) => (
                <button
                  key={day.value}
                  type="button"
                  className="segmented-option"
                  aria-pressed={activeDays.includes(day.value)}
                  aria-label={day.label}
                  onClick={() => toggleDay(day.value)}
                >
                  {day.short}
                </button>
              ))}
            </div>
          </div>
        </div>
        <p className="hint">A run the server was switched off for is made up shortly after it starts again.</p>
      </fieldset>

      <fieldset className="backup-group">
        <legend>Keep</legend>
        <div className="backup-grid backup-grid-narrow">
          <Text label="Last" value={form.keepLast} onChange={(keepLast) => set({ keepLast })} type="number" min={0} max={9999} />
          <Text label="Daily" value={form.keepDaily} onChange={(keepDaily) => set({ keepDaily })} type="number" min={0} max={9999} />
          <Text label="Weekly" value={form.keepWeekly} onChange={(keepWeekly) => set({ keepWeekly })} type="number" min={0} max={9999} />
          <Text label="Monthly" value={form.keepMonthly} onChange={(keepMonthly) => set({ keepMonthly })} type="number" min={0} max={9999} />
          <Text label="Yearly" value={form.keepYearly} onChange={(keepYearly) => set({ keepYearly })} type="number" min={0} max={9999} />
        </div>
        <Check label="Delete the data of removed snapshots from the storage (prune)" checked={form.prune} onChange={(prune) => set({ prune })} />
        <p className="hint">
          After each backup, snapshots outside these rules are removed: the last N, and one per day, week, month and year for that many of
          them. With every field empty all snapshots stay. Snapshots only store what changed, so keeping many costs little.
        </p>
      </fieldset>

      <fieldset className="backup-group">
        <legend>Integrity check</legend>
        <Check label="Check the repository after the scheduled backup of one day a week" checked={form.checkEnabled} onChange={(checkEnabled) => set({ checkEnabled })} />
        <div className="backup-row">
          <label className="field">
            <span>Day</span>
            <select value={form.checkDay} onChange={(e) => set({ checkDay: e.target.value as DayOfWeek })}>
              {DAYS.map((day) => (
                <option key={day.value} value={day.value}>
                  {day.label}
                </option>
              ))}
            </select>
          </label>
          <Text
            label="Share of the stored data to download and verify (%)"
            value={form.readDataPercent}
            onChange={(readDataPercent) => set({ readDataPercent })}
            type="number"
            min={0}
            max={100}
          />
        </div>
        <p className="hint">
          0 % checks the structure only. Each run verifies a different random part; where downloads cost money, keep the share small.
        </p>
      </fieldset>

      <details className="backup-group backup-advanced">
        <summary>Advanced</summary>
        <div className="backup-row">
          <Text
            label="Upload limit in KiB/s (empty: none)"
            value={form.uploadLimitKib}
            onChange={(uploadLimitKib) => set({ uploadLimitKib })}
            type="number"
            min={0}
          />
          <label className="field">
            <span>Compression</span>
            <select value={form.compression} onChange={(e) => set({ compression: e.target.value as BackupCompression })}>
              <option value="AUTO">Automatic</option>
              <option value="MAX">Maximum (slower)</option>
              <option value="OFF">Off</option>
            </select>
          </label>
        </div>
        <label className="field">
          <span>Environment variables for restic, one NAME=value per line</span>
          <textarea rows={3} value={form.environment} onChange={(e) => set({ environment: e.target.value })} placeholder="AZURE_ACCOUNT_NAME=…" spellCheck={false} />
        </label>
        <p className="hint">Stored values are not shown. A line that ends after the equals sign keeps its stored value; removing the line removes the variable.</p>
        <label className="field">
          <span>restic options (-o), one key=value per line</span>
          <textarea rows={2} value={form.options} onChange={(e) => set({ options: e.target.value })} placeholder="s3.bucket-lookup=path" spellCheck={false} />
        </label>
      </details>

      {error !== null && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <div className="backup-actions">
        <button type="submit" className="btn btn-primary" disabled={saving}>
          {saving ? 'Saving…' : 'Save backup settings'}
        </button>
      </div>
    </form>
  );
}
