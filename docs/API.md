# smegshots HTTP API (v1)

Base path: `/api/v1`. All responses are JSON unless noted. Errors use
`{"error": "NOT_FOUND", "message": "..."}` with the matching HTTP status.

## Authentication

Opaque tokens. Login returns the token in the body and also sets it as an
HttpOnly, SameSite=Lax cookie named `smegshots_token`. Apps send
`Authorization: Bearer <token>`; browsers rely on the cookie, which also
covers `<img>` and `<video>` tags. A token stops working when it was not used
for `smegshots.auth.token-idle-timeout` (default 90 days, env
`SMEGSHOTS_TOKEN_IDLE_TIMEOUT`); logout deletes the current one and clears the
cookie.

Wrong passwords are counted: after `smegshots.auth.max-failed-logins` (default
10, env `SMEGSHOTS_MAX_FAILED_LOGINS`) for one user name from one address
within `smegshots.auth.failed-login-window` (default 15 minutes, env
`SMEGSHOTS_FAILED_LOGIN_WINDOW`), and after five times as many for one user
name from anywhere, login answers `429` with a `Retry-After` header (seconds),
also for the right password, until the failures are older than the window.

| Method | Path | Body | Response |
|---|---|---|---|
| POST | `/auth/login` | `{username, password, deviceName}` | `200 {token, user}`, `401`, or `429` after too many wrong passwords |
| POST | `/auth/logout` | | `204` |
| GET | `/me` | | `200 Me` |
| PUT | `/me/password` | `{currentPassword, newPassword}` | `204`, `400` if current is wrong. Every other token of the user stops working; the one that sent the request stays. |
| GET | `/me/stats` | | `200 Stats` |
| GET | `/me/libraries` | | `200 [{id, name, fileCount}]`: the caller's own read-only libraries by name, the choices of the `origin` filter. Cheap, unlike `/me/stats`. |

`Stats`: `{photos, videos, trashed, uploadedBytes, externalBytes, storageTotalBytes,
storageFreeBytes, libraries: [{id, name, path, fileCount, lastScanFinishedAt, lastScanError}],
server: {hostname, port, addresses: ["192.168.1.69", ...]}}`. `server` describes the
backend process itself: its hostname, the port it listens on and the host's
non-loopback IP addresses (IPv4 first), which may differ from the URL a client
used when a reverse proxy sits in between.
Counts exclude tombstones; `photos` and `videos` are active assets, `trashed`
counts both kinds. `uploadedBytes` is the space the user's uploads take below
the storage root, `externalBytes` the size of their read-only library files.
`storageTotalBytes`/`storageFreeBytes` describe the disk holding the storage
root (0 when unavailable). `libraries` lists the caller's own read-only libraries.

`User`: `{id, username, displayName, admin}`.
`UserSummary`: `{id, username, displayName}`, see "Users".
`Me`: `User` plus the deprecated constants `{hiddenPinSet: false,
hiddenUnlocked: true, hiddenUnlockedUntil: null, hiddenPinTag: null}`, kept for
older apps for one release (see "Hidden content").

## Server configuration

`GET /config` (any signed-in user) returns settings of the server that the apps need:

```json
{ "map": { "styleUrl": "https://tiles.openfreemap.org/styles/dark" } }
```

- `map.styleUrl`: the MapLibre style of the map background (`SMEGSHOTS_MAP_STYLE_URL`). The apps
  load the style and its tiles from that address themselves, not through this server. Null when
  the setting is empty; clients then use their built-in default. Clients must only accept
  `http`/`https` addresses.

