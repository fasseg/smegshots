# smegshots

Self-hosted, Google-Photos-style photo and video collection for a home server
that is not always reachable.

| Component  | Directory   | Stack                                                        |
|------------|-------------|--------------------------------------------------------------|
| Backend    | `backend/`  | Java, Spring Boot, Spring Security, Spring Data JPA, PostgreSQL, Maven |
| Web app    | `frontend/` | React, TypeScript, Vite. Browsing only, no sync.             |

The Android app (camera-roll backup and photo browser) is a separate client for this server. It is free of charge,
closed source and not part of this repository.

Originals are stored byte-exact on the server filesystem; metadata lives in PostgreSQL.
API contract: [docs/API.md](docs/API.md). Per-component instructions: [backend/README.md](backend/README.md),
[frontend/README.md](frontend/README.md).

## Quick start

Development (two terminals):

```bash
# backend: needs a PostgreSQL at localhost:5432 (db/user/password "smegshots")
cd backend && SMEGSHOTS_ADMIN_PASSWORD=change-me mvn spring-boot:run
# web app with /api proxied to the backend
cd frontend && npm install && npm run dev
```

Home server (one container for API and web app, plus PostgreSQL):

```bash
SMEGSHOTS_ADMIN_PASSWORD=change-me docker compose up -d --build
```

Then open `http://<server>:8080`, log in as `admin`, create a user, and point the
Android app at the same URL. Back up `./data` together with the database: the
admin page has a restic backup for both, see [docs/BACKUP.md](docs/BACKUP.md).

Arch Linux host with systemd, no Docker (see `deploy/`):

```bash
ssh host sudo pacman -S --needed jre-openjdk ffmpeg perl-image-exiftool   # once
ssh host sudo pacman -S --needed restic openssh       # once, for the admin's backup
ssh host sudo bash -s < deploy/install.sh             # once: user, dirs, env template, unit
# create the PostgreSQL role and database yourself, enter them in /etc/smegshots/env
deploy/deploy.sh user@host                            # every release: build, upload, restart
```

`install.sh` leaves PostgreSQL alone and writes `/etc/smegshots/env` with
placeholders for the database URL, credentials, storage root, admin password and
port. Edit it, then `systemctl restart smegshots`. Give the SSH user the rules
from `deploy/sudoers.example` so the deploy needs no password prompt.

External libraries only need read access: make the directory readable by the
`smegshots` user (`setfacl -R -m u:smegshots:rX /path` or group permissions),
and if it lives under `/home`, add a drop-in with `ProtectHome=read-only`,
because the unit hides home directories entirely by default.

Optional mutual TLS (client certificates per device, enforced by nginx): see
[deploy/CLIENT-CERTS.md](deploy/CLIENT-CERTS.md).

Behind nginx, set `SERVER_ADDRESS=127.0.0.1` in `/etc/smegshots/env` so the backend
is only reachable through it; otherwise its port answers on every interface without
TLS or a client certificate.

Behind nginx, `client_max_body_size` must be at least the upload chunk size
(256 MiB); `client_max_body_size 300m;` is recommended. Large videos arrive in
chunks through the resumable upload API, so very large single-request uploads
are no longer needed. `proxy_request_buffering off;` lets the backend keep the
part of a chunk that arrived before a connection dropped, and a
`proxy_read_timeout` of a few minutes covers the final hash of multi-GB files.

The unit runs with `ProtectSystem=strict`, so only `/var/lib/smegshots` is
writable by default. When `SMEGSHOTS_STORAGE_ROOT` points elsewhere, re-run
`install.sh` after editing the env file: it creates the directory and a systemd
drop-in that allows writes there and waits for its mount at boot.

## Scope decisions (2026-10-19)

### Version 1
- Auto-backup of the stock camera folder (photos and videos), including initial backfill.
- Backup conditions: Wi-Fi/unmetered only, optionally only while charging.
- Content-hash dedupe on upload; local asset to server asset mapping on the phone.
- Per-item backup badge and a backup-status screen (pending count, errors, pause, sync now).
- "Delete from device" (keep on server) and "Delete everywhere", single and multi-select.
- Bulk "free up space" for verified-uploaded items older than N days, with review screen.
- Server trash with 30-day retention, restore, empty trash.
- Offline browsing on Android through a cached thumbnail and metadata index.
- Timeline grouped by day and month (Android and web).
- Viewer with info panel: date, camera, resolution, size, GPS coordinates.
- Server-generated thumbnail and preview for photos and videos (ffmpeg); video playback of the original, no transcoding.
- Download original from the web app.
- Multiple user accounts created by an admin, each with a separate library; username/password login.
- Deleting on the server does not delete from the phone; a tombstone prevents re-upload.
- Camera RAW files (NEF, NRW, CR2, CR3, ARW, RAF, ORF, RW2, PEF, SRW, DNG and more): stored untouched, thumbnails and previews from the JPEG the camera embeds.
- Admin-registered read-only directories on the server ("external libraries"), indexed in place; their assets can never be trashed or deleted.
- Manual albums: create, rename, describe, pick a cover, add and remove assets, delete the album without touching assets.
- Hidden items: hide and unhide photos and albums with one click. Hidden is a view filter: a global "Show hidden" toggle (web header, Android top bar/account menu) mixes hidden photos, videos and albums into all normal views by sending `includeHidden=true`; the server never locks anything. The toggle is local per device/browser and stays on until switched off. An optional PIN guards turning it on; it lives only on that device (scrypt verifier in the browser, Keystore-backed verifier on Android), is set, changed or removed in the profile dialog and is removed by logging out. Android keeps an encrypted on-device copy of hidden thumbnails and viewed previews for offline use. Partners never see hidden content.
- Admin-configured encrypted backup with restic (SFTP such as a Hetzner Storage Box, S3-compatible storage, Backblaze B2, restic REST server, a local directory or any other restic repository): storage root, database dump and chosen external libraries; schedule, keep rules, integrity check, progress and snapshot list on the admin page. See [docs/BACKUP.md](docs/BACKUP.md).
- Map (web and Android): items that carry GPS coordinates, photos and videos alike, appear on a map, nearby ones grouped into one marker with a thumbnail and a count; a marker opens the items taken there. The map background comes from OpenFreeMap (OpenStreetMap data) and is loaded by the browser or phone directly; the address is a server setting (`SMEGSHOTS_MAP_STYLE_URL`). Photos, thumbnails and coordinates stay on the server.
- Server reachability is opportunistic: HTTPS with a public CA or plain HTTP on LAN/VPN.

### Later
Favorites, additional device folders, fast date scrubber, public share links,
place names for the map (reverse geocoding), "on this day" memories, HEIC and Ultra HDR, motion photo
playback, optional sync of server deletions to the phone, share-to intent, upload from the
web app, custom CA trust in the app.

### Not required
Face recognition, semantic search, OCR, partner sharing,
collaborative albums, comments, stacks, RAW, tags, ratings, metadata editing, compression,
quotas, printing, casting, push notifications, any image editing or AI feature.

## License

smegshots (backend and web app) is free software under the GNU General Public License, version 3
(`GPL-3.0-only`); see [LICENSE](LICENSE).
