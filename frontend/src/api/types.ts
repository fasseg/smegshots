// Types mirroring docs/API.md.

export type AssetStatus = 'ACTIVE' | 'TRASHED' | 'DELETED';
export type MediaKind = 'PHOTO' | 'VIDEO';
export type AssetSource = 'UPLOAD' | 'EXTERNAL';
/** Stars, 0 = no rating. */
export type Rating = 0 | 1 | 2 | 3 | 4 | 5;

export interface User {
  id: string;
  username: string;
  displayName: string;
  admin: boolean;
}

/** The current user; deprecated hidden-lock fields the server may still send are ignored. */
export type Me = User;

export interface Asset {
  id: string;
  status: AssetStatus;
  mediaKind: MediaKind;
  mimeType: string;
  fileName: string;
  /** Of the original file, also when edited. */
  sizeBytes: number;
  /** Effective (edited if edited) dimensions. */
  width: number | null;
  height: number | null;
  originalWidth: number | null;
  originalHeight: number | null;
  durationMs: number | null;
  takenAt: string;
  takenAtLocal: string;
  cameraMake: string | null;
  cameraModel: string | null;
  latitude: number | null;
  longitude: number | null;
  checksum: string;
  deviceId: string | null;
  deviceAssetId: string | null;
  hasThumbnail: boolean;
  source: AssetSource;
  libraryId: string | null;
  deletable: boolean;
  hidden: boolean;
  rating: Rating;
  createdAt: string;
  updatedAt: string;
  trashedAt: string | null;
  deletedAt: string | null;
  ownerId: string;
  /** Owner's display name; null unless shared. */
  ownerName: string | null;
  /** Another user's asset shared with the caller: read-only. */
  shared: boolean;
  /** An edit replaces previews; /original stays untouched. */
  edited: boolean;
  editedAt: string | null;
  /** Bumped on every edit save and revert; versions derivative URLs. */
  contentVersion: number;
  /** Own photo that may be edited; false for shared assets. */
  editable: boolean;
}

export interface Page<T> {
  items: T[];
  nextCursor: string | null;
  /** Towards newer items; only on timeline pages opened with `day` or `newerThan`, null at the top. */
  prevCursor?: string | null;
}

/** GET /assets/days entry: a local capture day ("YYYY-MM-DD") with items. */
export interface DayCount {
  day: string;
  count: number;
}

/** GET /assets/map entry: the items of one grid cell. */
export interface MapCluster {
  count: number;
  /** Average position of the items. */
  latitude: number;
  longitude: number;
  /** Smallest box around the items; listing it returns exactly them. */
  west: number;
  south: number;
  east: number;
  north: number;
  /** Newest item with a thumbnail; null when none has one. */
  coverId: string | null;
  coverVersion: number | null;
}

/** GET /config: server-wide settings every signed-in user may read. */
export interface ServerConfig {
  map: {
    /** MapLibre style of the map background; null for the built-in default. */
    styleUrl: string | null;
  };
}

export interface ApiErrorBody {
  error: string;
  message: string;
}

export interface LoginRequest {
  username: string;
  password: string;
  deviceName: string;
}

export interface LoginResponse {
  token: string;
  user: User;
}

export interface PasswordChangeRequest {
  currentPassword: string;
  newPassword: string;
}

export interface CreateUserRequest {
  username: string;
  password: string;
  displayName: string;
  admin: boolean;
}

/** PUT /admin/users/{id}; 400 when an admin drops their own role or the last admin would be demoted. */
export interface UpdateUserRequest {
  username: string;
  displayName: string;
  admin: boolean;
}

/** PUT /admin/users/{id}/password; signs the user out on every device. */
export interface ResetPasswordRequest {
  newPassword: string;
}

export interface IdsRequest {
  ids: string[];
}

/** POST /assets/rating; rating 0 clears. */
export interface RatingRequest {
  ids: string[];
  rating: Rating;
}

export interface Library {
  id: string;
  ownerId: string;
  ownerUsername: string;
  name: string;
  path: string;
  fileCount: number;
  lastScanStartedAt: string | null;
  lastScanFinishedAt: string | null;
  lastScanError: string | null;
  scanning: boolean;
  /** Counts from the latest scan's issue log. */
  errorCount: number;
  duplicateCount: number;
}

export type JobState = 'SCHEDULED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';

/** A background job of the server (admin only). */
export interface Job {
  id: string;
  kind: string;
  title: string;
  state: JobState;
  createdAt: string;
  /** When a scheduled job is due; null while it only waits for its worker. */
  scheduledFor: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  /** Items handled so far and their total; null while unknown. */
  done: number | null;
  total: number | null;
  /** Result summary or error. */
  message: string | null;
}

export type BackupDestinationType = 'SFTP' | 'S3' | 'B2' | 'REST' | 'LOCAL' | 'CUSTOM';
export type BackupCompression = 'AUTO' | 'MAX' | 'OFF';
export type DayOfWeek = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';

/**
 * Where the restic repository lives; which fields count depends on the type. Secrets (secretKey, values of
 * environment) are write-only: the server sends null or '' and keeps the stored value when a request leaves them empty.
 */
export interface BackupDestination {
  type: BackupDestinationType;
  host: string | null;
  port: number | null;
  user: string | null;
  path: string | null;
  endpoint: string | null;
  bucket: string | null;
  region: string | null;
  url: string | null;
  repository: string | null;
  accessKey: string | null;
  secretKey: string | null;
  environment: Record<string, string>;
  options: string[];
}