## Admin (role ADMIN only, else 403)

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/admin/users` | | `200 [User]` |
| POST | `/admin/users` | `{username, password (min 8), displayName, admin}` | `201 User`, `409` if taken |
| PUT | `/admin/users/{id}` | `{username, displayName, admin}` | `200 User`; `409` if the username is taken; `400` when an admin removes their own admin role or the last admin would be demoted |
| PUT | `/admin/users/{id}/password` | `{newPassword (min 8)}` | `204`; the user is signed out on every device |
| POST | `/admin/assets/reread-dates` | | `202`. Queues a background re-read of the capture dates of every active upload of every user (see "Capture date"). Not duplicated while queued or running. |

The first start on an empty database creates user `admin`. Its password comes
from `SMEGSHOTS_ADMIN_PASSWORD`, or is generated and printed to the log.

## Assets

`Asset`:

```json
{
  "id": "uuid", "status": "ACTIVE|TRASHED|DELETED", "mediaKind": "PHOTO|VIDEO",
  "mimeType": "image/jpeg", "fileName": "IMG_0001.jpg", "sizeBytes": 123,
  "width": 4000, "height": 3000, "durationMs": null,
  "takenAt": "2026-05-01T10:15:30Z", "takenAtLocal": "2026-05-01T12:15:30",
  "cameraMake": "Google", "cameraModel": "Pixel 9", "latitude": 48.1, "longitude": 11.5,
  "checksum": "sha256 hex", "deviceId": "...", "deviceAssetId": "...",
  "hasThumbnail": true, "source": "UPLOAD|EXTERNAL", "libraryId": null, "deletable": true, "hidden": false, "rating": 0,
  "createdAt": "...", "updatedAt": "...", "trashedAt": null, "deletedAt": null,
  "ownerId": "uuid", "ownerName": null, "shared": false,
  "originalWidth": 4000, "originalHeight": 3000,
  "edited": false, "editedAt": null, "contentVersion": 0, "editable": true
}
```

`width`/`height` are the effective dimensions: the edited image's when
`edited`, otherwise the original's (`originalWidth`/`originalHeight` always
describe the original). `sizeBytes`, `checksum`, `mimeType` and `fileName`
always describe the original, also when edited. `contentVersion` starts at 0
and goes up by one on every edit save and revert (it never decreases); clients
append it as `?v=` to derivative URLs (see "Editing"). `editable` is true for
the caller's own photos the server accepts edits for (see "Editing"); it is
always false for shared assets, videos and tombstones.

`latitude`/`longitude` (decimal degrees, WGS 84) are where the item was taken,
both null when the file does not say: from a photo's EXIF GPS tags, and from the
position phones write into a video's container (`location`, or Apple's
`com.apple.quicktime.location.ISO6709`). A position of exactly 0/0 counts as
none. Videos indexed before the server read positions get theirs from a one-time
background job, which raises `updatedAt` so the sync feeds carry it.

`shared` is true when the asset belongs to someone else who shares their
library with the caller (see "Partner sharing"); `ownerName` is then the
owner's display name, otherwise null. Shared assets are read-only:
`deletable` is false and `deviceId`, `deviceAssetId` and `libraryId` are null.

Page shape: `{items, nextCursor, prevCursor}`; `prevCursor` is only set on timeline pages opened in the middle.
Group the timeline by `takenAtLocal` (wall-clock time at capture). `takenAt` is
the absolute instant. `DELETED` rows are tombstones: files are gone, only
`id`, `checksum`, `status` and timestamps are meaningful.

`source` is `UPLOAD` for files sent by a device or the web app and `EXTERNAL`
for files indexed in place from a read-only directory on the server (see
"External libraries"). `deletable` says whether the files can be deleted for good;
it is false for external assets. Those can be trashed and restored like any own
asset, but the trash is as far as they go: `/assets/delete`, `DELETE /trash` and the
retention purge silently skip them, so they stay `TRASHED` until they are restored
or their file leaves the library directory (the next scan then leaves a `DELETED`
tombstone). Clients should mark trashed assets with `deletable: false` as not
deletable and not offer permanent deletion for them. Deleting a local copy on a
phone is still fine.

| Method | Path | Notes |
|---|---|---|
| GET | `/assets?cursor&limit=200&hidden=false&includeHidden=false` | Active assets, newest `takenAt` first. Also includes the libraries of owners whose share the caller set to `showInTimeline` (see "Partner sharing"), never with `hidden=true`. `{items: [Asset], nextCursor}`; `nextCursor` null on the last page. `limit` max 1000. The default lists only non-hidden assets. `includeHidden=true` lists both mixed into one feed (the "Show hidden" toggle). `hidden=true` (deprecated, kept for older apps) lists only hidden ones. Optional `rating`: `1` to `5` = at least that many stars, `unrated` = no rating yet; anything else is `400`. Optional `kind` (case-insensitive): `photo` or `video` = only that `mediaKind`, `all` or absent = both; anything else is `400`. `kind` combines with `rating` and every position, and applies to merged partner rows too. Optional `origin`: `default` = only uploads (the read-write store, `source` `UPLOAD`), including merged partners' uploads; a library id (from `/me/libraries`) = only that read-only library of the caller, never partner rows; `all` or absent = everything. A well-formed id that is not one of the caller's libraries lists nothing; anything else is `400`. `origin` combines with `rating`, `kind` and every position. Position (use one): `cursor` continues older; `day=YYYY-MM-DD` starts at the newest item of that local capture day, or of the closest earlier day; `newerThan=<cursor>` continues newer (items still newest first). Pages started with `day` or `newerThan` carry `prevCursor` towards newer items (null at the top). |
| GET | `/assets/days?hidden&includeHidden&rating&kind&origin` | Local capture days that have items, same filters as `/assets` (`hidden=true` deprecated): `[{day: "2026-05-01", count: 12}]`, newest first. Clients sum the counts for a month list. |
| GET | `/assets/map?cellLon&cellLat&west&south&east&north&includeHidden=false` | Where the timeline's items were taken, grouped for a map: `[MapCluster]`, see [Map](#map). |
| GET | `/assets/map/items?west&south&east&north&cursor&limit=200&includeHidden=false` | The timeline's items taken inside a box, newest `takenAt` first, same page shape as `/assets` (pages by `cursor` only). See [Map](#map). |
| POST | `/assets` | Multipart upload, see below. |
| POST | `/assets/check` | `{checksums: [sha256 hex]}` (max 1000) returns `{matches: [{checksum, assetId, status}]}` for every checksum the server knows in any status. Use before uploading. |
| GET | `/assets/{id}` | `Asset` or `404` (also for tombstones). Own hidden assets are always readable here and on every per-asset endpoint. This and the four file endpoints below also serve assets a partner shares with the caller. |
| GET | `/assets/{id}/original` | The stored bytes, always the untouched original (also when edited). Supports `Range` (video seeking). `Content-Disposition: inline; filename=...` for the known photo and video formats, `attachment` for everything else (RAW files, unknown types). Like every file response it carries a `Content-Security-Policy` that forbids scripts (and, except for videos, `sandbox`), so a file opened in a browser tab can never act as a page of the site. |
| GET | `/assets/{id}/metadata` | Every metadata tag of the original file (also when edited), see [Metadata](#metadata). Same access as `/assets/{id}`, partners included. |
| GET | `/assets/{id}/preview?v` | JPEG, longest side 1600 px, of the effective (edited, if edited) image. `404` when `hasThumbnail` is false. Caching depends on `v`, see "Editing". |
| GET | `/assets/{id}/thumbnail?v` | JPEG, longest side 400 px, of the effective image. `404` when `hasThumbnail` is false. |
| GET | `/assets/{id}/tv?v` | JPEG for cast receivers, fitted into `SMEGSHOTS_TV_WIDTH` x `SMEGSHOTS_TV_HEIGHT` (default 1280x720, never upscaled): rendered from the edited image when edited, else from the original or, for RAW files, the camera's full-size embedded JPEG, turned upright, scaled with high-quality filtering, quality 95. Rendered on first request and kept with the derivatives. `404` for videos and formats the server can't decode (e.g. HEIC). |
| POST | `/assets/trash` | `{ids: [uuid]}` moves the caller's active assets to the trash, external (read-only library) ones included. Returns the requested `[Asset]` with their resulting status. (Servers before this rule left external assets `ACTIVE`; clients mark only what comes back `TRASHED`.) |
| POST | `/assets/restore` | `{ids}` moves trashed assets back. Returns `[Asset]`. |
| POST | `/assets/delete` | `{ids}` permanently deletes trashed assets and leaves tombstones. Active ids and external assets are ignored. `204`. |
| POST | `/assets/rating` | `{ids, rating}` with `rating` 0 (clear) to 5 stars. Works for read-only library assets and hidden assets too. Bumps `updatedAt`, so the sync feed carries the change. Returns the affected `[Asset]`. |
| POST | `/assets/hide` | `{ids}` hides assets (single click, no confirmation needed). Returns `[Asset]`. |
| POST | `/assets/unhide` | `{ids}` unhides. Returns `[Asset]`. |
| GET | `/trash?cursor&limit&includeHidden=false` | Trashed assets, most recently trashed first. Same page shape. Hidden assets appear only with `includeHidden=true`. |
| DELETE | `/trash` | Empties the trash; external assets stay in it. `204`. |

Trash retention defaults to 30 days, after which an hourly job purges; it never
applies to external assets. A trashed external asset stays trashed across library
scans, also when its file was moved or only touched meanwhile.
Trashing and restoring keep an edit; purging removes it with the other files.

### Map

Both endpoints cover what the caller's timeline covers: own active assets plus
those of partners merged into it (see "Partner sharing"), hidden ones only with
`includeHidden=true`, and only items that have `latitude`/`longitude`. The
timeline's `rating`, `kind` and `origin` filters do not apply.

`GET /assets/map` cuts the world into a grid of cells `cellLon` degrees wide and
`cellLat` degrees high, starting at longitude -180 and latitude -90, and returns
one `MapCluster` per cell that has items:

```json
{ "count": 12, "latitude": 48.138, "longitude": 11.576,
  "west": 11.575, "south": 48.137, "east": 11.577, "north": 48.139,
  "coverId": "uuid", "coverVersion": 0 }
