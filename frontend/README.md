# smegshots web frontend

Web app for the smegshots backend: timeline, viewer, albums, map, trash, hidden area, profile, info and admin pages, plus photo and video uploads from the browser. Built with React 19, TypeScript, Vite, react-router and TanStack Query. No editing.

## Uploads

"Upload" in the top bar opens a dialog with a file picker (images and videos, multiple) and a drop zone; dropping files anywhere on the timeline or an album page starts uploads too, with a full-screen hint while dragging. Each file is hashed with SHA-256 in the browser in 8 MiB slices, in plain JavaScript so it also works over plain HTTP where browsers withhold Web Crypto, and sent as `POST /api/v1/assets` with `metadata` (checksum, file name, MIME type, browser time zone; no capture time, so the server reads EXIF) and `file` parts. Up to three uploads run at once; rows show hashing, upload percent, "Stored", "Already present" (identical content existed), "Deleted earlier on the server, skipped" (a tombstone, never retried) or "Failed" with the API message, and each active row has a cancel button. The dialog can be closed while uploads continue: the top bar shows a small progress badge that reopens it. Files started from an album page are added to that album once the queue drains, lists refresh as items complete, and a toast summarises "N uploaded, M already present, K failed". Files that are neither `image/*` nor `video/*` (unknown types count as `application/octet-stream`) are rejected before sending.

## Albums

The "Albums" page (`/albums`) lists the user's albums as cards with cover thumbnail, name and item count; "New album" asks for a name and an optional description. An album page (`/albums/:id`) shows the same day-grouped grid as the timeline, lets you edit name and description, delete the album (the photos stay) and, with a selection, remove items from the album, add them to another album or move them to the trash. Tiles open the viewer within the album (`/albums/:id/photos/:assetId`) so prev/next stay inside it; there the viewer offers "Set as album cover" and "Remove from album". "Add to album" in the viewer and in the timeline and album selection bars opens a dialog with one checkbox per album (in the viewer it reflects the current membership, so unchecking removes) and an inline "Create new album" field; opened from an album page it leaves that album out and the photos stay in it. The viewer's info panel lists the albums of the photo (`GET /api/v1/assets/{id}/albums`; hidden albums only while "Show hidden" is on) as links, each with a "Remove" button that takes the photo out of that album at once; removed from the album being paged through, the viewer moves on to the next photo. Partners' photos show no albums.

## Hidden content

"Hide" is a single click without confirmation: it sits in the viewer toolbar and in the timeline and album selection bars, and album pages offer "Hide album". Hidden items leave the lists at once and the toast offers "Undo". After hiding a selection, the first photo after the last hidden one (or, at the end of the list, the nearest one before it) is scrolled into view if needed and flashes briefly, with "Show hidden" on or off. The "Show hidden" toggle in the top bar is a pure client-side view filter: while on, every list request passes `includeHidden=true`, hidden items carry a small eye-off badge, "Hide" and "Unhide" flip the badge. The "Add to album" picker is the one place that does not depend on the toggle: it always lists the hidden albums too, marked with the eye-off badge, and can create one hidden, without asking for the PIN. Photos added to a hidden album become hidden; with "Show hidden" off they leave the grid at once and the viewer moves on to the next photo. While the toggle is off the picker takes only the hidden albums from `GET /albums?includeHidden=true` (visible albums keep their counts without hidden members) and drops them from memory when it closes. The toggle is stored per user in `localStorage` and only changes when the user clicks it (in any tab) or logs out. An optional PIN, set, changed or removed in the profile dialog, is local to the browser (scrypt verifier in `localStorage`, never sent to the server): with a PIN, turning the toggle on asks for it (5 wrong PINs lock entry for 30 s, doubling up to 30 min); turning it off never asks. Logging out removes that user's PIN, lockout and toggle state ("Forgot PIN?").

## Ratings

Every photo and video can carry 0 to 5 stars (`POST /api/v1/assets/rating`); a photo that already has a rating in its metadata starts with it (see "Embedded rating" in `docs/API.md`). The viewer toolbar has five stars: clicking one sets that rating, clicking the current one clears it; the keys `1` to `5` set the rating and `0` clears it (ignored while a text field has focus). The change shows at once in every loaded list and is rolled back with an error toast if the request fails; the info panel lists the rating too. Rated tiles carry a small star badge. With a selection, the timeline, album and hidden pages offer a "Rate" menu (★ to ★★★★★, Clear) for all selected items.

The timeline (also with "Show hidden" on), album pages and the hidden page have a rating filter: All, 1★+ (at least one star) to 4★+, 5★ or Unrated, sent as the `rating` query parameter and remembered per page in the browser tab (`sessionStorage`). The viewer opened from a filtered list steps through that filtered list. Items rated out of the active filter stay where they are until the list is refetched, which happens when you leave the viewer, so nothing vanishes under the cursor. An empty filtered list names the filter and offers "Show all".

## Origin filter

