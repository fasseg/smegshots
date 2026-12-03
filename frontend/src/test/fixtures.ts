import type { Album, Asset, Backup, BackupSettings, BackupStatus, IncomingShare, Job, Library, Me, OutgoingShare, Stats, UserSummary } from '../api/types';

export function makeAsset(overrides: Partial<Asset> = {}): Asset {
  return {
    id: 'asset-1',
    status: 'ACTIVE',
    mediaKind: 'PHOTO',
    mimeType: 'image/jpeg',
    fileName: 'IMG_0001.jpg',
    sizeBytes: 123456,
    width: 4000,
    height: 3000,
    originalWidth: 4000,
    originalHeight: 3000,
    durationMs: null,
    takenAt: '2026-05-01T10:15:30Z',
    takenAtLocal: '2026-05-01T12:15:30',
    cameraMake: 'Google',
    cameraModel: 'Pixel 9',
    latitude: 48.1,
    longitude: 11.5,
    checksum: 'abc',
    deviceId: 'dev',
    deviceAssetId: '1',
    hasThumbnail: true,
    source: 'UPLOAD',
    libraryId: null,
    deletable: true,
    hidden: false,
    rating: 0,
    createdAt: '2026-05-01T10:16:00Z',
    updatedAt: '2026-05-01T10:16:00Z',
    trashedAt: null,
    deletedAt: null,
    ownerId: 'user-1',
    ownerName: null,
    shared: false,
    edited: false,
    editedAt: null,
    contentVersion: 0,
    editable: true,
    ...overrides,
  };
}

export function makeUser(overrides: Partial<Me> = {}): Me {
  return {
    id: 'user-1',
    username: 'alice',
    displayName: 'Alice',
    admin: false,
    ...overrides,
  };
}

export function makeLibrary(overrides: Partial<Library> = {}): Library {
  return {
    id: 'lib-1',
    ownerId: 'user-1',
    ownerUsername: 'alice',
    name: 'NAS photos',
    path: '/srv/photos/alice',
    fileCount: 42,
    lastScanStartedAt: '2026-10-21T08:00:00Z',
    lastScanFinishedAt: '2026-10-21T08:05:00Z',
    lastScanError: null,
    scanning: false,
    errorCount: 0,
    duplicateCount: 0,
    ...overrides,
  };
}

export function makeBackup(overrides: { settings?: Partial<BackupSettings> | null; status?: Partial<BackupStatus>; secretKeySet?: boolean } = {}): Backup {
  const settings: BackupSettings = {
    destination: {
      type: 'SFTP',
      host: 'u123456.your-storagebox.de',
      port: 23,
      user: 'u123456',
      path: 'smegshots',
      endpoint: null,
      bucket: null,
      region: null,
      url: null,
      repository: null,
      accessKey: null,
      secretKey: null,
      environment: {},
      options: [],
    },
    password: null,
    contents: { database: true, derivatives: true, libraryIds: [], excludes: [] },
    schedule: { enabled: true, time: '03:00', days: [] },
    retention: { keepLast: null, keepDaily: 7, keepWeekly: 4, keepMonthly: 12, keepYearly: null, prune: true },
    check: { enabled: true, day: 'SUNDAY', readDataPercent: 2 },
    tuning: { uploadLimitKib: null, compression: 'AUTO' },
  };
  const configured = overrides.settings !== null;
  return {
    settings: configured ? { ...settings, ...overrides.settings } : null,
    passwordSet: configured,
    secretKeySet: overrides.secretKeySet ?? false,
    status: {
      resticVersion: '0.18.1',
      running: null,
      nextRunAt: configured ? '2026-11-28T02:00:00Z' : null,
      lastBackupStartedAt: null,
      lastBackupFinishedAt: null,
      lastBackupOk: null,
      lastBackupMessage: null,
      lastSuccessAt: null,
      lastCheckFinishedAt: null,
      lastCheckOk: null,
      lastCheckMessage: null,
      repositoryBytes: null,
      ...overrides.status,
    },
  };
}

export function makeJob(overrides: Partial<Job> = {}): Job {
  return {
    id: 'job-1',
    kind: 'LIBRARY_SCAN',
    title: 'Scan library NAS photos',
    state: 'SUCCEEDED',
    createdAt: '2026-10-21T08:00:00Z',
    scheduledFor: null,
    startedAt: '2026-10-21T08:00:00Z',
    finishedAt: '2026-10-21T08:05:00Z',
    done: null,
    total: null,
    message: null,
    ...overrides,
  };
}

export function makeStats(overrides: Partial<Stats> = {}): Stats {
  return {
    photos: 1200,
    videos: 34,
    trashed: 5,
    hidden: 2,
    uploadedBytes: 1_500_000_000,
    externalBytes: 7_000_000_000,
    storageTotalBytes: 100 * 1024 ** 3,
    storageFreeBytes: 25 * 1024 ** 3,
    libraries: [],
    server: { hostname: 'homeserver', port: 8081, addresses: ['192.168.1.69', 'fd00::1'] },
    ...overrides,
  };
}

export function makeAlbum(overrides: Partial<Album> = {}): Album {
  return {
    id: 'album-1',
    name: 'Holiday',
    description: null,
    coverAssetId: 'asset-1',
    assetCount: 3,
    hidden: false,
    createdAt: '2026-10-01T10:00:00Z',
    updatedAt: '2026-10-01T10:00:00Z',
    ownerId: 'user-1',
    ownerName: null,
    shared: false,
    ...overrides,
  };
}

/** An asset of user "bob" shared with the caller. */
export function makeSharedAsset(overrides: Partial<Asset> = {}): Asset {
  return makeAsset({ ownerId: 'user-2', ownerName: 'Bob', shared: true, deletable: false, editable: false, deviceId: null, deviceAssetId: null, ...overrides });
}

export function makeUserSummary(overrides: Partial<UserSummary> = {}): UserSummary {
  return { id: 'user-2', username: 'bob', displayName: 'Bob', ...overrides };
}

export function makeOutgoingShare(partner: Partial<UserSummary> = {}): OutgoingShare {
  return { partner: makeUserSummary(partner), createdAt: '2026-11-01T10:00:00Z' };
}

export function makeIncomingShare(owner: Partial<UserSummary> = {}, showInTimeline = false): IncomingShare {
  return { owner: makeUserSummary(owner), showInTimeline, createdAt: '2026-11-01T10:00:00Z' };
}

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}