```

- An item is in cell `floor((longitude + 180) / cellLon)`, `floor((latitude + 90) / cellLat)`.
  This is plain arithmetic on degrees on purpose (no map projection), so a client
  that holds the items itself can group them the same way.
- `latitude`/`longitude` are the average position of the cell's items, `west`,
  `south`, `east`, `north` the box around them (smallest and largest values, so a
  single item gives `west == east`).
- `coverId` is the newest item of the cell that has a thumbnail and
  `coverVersion` its `contentVersion` (for `/assets/{coverId}/thumbnail?v=`);
  both are null when no item of the cell has a thumbnail.
- `cellLon` (above 0, at most 360) and `cellLat` (above 0, at most 180) are
  required; the client picks them from its zoom level. `400` otherwise.
- `west`, `south`, `east`, `north` limit the answer to items inside that box,
  edges included. Give all four or none (none = the whole world); `west` greater
  than `east` is a box across the antimeridian. `400` for a partial box, values
  outside -180..180 / -90..90 or `south` above `north`. Ask for a box that ends
  on cell borders, otherwise the cells at its edge count only part of their items.
- Largest clusters first, at most 2000.

`GET /assets/map/items` lists the items inside a box (same box rules; no box
lists every item with a position). Called with a cluster's `west`, `south`,
`east`, `north` exactly as received, it returns exactly that cluster's items.

### Metadata

`GET /assets/{id}/metadata` returns everything metadata-extractor reads from the
original file (uploaded original, external library file; never the edited
image), for any format it supports: JPEG, HEIC, PNG, WebP, RAW/TIFF,
MP4/MOV/QuickTime and more.

```json
{
  "assetId": "uuid", "fileName": "FRK_5900.NEF",
  "groups": [
    {"name": "Exif IFD0", "tags": [{"id": 271, "name": "Make", "value": "NIKON CORPORATION"}]},
    {"name": "XMP", "tags": [{"id": 0, "name": "xmp:CreatorTool", "value": "NX Studio"}]}
  ],
  "errors": []
}
```

- `groups` are the file's metadata directories in file order. Several groups
  can share a name (e.g. one `Exif SubIFD` per sub-IFD of a RAW file); groups
  without tags are left out.
- `id` is the tag type, `name` its name and `value` the human-readable
  description (the raw string where none exists). Binary values read
  `"[N bytes]"`; values are cut to 2000 characters. XMP properties appear as
  tags of the `XMP` group with `id` 0, named by their property path.
- File system details (the `File` directory: server file name, size, mtime) and
  anything containing a server path are never included. `File Type` is.
- `errors` lists the reader's messages, empty if none. An unreadable or
  unsupported file still answers `200` with empty `groups` and an error.
- `404` like `/assets/{id}` (others' unshared assets, tombstones). `Cache-Control: private, max-age=86400`.

### Upload

`POST /assets` is the single-request upload for small files (the web app uses it).
Large files, especially videos, should use the [resumable upload](#resumable-upload).

`POST /assets` with `Content-Type: multipart/form-data` and two parts:

- `metadata`, content type `application/json`:
  `{"checksum": "<sha256 hex of the file>", "fileName": "IMG_0001.jpg", "mimeType": "image/jpeg",
    "takenAt": "2026-05-01T10:15:30Z", "timeZone": "Europe/Berlin", "deviceId": "...", "deviceAssetId": "..."}`
  Only `checksum`, `fileName` and `mimeType` are required. `takenAt` should be the
  media store's capture instant; `timeZone` the device zone at upload time. A date
  embedded in the file wins over `takenAt` (see "Capture date").
- `file`: the bytes.

Responses:

| Status | Meaning |
|---|---|
| `201` | Stored. Body is the new `Asset`. |
| `200` | Identical content already exists (active or trashed). Body is the existing `Asset` (possibly `edited`; dedupe always compares the original's checksum). Treat as backed up. |
| `410` | This content was deleted on the server earlier. Body is the tombstone `Asset`. Do not retry; mark the local file as "deleted on server". |
| `400` | Checksum does not match the bytes, or metadata invalid. |
| `415` | MIME type is neither `image/*` nor `video/*`, carries parameters, or is a document format such as `image/svg+xml`. |

EXIF date, camera and GPS are extracted server side for photos; ffprobe
supplies dimensions and duration for videos when ffmpeg is installed.

### Embedded rating

A photo that carries a rating starts with it: XMP `xmp:Rating` first, then the
EXIF `Rating` tag (0x4746), clamped to 0 to 5; a "rejected" marker (-1) or an
unreadable value counts as unrated. It is read once, when an upload or a
library file is first stored. From then on the rating lives in the database:
`POST /assets/rating` never touches the file, and uploading the same content
again keeps the stored rating. Ratings in `.xmp` sidecar files and in videos
are not read, and assets stored before this feature are not re-read.

### Capture date

`takenAt` and `takenAtLocal` come from the first source that has a usable value:

1. Photos: EXIF `DateTimeOriginal` (every EXIF sub IFD, then IFD0), then
   `DateTimeDigitized`, then IFD0 `DateTime`, then XMP `exif:DateTimeOriginal`,
   `xmp:CreateDate`, `photoshop:DateCreated`. Videos: ffprobe `creation_time`.
2. Uploads only: the client's `takenAt`.
3. A date in the file name: `IMG_20190501_100000`, `VID_…`, `Screenshot_20190501-100000`,
   `20190501_100000`, `2019-05-01 10.00.00`, `PXL_20260201_001951482` (Pixel names are UTC).
   A name with only a date (`IMG-20190501-WA0001`) means 12:00 local, so the day stays
   the same in any zone within twelve hours.
4. Photos: a weaker embedded date, creation dates before modification dates: EXIF
   `GPSDateStamp` with `GPSTimeStamp`; IPTC `Date Created` with `Time Created`, then
   `Digital Date Created` with `Digital Time Created`; the PNG text chunk `Creation Time`
   (RFC 1123, ISO 8601 or EXIF style); XMP `xmp:ModifyDate`; the PNG `tIME` chunk; last
   XMP `xmp:MetadataDate`, which every tag or rating edit moves.
5. The file's modification time.

XMP's `exif:DateTimeDigitized` and `tiff:DateTime` are aliases of `xmp:CreateDate` and
`xmp:ModifyDate` and count as those.

EXIF values use the matching `SubSecTime*` and `OffsetTime*` tags; without an
offset tag, Nikon's makernote World Time (zone plus daylight saving flag) supplies
it. Parsing is lenient (`:` or `-` in the date, optional `T`, fractional seconds,
trailing NULs and blanks). Blank or all-zero values, years before 1826 and dates
more than a year in the future are ignored. `takenAtLocal` is the embedded wall
clock when there is one, otherwise `takenAt` in the upload's `timeZone` (server
zone for libraries). An embedded time without an offset is placed in that zone,
except on upload when the client's `takenAt` lies within five minutes of it: then
`takenAt` is the client's instant. Video `creation_time` at the 1904 or 1970 epoch
counts as missing. The dates of step 4 follow the same rules, except that GPS time and
PNG `tIME` are UTC instants: `takenAtLocal` is that instant in the upload's `timeZone`
(server zone for libraries).

Re-reading (`POST /admin/libraries/{id}/reread-dates`, `POST /admin/assets/reread-dates`,
and once automatically a few minutes after the first start of a server version that has
it) applies these rules to indexed assets: library files are read again with the server
zone; uploads read their stored original and only change when it has an embedded date,
with the stored `takenAt` acting as the client hint. A step 4 date only replaces a stored
date that equals the stored original's modification time, i.e. an upload that came without
a client `takenAt`; a date a client sent stands. Only moves of a second or more
are written; they bump `updatedAt`, so they arrive through the sync feed. Thumbnails
and paths stay as they are.

Camera RAW files are accepted as photos: nef, nrw, cr2, cr3, crw, arw, srf,
sr2, raf, orf, rw2, rwl, pef, srw, dng, 3fr, fff, iiq, erf, mrw, mos, kdc,
dcr, x3f. Clients may send `application/octet-stream` or an empty type for
them; the server then derives `image/x-<vendor>-<ext>` from the file name.
The original is stored untouched; thumbnail and preview come from the JPEG
preview the camera embeds, turned upright with the RAW orientation tag.
Formats the built-in parser cannot read (notably CR3) use `exiftool` when
installed; otherwise `hasThumbnail` stays false. Missing thumbnails are
retried once after every start.

### Resumable upload

Uploads a file in chunks that survive dropped connections. The server keeps the
bytes received so far in a part file; a client that gets cut off asks for the
current offset and continues from there.

`UploadSession`:

```json
{"id": "uuid", "checksum": "<sha256 hex>", "fileName": "VID_0001.mp4", "size": 5900000000,
 "offset": 268435456, "expiresAt": "2026-05-08T10:15:30Z"}
```

`offset` is the number of bytes stored; the next chunk starts there. Sessions
expire `smegshots.uploads.session-ttl` (default 7 days, env
`SMEGSHOTS_UPLOAD_SESSION_TTL`) after their last create or chunk; an hourly job
deletes expired sessions and their part files.

| Method | Path | Notes |
|---|---|---|
| POST | `/assets/uploads` | Opens or resumes a session, see below. |
| GET | `/assets/uploads/{id}` | `200 UploadSession` with the current offset. `404` when unknown, expired or another user's. |
| PUT | `/assets/uploads/{id}?offset=N` | Body `application/octet-stream`: the next bytes. See below. |
| POST | `/assets/uploads/{id}/complete` | No body. Verifies and stores the file, see below. |
| DELETE | `/assets/uploads/{id}` | Abandons the session. `204`. |

**Create.** Body is the upload `metadata` JSON from above plus `"size"` (total
bytes, required, `>= 0`):

| Status | Meaning |
|---|---|
| `201` | New session, `offset` 0. |
| `200` + `UploadSession` | An unexpired session for this checksum exists; it is returned with its current offset, its metadata replaced and its expiry renewed. A session with a different `size` is discarded and a new one created (`201`). |
| `200` + `Asset` | The content is already stored (active or trashed). Header `X-Upload-Complete: true`. Treat as backed up. |
| `410` + `Asset` | The content was deleted on the server earlier (tombstone). Header `X-Upload-Complete: true`. Do not retry. |
| `400` | Metadata invalid. |
| `415` | MIME type is not accepted, as for `POST /assets` (RAW files by name as there). |
| `507` | Not enough free disk space for `size` plus 1 GB headroom. |

Asset and session bodies are told apart by the `X-Upload-Complete` header.

**Chunk.** `PUT /assets/uploads/{id}?offset=N` appends the request body.

| Status | Meaning |
|---|---|
| `200` | Stored. Body is the `UploadSession` with the new offset. |
| `409` | `N` is not the server's offset, or another request for this session is running. Body is the `UploadSession`; continue from its `offset`. |
| `413` | Chunk larger than 256 MiB. |
| `400` | Chunk would go past `size`. Nothing of it is kept. |
| `404` | Unknown, expired or another user's session. |

Chunks need no fixed size or alignment. When the connection drops mid-chunk the
bytes that arrived are kept, so the offset afterwards may be anywhere; always
resync with `GET` (or the `409` body) before continuing.

**Complete.** `POST /assets/uploads/{id}/complete` once `offset == size`.
The server hashes the file (this takes a while for multi-GB videos; use a
generous read timeout) and stores it exactly like `POST /assets`:

| Status | Meaning |
|---|---|
| `201` / `200` / `410` | Same as `POST /assets` (created, duplicate, tombstone). Header `X-Upload-Complete: true`. The session is gone. |
| `409` | `offset != size`, or a chunk is still being written. Body is the `UploadSession`. |
| `400` | `Checksum mismatch`: the bytes do not hash to `checksum`. The session and its bytes are deleted; start over. |
| `404` | Unknown session, e.g. a repeated `complete` after success. Check `POST /assets/check` if unsure. |

## Editing

Owners edit their own photos on the device and upload the rendered result: a
full-size JPEG plus the recipe that produced it. The original is never touched;
`/original` keeps serving its exact bytes, `/edit/image` serves the edited JPEG,
and `/preview`, `/thumbnail` and `/tv` show the edited version. Reverting drops
the edit and the derivatives come from the original again.

Editable (`editable: true`): the caller's own photos with MIME type
`image/jpeg`, `image/png`, `image/heic`, `image/heif` or `image/webp`, and RAW
photos that have an embedded preview (`hasThumbnail`) or are already edited.
Videos, tombstones and shared assets are not editable. RAW photos are edited
from their embedded JPEG (`/edit/source`) and saved as a JPEG rendition.

`AssetEdit`:

```json
{"assetId": "uuid", "contentVersion": 1, "editedAt": "2026-05-01T10:15:30Z",
 "width": 3000, "height": 2000, "sizeBytes": 1234567, "recipe": {"version": 1}}
```

`recipe` is the JSON object the client sent, returned verbatim; the server only
checks that it is an object of at most 1 MiB with an integer `version`.

| Method | Path | Body | Responses |
|---|---|---|---|
| GET | `/assets/{id}/edit` | | `200 AssetEdit`; `404` when not edited, unknown, or not the caller's own |
| PUT | `/assets/{id}/edit` | multipart: `recipe` (`application/json` object) and `image` (`image/jpeg`) | `200 Asset` with `edited: true`, `contentVersion` +1 and `updatedAt` bumped; `400` recipe invalid, image undecodable, more than 100 megapixels, or asset not editable (e.g. a video); `404` unknown, not own, or tombstone; `409` asset is in the trash; `413` image larger than 100 MiB; `415` image is not a JPEG; `507` server disk low. The last writer wins. |
| DELETE | `/assets/{id}/edit` | | `200 Asset` with `edited: false` and `contentVersion` +1; idempotent: an unedited asset answers `200` unchanged (no version bump); `404` unknown or not own |
| GET | `/assets/{id}/edit/image?v` | | The edited JPEG, `Content-Disposition: inline; filename=<name without extension>-edited.jpg`, supports `Range`; `404` when not edited. Partners may read it for shared assets, like `/preview`. |
| GET | `/assets/{id}/edit/source` | | What to edit from (owner only): for RAW files the largest embedded JPEG turned upright (quality 95, cached; the camera's bytes as-is when already upright), for other photos the original bytes. `400` for videos; `404` for RAW files without an embedded JPEG. Cached immutably. |

Partners get `404` on `GET /edit`, `PUT`, `DELETE` and `/edit/source`.

**`width`/`height` and dimensions.** The saved edit's dimensions come from the
JPEG header (swapped for EXIF orientations 5 to 8); they become the asset's
`width`/`height`, the original's stay in `originalWidth`/`originalHeight`.

**Caching.** `/preview`, `/thumbnail`, `/tv` and `/edit/image` change when an
edit is saved or reverted. Requested with `?v=<contentVersion>` they answer
`Cache-Control: private, max-age=31536000, immutable`; without `v` they answer
`Cache-Control: no-cache, private` with `ETag: "<id>-<contentVersion>"` and
`304` on a matching `If-None-Match`. `/original` and `/edit/source` never
change and are always cached immutably.

**Dedupe.** `checksum` stays the original's; `/assets/check` and uploads match
the original content, so re-uploading an edited photo's original answers `200`
with the edited asset.

**External libraries.** Library photos can be edited too; the edit is stored
under the server's storage root and the library file is never touched. An
unchanged file keeps its edit, a file moved inside the library keeps it (the
derivatives are rebuilt from the edit), a modified or vanished file becomes a
tombstone and its edit is discarded, as does removing the library.

**Sync.** Saving and reverting bump `updatedAt` and `contentVersion`, so the
change appears in `/sync/changes` and in partners' `/shared/{ownerId}/changes`.
Clients whose cached row has a lower `contentVersion` drop their cached
derivatives of that asset. Tombstones carry `edited: false`.

## Albums

Albums belong to the caller and reference the caller's assets. Deleting an
album never touches assets. Trashed assets vanish from album views and counts
and reappear on restore; tombstones are never listed.

`Album`: `{id, name, description, coverAssetId, assetCount, hidden, createdAt, updatedAt, ownerId, ownerName, shared}`.
`coverAssetId` is the chosen cover or, by default, the newest active member;
null for an empty album. `ownerId`, `ownerName` and `shared` work as on `Asset`.

`GET /albums/{id}`, `/albums/{id}/assets` and `/albums/{id}/asset-ids` also
serve a partner's non-hidden albums. A partner sees only members visible to
them (see "Partner sharing"), in the listing and in `assetCount`; a chosen
cover they cannot see falls back to the newest member they can. Every album
mutation on a partner's album answers `404`.

| Method | Path | Notes |
|---|---|---|
| GET | `/albums?includeHidden=false&hidden=false` | `[Album]` of the caller, sorted by name; by default only visible albums, with hidden members left out of `assetCount` and cover. `includeHidden=true` mixes the caller's hidden albums in and counts hidden members of every album (cover too). `hidden=true` (deprecated, kept for older apps) lists only hidden albums. |
| POST | `/albums` | `{name, description?, coverAssetId?, hidden?}` returns `201 Album`. `hidden: true` creates the album hidden in one call. |
| GET | `/albums/{id}?includeHidden=false` | `Album` or `404` (also for other users' unshared albums); own hidden albums are always readable. `includeHidden=true` counts hidden members in `assetCount` and cover. |
| PUT | `/albums/{id}` | `{name, description?, coverAssetId?}`; `hidden` is ignored here (use hide/unhide). `name` max 128, `description` max 1024 characters; an omitted or blank `description` clears it (`null` in responses). Omitting `coverAssetId` keeps the current choice; a given one must be a member, else `400`. |
| DELETE | `/albums/{id}` | `204`. Assets stay. |
| GET | `/albums/{id}/assets?cursor&limit=200&rating&kind&includeHidden=false` | Members, newest `takenAt` first, same page shape as the timeline. `rating` and `kind` filter like on `/assets`; `assetCount` and the cover ignore them. Hidden members of a normal album only with `includeHidden=true`; a hidden album always lists all its members. |
| GET | `/albums/{id}/asset-ids?rating&kind&includeHidden=false` | All member ids as a JSON array in album order (newest first), filtered like the pages (`includeHidden` included); lets clients shuffle a whole album at once. |
| POST | `/albums/{id}/assets` | `{ids}` adds the caller's assets; unknown, foreign, tombstoned or already present ids are ignored. Returns the `Album`. |
| POST | `/albums/{id}/assets/remove` | `{ids}` removes members. Returns the `Album`. A removed cover falls back to automatic. |
| POST | `/albums/{id}/hide` | Hides the album. Returns the `Album`. Assets added to a hidden album later become hidden themselves; removing them from it does not unhide them. |
| POST | `/albums/{id}/unhide` | Unhides. Returns the `Album`. |
| GET | `/assets/{id}/albums?includeHidden=false` | `[Album]` of the caller containing that asset; hidden albums (and hidden members in counts and covers) only with `includeHidden=true`. `[]` for a partner's asset. |

## Hidden content

Hiding is a visibility flag, a single reversible call. The server does not lock
hidden content: there is no server-side PIN or unlock, and hidden content never
causes a `403`. A PIN, if any, is a client feature, kept per device or browser
and not synced. Clients show hidden content through one "Show hidden" toggle
and tell the server per request: while it is on they pass `includeHidden=true`
to every listing. One exception in the apps: their "Add to album" dialog always
offers hidden albums as targets, so with the toggle off it asks
`GET /albums?includeHidden=true` and `GET /assets/{id}/albums?includeHidden=true`
and uses only the hidden albums of the answer.

Lists exclude hidden content by default. `includeHidden=true` is accepted by:

- `GET /assets` and `/assets/days`: hidden assets mixed into the timeline.
- `GET /assets/map` and `/assets/map/items`: hidden assets counted and listed on the map.
- `GET /albums`: hidden albums mixed in by name; counts and covers include hidden members.
- `GET /albums/{id}`: `assetCount` and cover include hidden members.
- `GET /albums/{id}/assets` and `/albums/{id}/asset-ids`: hidden members of normal albums.
  A hidden album always lists all its members, hidden or not.
- `GET /trash`: hidden trashed assets.
- `GET /assets/{id}/albums`: hidden albums containing the asset.

Direct reads by the owner always work, hidden or not: `GET /assets/{id}` and its
`/original`, `/preview`, `/thumbnail`, `/tv`, `/metadata`, `/edit`,
`/edit/image` and `/edit/source`, and `GET /albums/{id}` of a hidden album with
its members. Mutations need nothing extra either: rating, hide, unhide, edit
save and revert, trash, adding to and removing from albums,
`POST /albums/{id}/hide|unhide`, and `POST /albums` with `hidden: true`.
The sync feed carries hidden rows with `hidden: true`.

Partners never see hidden content: no hidden assets, no members of hidden
albums and no hidden albums, whatever parameters they send (see "Partner
sharing").

`Stats` gained `hidden`, the number of active hidden assets, which are not
counted in `photos` and `videos`.

**Deprecated, kept for older apps for one release:**

- `GET /assets?hidden=true`, `/assets/days?hidden=true` and `GET /albums?hidden=true`
  (hidden-only listings) still work.
- `Me` fields `hiddenPinSet` (always `false`), `hiddenUnlocked` (always `true`),
  `hiddenUnlockedUntil` and `hiddenPinTag` (always `null`).
- `POST /me/hidden/unlock`, `POST /me/hidden/lock` and `PUT /me/hidden-pin`:
  no-ops answering `200 Me`; any body is ignored.
- The `X-Show-Hidden` request header has no effect; CORS still allows it.

## Users

| Method | Path | Response |
|---|---|---|
| GET | `/users` | `200 [UserSummary]`: every user except the caller, sorted by username. Open to all signed-in users, to pick sharing partners. |

## Partner sharing

An owner shares their whole library read-only with another user, the partner,
directly and without an invitation. The owner can revoke, the partner can leave.

`OutgoingShare`: `{partner: UserSummary, createdAt}`.
`IncomingShare`: `{owner: UserSummary, showInTimeline, createdAt}`.
`PartnerChange`: `{id, removed, asset: Asset|null}`.

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/sharing/partners` | | `200 [OutgoingShare]`, by partner username |
| PUT | `/sharing/partners/{userId}` | | `201 OutgoingShare` when new, `200` when it already existed; `400` for yourself; `404` unknown user |
| DELETE | `/sharing/partners/{userId}` | | `204`, idempotent |
| GET | `/sharing/incoming` | | `200 [IncomingShare]`, by owner username |
| PUT | `/sharing/incoming/{ownerId}` | `{showInTimeline}` | `200 IncomingShare`; `404` when not shared with you; `400` when `showInTimeline` is missing |
| DELETE | `/sharing/incoming/{ownerId}` | | `204`, leaves the share; idempotent |
| GET | `/shared/{ownerId}/assets?cursor&day&newerThan&limit=200&rating&kind` | | `200` page of `Asset`, positions, `rating` and `kind` as on `/assets` (including `prevCursor`); no hidden parameters and no `origin` (partners do not see library ids) |
| GET | `/shared/{ownerId}/assets/days?rating&kind` | | `200 [{day, count}]` |
| GET | `/shared/{ownerId}/albums` | | `200 [Album]`, the owner's non-hidden albums by name |
| GET | `/shared/{ownerId}/changes?cursor&limit=500` | | `200 {items: [PartnerChange], nextCursor}`, see below. `limit` max 2000 |

All `/shared/{ownerId}/**` endpoints answer `404` unless `ownerId` shares with
the caller, e.g. after a revoke or leave; clients then drop what they cached.

**What a partner sees.** Active assets of the owner that are not hidden and not
a member of any hidden album, uploads and external library files alike; plus
the owner's non-hidden albums. Trashed, deleted and hidden content disappears.
Ratings are the owner's and can be used as filters, but not changed.

**Reads, not mutations.** Partners may view, download originals (with `Range`),
previews, thumbnails, TV images and edited images (`/edit/image`), run
slideshows and cast. They cannot edit (`editable` is false, see "Editing"). Every asset
mutation (`trash`, `restore`, `delete`, `rating`, `hide`, `unhide`, adding to
an album) silently ignores ids of other users' assets; album mutations on a
partner's album answer `404`.

**Timeline.** With `showInTimeline` true (set by the partner, default false),
the owner's visible assets join the partner's `GET /assets`, `/assets/days`,
`/assets/map` and `/assets/map/items`,
including with `includeHidden=true` but never with `hidden=true`. Merging is
one-way: the owner's timeline is unaffected.

**Change feed.** `/shared/{ownerId}/changes` lists the owner's asset rows whose
`updatedAt` is after the cursor, oldest change first. Visible rows come as
`{id, removed: false, asset}`; rows the partner may no longer see (trashed,
deleted, hidden, or in a hidden album) as `{id, removed: true, asset: null}`
and must be dropped. Hiding, unhiding or deleting an album, and removing
assets from a hidden album, bump the members' `updatedAt` so they show up
here. A first download (no cursor) leaves out removed rows. `nextCursor` is
the position after the last row of the page and is null only when the page
is empty; keep the last non-null one and continue from it next time.

**Owner-only.** `/sync/changes`, `/assets/check`, `/trash` and `/me/stats` only
ever cover the caller's own library. Devices must keep partner data apart from
their own index (it is matched by checksum).

## External libraries (admin)

An admin can register a directory on the server for a user. Files below it are
indexed in place: nothing is copied, moved or deleted there, ever. Thumbnails
and previews are generated into the normal storage root. Supported extensions:
jpg, jpeg, png, webp, gif, heic, heif, avif, the RAW extensions listed under
"Upload", mp4, m4v, mov, 3gp, mkv, webm, avi, mts, m2ts. Hidden entries (names starting with a dot, `@eaDir`,
`#recycle`) are skipped.

`Library`: `{id, ownerId, ownerUsername, name, path, fileCount, lastScanStartedAt,
lastScanFinishedAt, lastScanError, scanning, errorCount, duplicateCount}`. The counts
refer to the latest scan's issue log.

| Method | Path | Notes |
|---|---|---|
| GET | `/admin/libraries` | `[Library]` |
| POST | `/admin/libraries` | `{ownerId, name, path}`. Path must be absolute, readable, outside the storage root and not overlapping another library (`400`/`409`). Returns `201 Library` and starts a scan. |
| GET | `/admin/libraries/{id}/issues` | Issue log of the latest scan, errors first: `[{kind: ERROR|DUPLICATE, path, message, occurredAt}]`. `ERROR`: the file could not be indexed (message says why, e.g. "Permission denied: …"), it was indexed but no preview could be made ("Indexed, but no preview: …", or "No preview: …" when an unchanged file still fails on a later scan; every scan retries missing previews, e.g. after installing ffmpeg or exiftool), or the scan stopped (path is the library root). `DUPLICATE`: skipped because the same content already exists (message names the existing file or upload). Replaced by every scan, at most 2000 entries. |
| POST | `/admin/libraries/{id}/scan` | Queues a rescan, `202`. A scan already running is not duplicated. |
| POST | `/admin/libraries/{id}/reread-dates` | Queues a re-read of the capture dates of the library's active assets (see "Capture date"), `202`; `404` for an unknown library. Runs on the scan queue, so never at the same time as a scan. |
| DELETE | `/admin/libraries/{id}` | Removes the index entries (as `DELETED` tombstones in the sync feed) and derivatives. Files are untouched. `204`. |

Scans also run automatically every `SMEGSHOTS_LIBRARY_SCAN_INTERVAL` (default
1h), starting two minutes after boot. A rescan indexes new files, re-indexes
files whose size or modification time changed, tombstones files that vanished,
adopts the new path when a file was moved or renamed inside the library (same content, old file gone),
and skips files whose content is already in the user's library (for example a
camera upload of the same photo); an upload of content that exists in a library
is answered with `200` and the external asset. Edits of library photos follow
the rules under "Editing".

## Backup (admin)

The server backs itself up with [restic](https://restic.net); setup and restore are described in
[BACKUP.md](BACKUP.md).

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/admin/backup` | | `200 Backup` |
| PUT | `/admin/backup` | `BackupSettings` | `200 Backup`; `400` with the first problem as `message` |
| POST | `/admin/backup/test` | | `200 { ok, repositoryExists, message }`: tries the saved destination and password without changing anything; answers within about two minutes. `409` before settings were saved. |
| POST | `/admin/backup/run` | | `202`, a backup starts in the background; `409` while a backup or check runs, or before settings were saved |
| POST | `/admin/backup/check` | | `202`, an integrity check starts; `409` as above |
| POST | `/admin/backup/cancel` | | `204`; stops the running backup or check, a no-op while idle |
| GET | `/admin/backup/snapshots?refresh=false` | | `200 [Snapshot]`, newest first, at most 200. Read from the repository on first use and after each backup; `refresh=true` reads it again. `409` with restic's explanation when the repository cannot be read. |
| GET | `/admin/backup/ssh-key` | | `200 { publicKey }`: the server's public SSH key for SFTP destinations in OpenSSH's one-line form, created on first request. `409` when `ssh-keygen` cannot be run. |

`Backup`:

```json
{ "settings": { "…": "BackupSettings without secret values, null until saved" },
  "passwordSet": true, "secretKeySet": false,
  "status": { "resticVersion": "0.20.0",
    "running": { "kind": "BACKUP", "phase": "Uploading", "startedAt": "2026-11-27T02:00:00Z", "percent": 0.25,
                 "filesDone": 250, "totalFiles": 1000, "bytesDone": 1073741824, "totalBytes": 4294967296,
                 "secondsRemaining": 125 },
    "nextRunAt": "2026-11-28T02:00:00Z",
    "lastBackupStartedAt": "…", "lastBackupFinishedAt": "…", "lastBackupOk": true,
    "lastBackupMessage": "Snapshot 1a2b3c4d: 1234 files, 5.0 GiB; 4 new, 1 changed, 1.0 MiB added",
    "lastSuccessAt": "…", "lastCheckFinishedAt": "…", "lastCheckOk": true, "lastCheckMessage": "…",
    "repositoryBytes": 2199023255552 } }
```

- `resticVersion` is null when restic cannot be run on the server.
- `running` is null while idle; `kind` is `BACKUP` or `CHECK`; `percent` (0 to 1) and the counters are
  null outside the upload phase. `phase` is text to show.
- `lastBackupOk` is true for a backup that made a snapshot; when some files could not be read the
  message says so. All `last…` fields and `repositoryBytes` are null until there was such a run.

`BackupSettings`:

```json
{ "destination": { "type": "SFTP", "host": "u123456.your-storagebox.de", "port": 23, "user": "u123456",
                   "path": "smegshots", "endpoint": null, "bucket": null, "region": null, "url": null,
                   "repository": null, "accessKey": null, "secretKey": null,
                   "environment": {}, "options": [] },
  "password": null,
  "contents": { "database": true, "derivatives": true, "libraryIds": [], "excludes": [] },
  "schedule": { "enabled": true, "time": "03:00", "days": [] },
  "retention": { "keepLast": null, "keepDaily": 7, "keepWeekly": 4, "keepMonthly": 12, "keepYearly": null, "prune": true },
  "check": { "enabled": true, "day": "SUNDAY", "readDataPercent": 2 },
  "tuning": { "uploadLimitKib": null, "compression": "AUTO" } }
```

- `destination.type` decides which fields count; the others are dropped:
  `SFTP` host, port (default 22), user, path (relative to the login directory unless it starts with `/`);
  `S3` endpoint, bucket, path (optional prefix), region (optional), accessKey, secretKey;
  `B2` bucket, path (optional), accessKey (key id), secretKey (application key);
  `REST` url, accessKey (user, optional), secretKey (its password);
  `LOCAL` path (absolute); `CUSTOM` repository (as restic takes it).
- `environment` (extra variables for restic) and `options` (`key=value` for restic's `-o`) apply to every type.
- Secrets are write-only: `password`, `destination.secretKey` and the values of `environment`. Responses
  carry null (or `""` per variable name); a request that leaves one null or empty keeps the stored
  value. `secretKey` and variable values only carry over while `type` stays the same.
- `contents`: originals and edits are always backed up; `database` adds a dump, `derivatives` the
  thumbnails and previews, `libraryIds` external libraries, `excludes` are restic exclude patterns.
- `schedule.time` is `HH:mm` in the server's time zone; `days` (`MONDAY` … `SUNDAY`) empty means every day.
- `retention`: restic's keep rules, null for a rule not used; all null keeps every snapshot. `prune`
  deletes the data of removed snapshots from the storage.
- `check`: after the scheduled backup on `day`, reading `readDataPercent` (0 to 100) % of the data back.
- `tuning.compression`: `AUTO`, `MAX` or `OFF`.
- Parts left out of a request default to: `contents` and `tuning` as shown, `schedule` off at 03:00,
  `retention` without keep rules and with `prune`, `check` off.

`Snapshot`: `{ "id", "time", "paths": [], "files", "bytes", "bytesAdded" }`; `files` and `bytes` are
what the snapshot holds, `bytesAdded` what it added to the storage; null where restic did not record it.

## Background jobs (admin)

| Method | Path | Notes |
|---|---|---|
| GET | `/admin/jobs` | `[Job]`, at most 100: running jobs first (oldest start first), then scheduled ones in the order they are due (those waiting for their worker before those waiting for a time), then finished ones, newest first. |

`Job`:

```json
{ "id": "uuid", "kind": "LIBRARY_SCAN", "title": "Scan library NAS photos", "state": "RUNNING",
  "createdAt": "2026-05-01T10:00:00Z", "scheduledFor": null, "startedAt": "2026-05-01T10:00:05Z",
  "finishedAt": null, "done": 1234, "total": 5000, "message": null }
```

- `state`: `SCHEDULED` (waiting for its worker, or for `scheduledFor` when that is set), `RUNNING`,
  `SUCCEEDED`, `FAILED`.
- `kind`: `LIBRARY_SCAN`, `LIBRARY_SCAN_ALL` (the periodic round that queues a scan per library; only
  ever listed as scheduled), `LIBRARY_DATE_REREAD`, `UPLOAD_DATE_REREAD`, `CAPTURE_DATE_BACKFILL`
  (the one-time re-read after an upgrade; the re-reads it starts are jobs of their own),
  `VIDEO_LOCATION_BACKFILL` (the one-time reading of video positions after an upgrade; it
  fails and runs again on the next start when no video file could be read),
  `THUMBNAIL_BACKFILL`, `TRASH_PURGE`, `UPLOAD_SESSION_PURGE`, `BACKUP` (also listed as scheduled
  for its next run; progress counts files), `BACKUP_CHECK`. Clients must tolerate new kinds;
  `title` is the text to show.
- `done` and `total` count the items handled so far; either is null while unknown. For a library
  scan `total` is the file count of the previous scan, so `done` may pass it.
- `message` is the result summary of a finished job (`"42 files, 3 indexed, 0 duplicates, 0 removed,
  0 failed"`, `"120 checked, 4 updated, 0 failed"`) or the error of a failed one, at most 500
  characters.

The list lives in memory: it starts empty after a restart, and beyond 100 entries the oldest
finished ones are dropped (waiting and running jobs always stay). The hourly purge jobs are only
kept as finished entries when they purged something or failed.

## Sync feed

`GET /sync/changes?cursor&limit=500` returns every asset row of the caller
(never partners' rows; they have their own feed under "Partner sharing")
whose `updatedAt` is after the cursor, oldest change first, including `TRASHED`
and `DELETED` rows. Page shape is the same as the timeline, but `nextCursor`
is the position after the last row whenever the page has items and only null
when the page is empty (same rule as the partner feed). Clients loop until a
page has no items and store the last non-null `nextCursor`; the next sync
resumes from it and gets only newer changes. Start without a cursor for a full
index download. `limit` max 2000. Edit saves and reverts
bump `updatedAt` and `contentVersion`, so they arrive here like any other change.