Users with read-only libraries get an "Origin" select in the timeline header: "All origins", "Default" (the read-write store, i.e. uploads) or one library by name, from `GET /api/v1/me/libraries`. The choice is sent as `origin=default` or `origin=<library id>` to `GET /api/v1/assets` and `/assets/days`, combines with the rating and photos/videos filters and "Show hidden", and is remembered per browser tab (`sessionStorage`) like them. The viewer opened from the timeline steps through the same filtered list. Without libraries the select is absent and no filter applies; a stored library that no longer exists falls back to "All origins". Album and partner pages have no origin filter.

## Jump to month

"Jump to month" in the timeline header (and on a partner's page) opens a dialog listing every month with photos, newest first and grouped by year, each with its item count under the active filters (summed from `GET /api/v1/assets/days`); the month in view is marked and scrolled into the list. A click lands on the newest photo of that month by jumping to its last day, and "Newest" on top returns to the newest photos. "Pick exact day…" unfolds a date field, year and month selects and the days with photos of the chosen month as one-click buttons with counts; a day without photos lands on the closest earlier one. The jumped view lives at `/?day=YYYY-MM-DD` with its own query cache (`GET /api/v1/assets?day=…`), so the top-of-timeline cache stays untouched: it scrolls the target day header right below the top bar, loads older items at the bottom as usual and newer ones (`newerThan=<prevCursor>`) when you scroll near the top, keeping the view in place while they are prepended. Changing a filter or "Show hidden" re-runs the jump with the same day. The viewer opened from a jumped view steps through its loaded pages (fetching newer ones at the start), and closing it restores the position in that list. The floating "Back to newest" button returns to the normal feed at the top.

## Map

"Map" in the top bar (`/map`) shows where photos and videos were taken. It holds what the timeline holds, your items and those of partners shown in your timeline, as far as they have coordinates, and includes hidden items while "Show hidden" is on. The timeline's rating, kind and origin filters do not apply.

- **Markers.** Nearby items share one marker: the thumbnail of the newest one and, for several, their count. The grouping is done by the server per view (`GET /api/v1/assets/map`) on a grid whose cells are about 72 px wide at the current zoom level; zooming in splits a marker up.
- **A marker with several items** opens the panel "Taken here" (beside the map, below it on narrow screens) with those items, newest first (`GET /api/v1/assets/map/items` with the marker's bounds). A tile opens the viewer at `/map/photos/:id?area=west,south,east,north`, where previous and next stay within that place. The panel has no selection; rate, hide, add to an album or trash an item in the viewer.
- **A marker with one item** opens the viewer directly.
- **The address** holds the view (`lat`, `lng`, `z`) and the open place (`place`), so closing the viewer, reloading and sharing a link return to the same map. Opened without a view, the map shows everything that has a location.
- **From the viewer**, the coordinates in the info panel link to the map around that item; "OpenStreetMap" next to them opens the place on openstreetmap.org.

The map is drawn with [MapLibre GL JS](https://maplibre.org) and needs WebGL. Its code (about 1.1 MB, 300 kB compressed, plus a worker of 0.55 MB) is loaded when the map is first opened.

### Where the map background comes from

Streets, borders and place names are vector maps from [OpenFreeMap](https://openfreemap.org) (OpenStreetMap data), which the browser fetches directly from `tiles.openfreemap.org`. The server can name another MapLibre style with `SMEGSHOTS_MAP_STYLE_URL` (`GET /api/v1/config`).

What the map provider learns from this: your IP address, which part of the world you look at, and the web address of your smegshots server (browsers send it in the `Origin` header of these requests, and a page cannot switch that off). The `Referer` header is withheld. Photos, thumbnails and their coordinates are never sent to the provider: markers are drawn by the browser from data of your own server.

## Remembered position

The timeline remembers per user (in `localStorage`, so across reloads and browser restarts) where you last were: the photo the viewer showed last, or the topmost visible tile while scrolling (hidden items are never recorded). The first visit of the timeline after a page load reopens it there: it loads the list at that photo's day (`/?day=…`, replacing the history entry) and puts its tile right below the top bar, flashing it when it came from the viewer; if the photo is gone or filtered out the day header stays, and if nothing is left at that day the timeline starts at the newest photos. This happens once per page load; a link to another day wins. Scrolling to the top of the plain timeline, "Back to newest", "Newest" and logging out forget the position. A viewer reloaded or deep-linked on a photo outside the newest page loads the list around that photo's day, so prev/next work, and closing it lands on the timeline at that photo.

## Users (admin)

The admin page (`/admin`, admins only) lists all users and creates new ones (username, display name, password of at least 8 characters, admin flag). "Edit" on a row opens a dialog with username (1 to 64 characters of letters, digits, `.`, `_`, `-`), display name (1 to 128 characters) and the admin flag, saved with `PUT /api/v1/admin/users/{id}`; API errors such as a taken username or the last-admin rule are shown verbatim. Your own admin flag is locked. Editing yourself refreshes the name in the top bar. The dialog's "Reset password" section takes the new password twice (at least 8 characters) and, after a confirmation, calls `PUT /api/v1/admin/users/{id}/password`, which signs the user out on all devices; resetting your own password signs you out here too and opens the login page.

## External libraries

Admins register read-only server directories ("libraries") for a user on the admin page: pick the owner, a name and an absolute path readable by the server process. The table shows file count, last scan and status, plus the error and duplicate counts of the latest scan (e.g. "3 errors · 12 duplicates"). "View log" opens the scan log from `GET /api/v1/admin/libraries/{id}/issues` with kind badge, path, message and time, a filter (All / Errors / Duplicates) and "Copy as text", which copies the shown entries as tab-separated lines (time, kind, path, message; with a fallback where the browser withholds the Clipboard API over plain HTTP); the log refetches when a rescan starts and finishes. "Rescan" queues a scan (the page polls every 5 s while one runs) and "Remove" drops the index and thumbnails but never touches files on disk. Assets from a library carry a small folder badge in the grid and a "Read-only library" label in the viewer; they can be moved to the trash like other items, and the confirmation says that they stay there until restored, as their files cannot be deleted from here. On the trash page such items carry a warning sign (exclamation mark) with that explanation; they can be restored, while "Delete permanently" skips them (and is disabled when only such items are selected) and "Empty trash" leaves them. They also never expire after the 30 days. Removing the file from the library directory on the server is what finally removes one: the next scan drops it from the trash.

## Backup (admin)

The admin page has a "Backup" section for the server's restic backup (`/api/v1/admin/backup…`, setup and restore in [../docs/BACKUP.md](../docs/BACKUP.md)). It shows restic's version on the server (or a warning that restic cannot be run), the outcome of the last backup and check, the next scheduled run and the size in the storage, and while a run is active its phase, a progress bar with bytes, files and time left, and "Cancel". "Back up now", "Check now" and "Test connection" act on the saved settings and are disabled while the form has unsaved edits. The form covers the destination (SFTP such as a Hetzner Storage Box, S3-compatible, Backblaze B2, restic REST server, a directory on the server, or any restic repository string), the encryption password with "Generate a password" (32 characters from the browser's secure random source) and "Show"/"Hide", what to include (database, thumbnails and previews, read-only libraries, exclude patterns), the schedule (time of day and weekdays), the keep rules with prune, the weekly integrity check and, under "Advanced", an upload limit, compression, extra environment variables and restic options. For SFTP it shows the server's public SSH key with a copy button and the command that installs it on a Storage Box. Secrets are never sent back by the server: their fields are empty with a "stored" placeholder, and leaving them empty keeps the stored value. Below the form the repository's snapshots are listed (time, size, data added, id) with "Refresh". The section polls every 2 s during a run, otherwise every 30 s.

## Jobs (admin)

The admin page ends with a "Jobs" section fed by `GET /api/v1/admin/jobs`: the server's background work (library scans, capture-date re-reads, the startup backfills and the hourly purges) as a table with status (Running, Scheduled, Completed, Failed), a progress bar with counts for running jobs, when it started, is due or finished and how long it took, and the result line or error. A filter with counts narrows the table to one status. The server lists at most 100 entries and keeps them in memory, so the history starts empty after a server restart. The section polls every 2 s while something runs or waits for its worker, otherwise every 15 s, and refreshes right after "Rescan", "Re-read dates" or adding a library.

## User menu, profile and info page

The username in the top bar opens a menu with "Profile", "Hidden", "Info" and "Log out". "Profile" opens a dialog (also available as a page at `/account`) with username, display name, a password change form and the "Hidden area PIN" section: set a PIN (entered twice), change it (current plus new twice) or remove it (current PIN, confirmed). PINs are 4 to 12 digits; API errors are shown verbatim. The info page (`/info`) shows the origin the app talks to, the backend health from `GET /actuator/health` (polled every 30 s), the signed-in user and role, library figures from `GET /api/v1/me/stats` (photos, videos, trash, hidden, used space for uploads and read-only libraries, server disk free of total) and a table of the user's read-only libraries.

## Prerequisites

Node 22+ and npm. Dependencies install locally only:

    npm install

## Development

Start the backend (default `http://localhost:8080`), then:

    npm run dev

The Vite dev server proxies `/api` and `/actuator` to the backend, so the HttpOnly session cookie set on login is first-party and works for `<img>` and `<video>` tags. Point the proxy elsewhere with the `VITE_API_PROXY` environment variable (also read from `.env` / `.env.local`):

    VITE_API_PROXY=http://nas.local:8080 npm run dev

## Checks

    npm run lint        # eslint
    npm run typecheck   # tsc --noEmit
    npm run test        # vitest
    npm run build       # production bundle in dist/

## Production

`npm run build` writes static files to `dist/`. Serve them from the same origin as the backend (for example behind a reverse proxy that routes `/api` and `/actuator/health` to the Spring Boot app and everything else to `dist/index.html`). All API calls use relative `/api/v1/...` URLs, so no build-time backend URL is needed.
