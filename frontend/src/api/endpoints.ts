import { request } from './client';
import type {
  Album,
  AlbumRequest,
  Asset,
  AssetMetadata,
  Backup,
  BackupConnectionTest,
  BackupSettings,
  BackupSnapshot,
  CreateAlbumRequest,
  CreateLibraryRequest,
  CreateUserRequest,
  DayCount,
  Health,
  IdsRequest,
  IncomingShare,
  IncomingShareRequest,
  Job,
  Library,
  LibraryIssue,
  LoginRequest,
  LoginResponse,
  MapCluster,
  Me,
  MyLibrary,
  OutgoingShare,
  Page,
  PasswordChangeRequest,
  Rating,
  RatingRequest,
  ResetPasswordRequest,
  ServerConfig,
  Stats,
  UpdateUserRequest,
  User,
  UserSummary,
} from './types';
import type { Area, Grid } from '../map/geo';

/** The server accepts at most this many ids per bulk request. */
export const MAX_IDS_PER_REQUEST = 1000;

/** Sends [ids] in sequential batches of at most MAX_IDS_PER_REQUEST and collects the responses in order. */
export async function inBatches<T>(ids: readonly string[], send: (batch: string[]) => Promise<T>): Promise<T[]> {
  const results: T[] = [];
  for (let start = 0; start < Math.max(ids.length, 1); start += MAX_IDS_PER_REQUEST) {
    results.push(await send(ids.slice(start, start + MAX_IDS_PER_REQUEST)));
  }
  return results;
}

const flatten = <T>(lists: T[][]): T[] => lists.flat();
// The last response reflects the album after every batch.
const last = <T>(results: T[]): T => results[results.length - 1] as T;

export const BASE = '/api/v1';
export const PAGE_LIMIT = 200;

/** Which assets a list holds: the default non-hidden ones, or hidden ones mixed in ("Show hidden"). */
export type AssetScope = 'visible' | 'all';

/** List filter: everything, at least 1 to 5 stars (5 = exactly 5), or no rating yet. */
export type RatingFilter = 'all' | '1' | '2' | '3' | '4' | '5' | 'unrated';

/** List filter by media kind: everything, only photos or only videos. */
export type KindFilter = 'all' | 'photo' | 'video';

/** Timeline filter by origin: everything, the read-write store ('default') or one of the caller's read-only libraries by id. */
export type OriginFilter = string;

/** Where a timeline page starts: older than a cursor (null = top), at a local day ("YYYY-MM-DD"), or newer than a cursor. */
export type PagePosition = { cursor: string | null } | { day: string } | { newerThan: string };

function filterParams(params: URLSearchParams, scope: AssetScope, rating: RatingFilter, kind: KindFilter, origin: OriginFilter = 'all'): URLSearchParams {
  if (scope === 'all') {
    params.set('includeHidden', 'true');
  }
  if (rating !== 'all') {
    params.set('rating', rating);
  }
  if (kind !== 'all') {
    params.set('kind', kind);
  }
  if (origin !== 'all') {
    params.set('origin', origin);
  }
  return params;
}

function pageUrl(
  path: string,
  position: PagePosition,
  scope: AssetScope = 'visible',
  rating: RatingFilter = 'all',
  kind: KindFilter = 'all',
  origin: OriginFilter = 'all',
): string {
  const params = new URLSearchParams({ limit: String(PAGE_LIMIT) });
  if ('day' in position) {
    params.set('day', position.day);
  } else if ('newerThan' in position) {
    params.set('newerThan', position.newerThan);
  } else if (position.cursor !== null) {
    params.set('cursor', position.cursor);
  }
  return `${BASE}${path}?${filterParams(params, scope, rating, kind, origin).toString()}`;
}

function daysUrl(scope: AssetScope, rating: RatingFilter, kind: KindFilter, path = '/assets/days', origin: OriginFilter = 'all'): string {
  const query = filterParams(new URLSearchParams(), scope, rating, kind, origin).toString();
  return `${BASE}${path}${query === '' ? '' : `?${query}`}`;
}

