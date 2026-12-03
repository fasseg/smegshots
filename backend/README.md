# smegshots backend

Spring Boot 4 service that stores originals on disk and metadata in PostgreSQL.
API reference: [../docs/API.md](../docs/API.md).

## Requirements

- JDK 25 or newer, Maven 3.9
- PostgreSQL 15 or newer
- `ffmpeg` and `ffprobe` on the PATH for video thumbnails and metadata (photos work without them)
- Optional `exiftool` for previews of RAW formats the built-in parser does not cover, notably Canon CR3
- Optional, for the admin's backup ([../docs/BACKUP.md](../docs/BACKUP.md)): `restic` 0.17 or newer, `ssh` and `ssh-keygen` for SFTP destinations, `pg_dump` (not older than the database server) for the database dump

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SMEGSHOTS_DB_URL` | `jdbc:postgresql://localhost:5432/smegshots` | JDBC URL |
| `SMEGSHOTS_DB_USER` / `SMEGSHOTS_DB_PASSWORD` | `smegshots` / `smegshots` | DB credentials |
| `SMEGSHOTS_STORAGE_ROOT` | `./data` | Directory for originals, derivatives and upload temp files |
| `SMEGSHOTS_ADMIN_PASSWORD` | generated | Password of the `admin` user created on first start |
| `SMEGSHOTS_TRASH_RETENTION` | `30d` | Time trashed assets stay restorable |
| `SMEGSHOTS_CORS_ORIGINS` | empty | Comma-separated origins allowed for browser access when the web app is served from another origin |
| `SMEGSHOTS_FFMPEG` / `SMEGSHOTS_FFPROBE` | `ffmpeg` / `ffprobe` | Binary paths |
| `SMEGSHOTS_EXIFTOOL` | `exiftool` | Fallback for RAW previews |
| `SMEGSHOTS_LIBRARY_SCAN_INTERVAL` | `1h` | How often external libraries are rescanned |
| `SMEGSHOTS_UPLOAD_SESSION_TTL` | `7d` | Idle time after which an unfinished resumable upload and its part file are deleted |
| `SMEGSHOTS_TOKEN_IDLE_TIMEOUT` | `90d` | A device or browser that did not talk to the server for this long has to sign in again |
| `SMEGSHOTS_MAX_FAILED_LOGINS` / `SMEGSHOTS_FAILED_LOGIN_WINDOW` | `10` / `15m` | Wrong passwords for one user name from one address within the window before sign-in answers `429`; five times as many for one user name from anywhere |
| `SERVER_ADDRESS` | all interfaces | Set to `127.0.0.1` behind a reverse proxy so the backend is only reachable through it |
| `SMEGSHOTS_RESTIC` | `restic` | restic binary of the admin's backup (0.17 or newer) |
| `SMEGSHOTS_PG_DUMP` | `pg_dump` | pg_dump for the database dump inside each backup; must not be older than the database server |
| `SMEGSHOTS_SSH_KEYGEN` | `ssh-keygen` | Creates the server's SSH key for SFTP backup destinations |
| `SMEGSHOTS_MAP_STYLE_URL` | `https://tiles.openfreemap.org/styles/dark` | MapLibre style of the map background. The web and Android apps load the style and its map tiles from that address themselves, so its provider sees their IP addresses and the areas they view, but never photos or coordinates. Any style URL MapLibre accepts works, e.g. the other OpenFreeMap styles (`liberty`, `bright`, `positron`, `fiord`) or a self-hosted tile server |

## Build and test

```bash
# /tmp is mounted noexec on some systems; Maven's jansi needs an executable temp dir
export MAVEN_OPTS="-Djansi.tmpdir=$HOME/.cache/jansi-tmp"
mvn verify
```

Integration tests start an embedded PostgreSQL (no Docker needed). Binaries are
unpacked below `~/.cache/smegshots-embedded-pg`.

## Run

```bash
mvn spring-boot:run
# or
java -jar target/smegshots-backend-0.1.0-SNAPSHOT.jar
```

The jar also serves the web app when `../frontend/dist` exists at package time
(`npm run build` in `frontend`, then `mvn package` here). Client-side routes fall
back to `index.html`; everything under `/api` stays token protected.

For Docker on the home server use the `Dockerfile` and `compose.yaml` in the
repository root, which build the web app and the backend into one image.
