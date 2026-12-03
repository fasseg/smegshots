import type { BackupCompression, BackupDestinationType, BackupSettings, DayOfWeek } from '../api/types';

export const DAYS: readonly { value: DayOfWeek; label: string; short: string }[] = [
  { value: 'MONDAY', label: 'Monday', short: 'Mon' },
  { value: 'TUESDAY', label: 'Tuesday', short: 'Tue' },
  { value: 'WEDNESDAY', label: 'Wednesday', short: 'Wed' },
  { value: 'THURSDAY', label: 'Thursday', short: 'Thu' },
  { value: 'FRIDAY', label: 'Friday', short: 'Fri' },
  { value: 'SATURDAY', label: 'Saturday', short: 'Sat' },
  { value: 'SUNDAY', label: 'Sunday', short: 'Sun' },
];

/** The backup form as the inputs hold it: everything a string or a flag. */
export interface BackupForm {
  type: BackupDestinationType;
  host: string;
  port: string;
  user: string;
  path: string;
  endpoint: string;
  bucket: string;
  region: string;
  url: string;
  repository: string;
  accessKey: string;
  secretKey: string;
  /** NAME=value per line; a stored value shows as "NAME=" and is kept while left empty. */
  environment: string;
  /** One key=value per line. */
  options: string;
  password: string;
  database: boolean;
  derivatives: boolean;
  libraryIds: string[];
  /** One pattern per line. */
  excludes: string;
  scheduleEnabled: boolean;
  time: string;
  /** Empty means every day. */
  days: DayOfWeek[];
  keepLast: string;
  keepDaily: string;
  keepWeekly: string;
  keepMonthly: string;
  keepYearly: string;
  prune: boolean;
  checkEnabled: boolean;
  checkDay: DayOfWeek;
  readDataPercent: string;
  uploadLimitKib: string;
  compression: BackupCompression;
}

/** A fresh form: nightly backup of the server's own storage and database, a usual keep policy, a weekly check. */
export const EMPTY_BACKUP_FORM: BackupForm = {
  type: 'SFTP',
  host: '',
  port: '23',
  user: '',
  path: 'smegshots',
  endpoint: '',
  bucket: '',
  region: '',
  url: '',
  repository: '',
  accessKey: '',
  secretKey: '',
  environment: '',
  options: '',
  password: '',
  database: true,
  derivatives: true,
  libraryIds: [],
  excludes: '',
  scheduleEnabled: true,
  time: '03:00',
  days: [],
  keepLast: '',
  keepDaily: '7',
  keepWeekly: '4',
  keepMonthly: '12',
  keepYearly: '',
  prune: true,
  checkEnabled: true,
  checkDay: 'SUNDAY',
  readDataPercent: '2',
  uploadLimitKib: '',
  compression: 'AUTO',
};

const text = (value: string | number | null) => (value === null ? '' : String(value));

export function toBackupForm(settings: BackupSettings | null): BackupForm {
  if (settings === null) return EMPTY_BACKUP_FORM;
  const d = settings.destination;
  return {
    type: d.type,
    host: text(d.host),
    port: text(d.port),
    user: text(d.user),
    path: text(d.path),
    endpoint: text(d.endpoint),
    bucket: text(d.bucket),
    region: text(d.region),
    url: text(d.url),
    repository: text(d.repository),
    accessKey: text(d.accessKey),
    secretKey: '',
    environment: Object.keys(d.environment)
      .map((name) => `${name}=`)
      .join('\n'),
    options: d.options.join('\n'),
    password: '',
    database: settings.contents.database,
    derivatives: settings.contents.derivatives,
    libraryIds: settings.contents.libraryIds,
    excludes: settings.contents.excludes.join('\n'),
    scheduleEnabled: settings.schedule.enabled,
    time: settings.schedule.time,
    days: settings.schedule.days,
    keepLast: text(settings.retention.keepLast),
    keepDaily: text(settings.retention.keepDaily),
    keepWeekly: text(settings.retention.keepWeekly),
    keepMonthly: text(settings.retention.keepMonthly),
    keepYearly: text(settings.retention.keepYearly),
    prune: settings.retention.prune,
    checkEnabled: settings.check.enabled,
    checkDay: settings.check.day,
    readDataPercent: String(settings.check.readDataPercent),
    uploadLimitKib: text(settings.tuning.uploadLimitKib),
    compression: settings.tuning.compression,
  };
}

const lines = (value: string) =>
  value
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '');
const orNull = (value: string) => (value.trim() === '' ? null : value.trim());
const count = (value: string) => {
  const number = Number.parseInt(value, 10);
  return Number.isFinite(number) && number > 0 ? number : null;
};

/** The request for the form. Empty secrets go out as null, which keeps what the server has. */
export function toBackupSettings(form: BackupForm): BackupSettings {
  const environment: Record<string, string> = {};
  for (const line of lines(form.environment)) {
    const cut = line.indexOf('=');
    environment[cut < 0 ? line : line.slice(0, cut).trim()] = cut < 0 ? '' : line.slice(cut + 1);
  }
  return {
    destination: {
      type: form.type,
      host: orNull(form.host),
      port: count(form.port),
      user: orNull(form.user),
      path: orNull(form.path),
      endpoint: orNull(form.endpoint),
      bucket: orNull(form.bucket),
      region: orNull(form.region),
      url: orNull(form.url),
      repository: orNull(form.repository),
      accessKey: orNull(form.accessKey),
      secretKey: form.secretKey === '' ? null : form.secretKey,
      environment,
      options: lines(form.options),
    },
    password: form.password === '' ? null : form.password,
    contents: { database: form.database, derivatives: form.derivatives, libraryIds: form.libraryIds, excludes: lines(form.excludes) },
    schedule: { enabled: form.scheduleEnabled, time: form.time, days: form.days },
    retention: {
      keepLast: count(form.keepLast),
      keepDaily: count(form.keepDaily),
      keepWeekly: count(form.keepWeekly),
      keepMonthly: count(form.keepMonthly),
      keepYearly: count(form.keepYearly),
      prune: form.prune,
    },
    check: { enabled: form.checkEnabled, day: form.checkDay, readDataPercent: Math.min(100, Math.max(0, Number.parseInt(form.readDataPercent, 10) || 0)) },
    tuning: { uploadLimitKib: count(form.uploadLimitKib), compression: form.compression },
  };
}

const PASSWORD_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789';

/** 32 characters without look-alikes (about 187 bits), from the browser's secure random source. */
export function generatePassword(): string {
  // Rejection sampling keeps every character equally likely.
  const limit = 256 - (256 % PASSWORD_ALPHABET.length);
  let result = '';
  while (result.length < 32) {
    for (const byte of crypto.getRandomValues(new Uint8Array(64))) {
      if (byte < limit && result.length < 32) result += PASSWORD_ALPHABET.charAt(byte % PASSWORD_ALPHABET.length);
    }
  }
  return result;
}