/** The admin's restic backup settings (admin only). The encryption password is write-only like the other secrets. */
export interface BackupSettings {
  destination: BackupDestination;
  password: string | null;
  contents: { database: boolean; derivatives: boolean; libraryIds: string[]; excludes: string[] };
  /** Server time, HH:mm; no days means every day. */
  schedule: { enabled: boolean; time: string; days: DayOfWeek[] };
  retention: {
    keepLast: number | null;
    keepDaily: number | null;
    keepWeekly: number | null;
    keepMonthly: number | null;
    keepYearly: number | null;
    prune: boolean;
  };
  check: { enabled: boolean; day: DayOfWeek; readDataPercent: number };
  tuning: { uploadLimitKib: number | null; compression: BackupCompression };
}

export interface BackupRunning {
  kind: 'BACKUP' | 'CHECK';
  phase: string;
  startedAt: string;
  /** 0 to 1; the counters are null outside the upload phase. */
  percent: number | null;
  filesDone: number | null;
  totalFiles: number | null;
  bytesDone: number | null;
  totalBytes: number | null;
  secondsRemaining: number | null;
}

export interface BackupStatus {
  /** null when restic cannot be run on the server. */
  resticVersion: string | null;
  running: BackupRunning | null;
  nextRunAt: string | null;
  lastBackupStartedAt: string | null;
  lastBackupFinishedAt: string | null;
  lastBackupOk: boolean | null;
  lastBackupMessage: string | null;
  lastSuccessAt: string | null;
  lastCheckFinishedAt: string | null;
  lastCheckOk: boolean | null;
  lastCheckMessage: string | null;
  repositoryBytes: number | null;
}

export interface Backup {
  /** null until settings were saved. */
  settings: BackupSettings | null;
  passwordSet: boolean;
  secretKeySet: boolean;
  status: BackupStatus;
}

export interface BackupConnectionTest {
  ok: boolean;
  repositoryExists: boolean;
  message: string;
}

/** One snapshot in the repository; sizes are null where restic did not record them. */
export interface BackupSnapshot {
  id: string;
  time: string;
  paths: string[];
  files: number | null;
  bytes: number | null;
  bytesAdded: number | null;
}

export type LibraryIssueKind = 'ERROR' | 'DUPLICATE';

/** One entry of a library's latest scan log, errors first. */
export interface LibraryIssue {
  kind: LibraryIssueKind;
  path: string;
  message: string;
  occurredAt: string;
}

export interface CreateLibraryRequest {
  ownerId: string;
  name: string;
  path: string;
}

/** GET /me/libraries entry. */
export interface MyLibrary {
  id: string;
  name: string;
  fileCount: number;
}

export interface StatsLibrary {
  id: string;
  name: string;
  path: string;
  fileCount: number;
  lastScanFinishedAt: string | null;
  lastScanError: string | null;
}

/** The backend process itself; port is 0 until its web server has started. */
export interface ServerInfo {
  hostname: string | null;
  port: number;
  addresses: string[];
}

export interface Stats {
  photos: number;
  videos: number;
  trashed: number;
  /** Active hidden assets, not counted in photos and videos. */
  hidden: number;
  uploadedBytes: number;
  externalBytes: number;
  /** 0 when the disk is unavailable. */
  storageTotalBytes: number;
  storageFreeBytes: number;
  libraries: StatsLibrary[];
  server: ServerInfo;
}

/** Spring Boot actuator health; non-UP states answer with a non-2xx status. */
export interface Health {
  status: string;
}

export interface Album {
  id: string;
  name: string;
  description: string | null;
  /** Chosen cover or the newest active member; null for an empty album. */
  coverAssetId: string | null;
  assetCount: number;
  hidden: boolean;
  createdAt: string;
  updatedAt: string;
  ownerId: string;
  /** Owner's display name; null unless shared. */
  ownerName: string | null;
  /** Another user's album shared with the caller: read-only. */
  shared: boolean;
}

/** PUT replaces name and description; an omitted coverAssetId keeps the current choice. */
export interface AlbumRequest {
  name: string;
  description?: string | null;
  coverAssetId?: string;
}

/** POST /albums; `hidden: true` creates the album hidden. */
export interface CreateAlbumRequest extends AlbumRequest {
  hidden?: boolean;
}

/** GET /users entry: any other user, e.g. to pick a sharing partner. */
export interface UserSummary {
  id: string;
  username: string;
  displayName: string;
}

/** A partner the caller shares their library with. */
export interface OutgoingShare {
  partner: UserSummary;
  createdAt: string;
}

/** An owner sharing their library with the caller. */
export interface IncomingShare {
  owner: UserSummary;
  /** Set by the caller: mixes the owner's items into the caller's timeline. */
  showInTimeline: boolean;
  createdAt: string;
}

export interface IncomingShareRequest {
  showInTimeline: boolean;
}

/** One metadata entry of a file; `id` is the tag type, 0 for XMP properties (named by their path). */
export interface MetadataTag {
  id: number;
  name: string;
  value: string;
}

/** The tags of one metadata directory; several groups may share a name. */
export interface MetadataGroup {
  name: string;
  tags: MetadataTag[];
}

/** Everything readable from an asset's original file, groups in file order. */
export interface AssetMetadata {
  assetId: string;
  fileName: string;
  groups: MetadataGroup[];
  errors: string[];
}