function boxParams(params: URLSearchParams, box: Area | null): URLSearchParams {
  if (box !== null) {
    for (const side of ['west', 'south', 'east', 'north'] as const) params.set(side, String(box[side]));
  }
  return params;
}

export const api = {
  login: (body: LoginRequest) =>
    request<LoginResponse>(`${BASE}/auth/login`, { method: 'POST', body, ignoreUnauthorized: true }),
  logout: () => request<undefined>(`${BASE}/auth/logout`, { method: 'POST' }),
  me: () => request<Me>(`${BASE}/me`, { ignoreUnauthorized: true }),
  changePassword: (body: PasswordChangeRequest) => request<undefined>(`${BASE}/me/password`, { method: 'PUT', body }),
  stats: () => request<Stats>(`${BASE}/me/stats`),
  /** The caller's read-only libraries, the choices of the origin filter. */
  myLibraries: () => request<MyLibrary[]>(`${BASE}/me/libraries`),
  // Outside the API base path; a 401 here must not log the user out.
  health: () => request<Health>('/actuator/health', { ignoreUnauthorized: true }),

  listUsers: () => request<User[]>(`${BASE}/admin/users`),
  createUser: (body: CreateUserRequest) => request<User>(`${BASE}/admin/users`, { method: 'POST', body }),
  updateUser: (id: string, body: UpdateUserRequest) => request<User>(`${BASE}/admin/users/${id}`, { method: 'PUT', body }),
  resetUserPassword: (id: string, newPassword: string) =>
    request<undefined>(`${BASE}/admin/users/${id}/password`, { method: 'PUT', body: { newPassword } satisfies ResetPasswordRequest }),

  listLibraries: () => request<Library[]>(`${BASE}/admin/libraries`),
  createLibrary: (body: CreateLibraryRequest) => request<Library>(`${BASE}/admin/libraries`, { method: 'POST', body }),
  scanLibrary: (id: string) => request<undefined>(`${BASE}/admin/libraries/${id}/scan`, { method: 'POST' }),
  /** Re-reads capture dates of the library's assets; queued after any running scan. */
  rereadLibraryDates: (id: string) => request<undefined>(`${BASE}/admin/libraries/${id}/reread-dates`, { method: 'POST' }),
  /** Re-reads capture dates of all uploaded assets of all users. */
  rereadUploadDates: () => request<undefined>(`${BASE}/admin/assets/reread-dates`, { method: 'POST' }),
  deleteLibrary: (id: string) => request<undefined>(`${BASE}/admin/libraries/${id}`, { method: 'DELETE' }),
  libraryIssues: (id: string) => request<LibraryIssue[]>(`${BASE}/admin/libraries/${id}/issues`),
  /** Background jobs: running, scheduled, then finished ones newest first; at most 100. */
  listJobs: () => request<Job[]>(`${BASE}/admin/jobs`),
  /** The restic backup: settings without secret values, and how the last runs went. */
  getBackup: () => request<Backup>(`${BASE}/admin/backup`),
  /** Secrets left null keep their stored value. */
  saveBackup: (body: BackupSettings) => request<Backup>(`${BASE}/admin/backup`, { method: 'PUT', body }),
  /** Tries the saved destination and password; may take up to two minutes. */
  testBackup: () => request<BackupConnectionTest>(`${BASE}/admin/backup/test`, { method: 'POST' }),
  runBackup: () => request<undefined>(`${BASE}/admin/backup/run`, { method: 'POST' }),
  checkBackup: () => request<undefined>(`${BASE}/admin/backup/check`, { method: 'POST' }),
  cancelBackup: () => request<undefined>(`${BASE}/admin/backup/cancel`, { method: 'POST' }),
  backupSnapshots: (refresh = false) => request<BackupSnapshot[]>(`${BASE}/admin/backup/snapshots${refresh ? '?refresh=true' : ''}`),
  /** The server's public SSH key for SFTP destinations. */
  backupSshKey: () => request<{ publicKey: string }>(`${BASE}/admin/backup/ssh-key`),

  /** Scope 'all' mixes hidden items in ("Show hidden"). */
  assets: (position: PagePosition, scope: AssetScope = 'visible', rating: RatingFilter = 'all', kind: KindFilter = 'all', origin: OriginFilter = 'all') =>
    request<Page<Asset>>(pageUrl('/assets', position, scope, rating, kind, origin)),
  /** Local capture days with items, newest first, filtered like `assets`. */
  assetDays: (scope: AssetScope = 'visible', rating: RatingFilter = 'all', kind: KindFilter = 'all', origin: OriginFilter = 'all') =>
    request<DayCount[]>(daysUrl(scope, rating, kind, '/assets/days', origin)),
  asset: (id: string) => request<Asset>(`${BASE}/assets/${id}`),
  /** All metadata of the original file; also for shared assets. */
  assetMetadata: (id: string) => request<AssetMetadata>(`${BASE}/assets/${id}/metadata`),
  trashAssets: (ids: string[]) =>
    inBatches(ids, (batch) => request<Asset[]>(`${BASE}/assets/trash`, { method: 'POST', body: { ids: batch } satisfies IdsRequest })).then(flatten),
  restoreAssets: (ids: string[]) =>
    inBatches(ids, (batch) => request<Asset[]>(`${BASE}/assets/restore`, { method: 'POST', body: { ids: batch } satisfies IdsRequest })).then(flatten),
  deleteAssets: (ids: string[]) =>
    inBatches(ids, (batch) => request<undefined>(`${BASE}/assets/delete`, { method: 'POST', body: { ids: batch } satisfies IdsRequest })).then(
      () => undefined,
    ),
  hideAssets: (ids: string[]) =>
    inBatches(ids, (batch) => request<Asset[]>(`${BASE}/assets/hide`, { method: 'POST', body: { ids: batch } satisfies IdsRequest })).then(flatten),
  unhideAssets: (ids: string[]) =>
    inBatches(ids, (batch) => request<Asset[]>(`${BASE}/assets/unhide`, { method: 'POST', body: { ids: batch } satisfies IdsRequest })).then(flatten),
  rateAssets: (ids: string[], rating: Rating) =>
    inBatches(ids, (batch) =>
      request<Asset[]>(`${BASE}/assets/rating`, { method: 'POST', body: { ids: batch, rating } satisfies RatingRequest }),
    ).then(flatten),

  /** Server-wide settings, e.g. the style of the map background. */
  serverConfig: () => request<ServerConfig>(`${BASE}/config`),
  /** Items with a location grouped by grid cell, largest group first; `box` null asks for the whole world. */
  mapClusters: (grid: Grid, box: Area | null, scope: AssetScope = 'visible') => {
    const params = boxParams(new URLSearchParams({ cellLon: String(grid.cellLon), cellLat: String(grid.cellLat) }), box);
    if (scope === 'all') params.set('includeHidden', 'true');
    return request<MapCluster[]>(`${BASE}/assets/map?${params.toString()}`);
  },
  /** The items located within `area`, newest first. */
  mapAssets: (area: Area, cursor: string | null, scope: AssetScope = 'visible') => {
    const params = boxParams(new URLSearchParams({ limit: String(PAGE_LIMIT) }), area);
    if (cursor !== null) params.set('cursor', cursor);
    if (scope === 'all') params.set('includeHidden', 'true');
    return request<Page<Asset>>(`${BASE}/assets/map/items?${params.toString()}`);
  },

  trash: (cursor: string | null, scope: AssetScope = 'visible') => request<Page<Asset>>(pageUrl('/trash', { cursor }, scope)),
  emptyTrash: () => request<undefined>(`${BASE}/trash`, { method: 'DELETE' }),

  /** With includeHidden: visible and hidden albums mixed, counts and covers with hidden members. */
  listAlbums: (includeHidden = false) => request<Album[]>(`${BASE}/albums${includeHidden ? '?includeHidden=true' : ''}`),
  createAlbum: (body: CreateAlbumRequest) => request<Album>(`${BASE}/albums`, { method: 'POST', body }),
  getAlbum: (id: string, includeHidden = false) => request<Album>(`${BASE}/albums/${id}${includeHidden ? '?includeHidden=true' : ''}`),
  updateAlbum: (id: string, body: AlbumRequest) => request<Album>(`${BASE}/albums/${id}`, { method: 'PUT', body }),
  deleteAlbum: (id: string) => request<undefined>(`${BASE}/albums/${id}`, { method: 'DELETE' }),
  albumAssets: (id: string, cursor: string | null, rating: RatingFilter = 'all', kind: KindFilter = 'all', scope: AssetScope = 'visible') =>
    request<Page<Asset>>(pageUrl(`/albums/${id}/assets`, { cursor }, scope, rating, kind)),
  addToAlbum: (id: string, ids: string[]) =>
    inBatches(ids, (batch) => request<Album>(`${BASE}/albums/${id}/assets`, { method: 'POST', body: { ids: batch } satisfies IdsRequest })).then(last),
  removeFromAlbum: (id: string, ids: string[]) =>
    inBatches(ids, (batch) =>
      request<Album>(`${BASE}/albums/${id}/assets/remove`, { method: 'POST', body: { ids: batch } satisfies IdsRequest }),
    ).then(last),
  hideAlbum: (id: string) => request<Album>(`${BASE}/albums/${id}/hide`, { method: 'POST' }),
  unhideAlbum: (id: string) => request<Album>(`${BASE}/albums/${id}/unhide`, { method: 'POST' }),
  /** Drops the edit (contentVersion+1); idempotent when not edited. */
  revertEdit: (id: string) => request<Asset>(`${BASE}/assets/${id}/edit`, { method: 'DELETE' }),
  albumsOfAsset: (id: string, includeHidden = false) => request<Album[]>(`${BASE}/assets/${id}/albums${includeHidden ? '?includeHidden=true' : ''}`),

  /** Every other user, by username; for picking a sharing partner. */
  users: () => request<UserSummary[]>(`${BASE}/users`),
  listPartners: () => request<OutgoingShare[]>(`${BASE}/sharing/partners`),
  /** 201 for a new share, 200 when it already exists. */
  grantPartner: (userId: string) => request<OutgoingShare | undefined>(`${BASE}/sharing/partners/${userId}`, { method: 'PUT' }),
  revokePartner: (userId: string) => request<undefined>(`${BASE}/sharing/partners/${userId}`, { method: 'DELETE' }),
  listIncoming: () => request<IncomingShare[]>(`${BASE}/sharing/incoming`),
  updateIncoming: (ownerId: string, showInTimeline: boolean) =>
    request<IncomingShare>(`${BASE}/sharing/incoming/${ownerId}`, { method: 'PUT', body: { showInTimeline } satisfies IncomingShareRequest }),
  leaveIncoming: (ownerId: string) => request<undefined>(`${BASE}/sharing/incoming/${ownerId}`, { method: 'DELETE' }),
  /** An owner's library as shared with the caller (never hidden items); 404 once no longer shared. */
  sharedAssets: (ownerId: string, position: PagePosition, rating: RatingFilter = 'all', kind: KindFilter = 'all') =>
    request<Page<Asset>>(pageUrl(`/shared/${ownerId}/assets`, position, 'visible', rating, kind)),
  sharedAssetDays: (ownerId: string, rating: RatingFilter = 'all', kind: KindFilter = 'all') =>
    request<DayCount[]>(daysUrl('visible', rating, kind, `/shared/${ownerId}/assets/days`)),
  sharedAlbums: (ownerId: string) => request<Album[]>(`${BASE}/shared/${ownerId}/albums`),
};

// With a content version the server caches immutably; without it revalidates via ETag.
const versioned = (url: string, version?: number) => (version === undefined ? url : `${url}?v=${version}`);

export const assetUrl = {
  thumbnail: (id: string, version?: number) => versioned(`${BASE}/assets/${id}/thumbnail`, version),
  preview: (id: string, version?: number) => versioned(`${BASE}/assets/${id}/preview`, version),
  /** Always the untouched original bytes. */
  original: (id: string) => `${BASE}/assets/${id}/original`,
  /** Full-size edited JPEG; 404 unless edited. */
  editedImage: (id: string, version: number) => versioned(`${BASE}/assets/${id}/edit/image`, version),
};
