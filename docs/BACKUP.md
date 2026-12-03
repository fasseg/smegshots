# Backup with restic

The admin page has a "Backup" section that backs the whole server up with
[restic](https://restic.net): encrypted on the server, deduplicated, to a storage of your choice.
Restoring is done with restic on the command line (see "Restore").

## What a snapshot holds

| Content | Where | Included |
|---|---|---|
| Originals and saved edits of all users | `<storage root>/originals`, `<storage root>/edits` | always |
| Database (users, albums, ratings, hidden and trash state, libraries, the backup settings) | dumped to `<storage root>/backup/database/smegshots.dump` right before each upload | option, on by default |
| Thumbnails and previews | `<storage root>/derivatives` | option, on by default |
| Read-only libraries | their own directories | option per library, off by default |

Never included: half-finished uploads (`tmp`), restic's cache (`backup/cache`) and the server's SSH
key (`backup/ssh`).

The dump is in pg_dump's custom format without compression, so restic can deduplicate and compress it
from run to run. It is taken before the files are read: a photo uploaded while a backup runs may be in
the snapshot without its database row and is complete in the next one.

## Server prerequisites

| Program | Needed for | Arch Linux | Docker image |
|---|---|---|---|
| `restic` 0.17 or newer | everything | `pacman -S restic` | included |
| `ssh`, `ssh-keygen` | SFTP destinations | `pacman -S openssh` | included |
| `pg_dump`, not older than the database server | the database dump | `pacman -S postgresql` | included (version 18) |

The admin page says when restic cannot be run. Paths can be set with `SMEGSHOTS_RESTIC`,
`SMEGSHOTS_PG_DUMP` and `SMEGSHOTS_SSH_KEYGEN`.

With the systemd unit from `deploy/`, a "Directory on the server" destination must be made writable for
the service, e.g. `ReadWritePaths=/mnt/backup` in a drop-in. Remote destinations need nothing extra.

## Setting it up

### Hetzner Storage Box (SFTP)

1. Order a Storage Box that fits (a BX11 holds 1 TB, a BX21 5 TB) and enable **SSH support** in its
   settings.
2. Admin page, Backup: kind of storage "SFTP", host `uXXXXXX.your-storagebox.de`, port `23`, user
   `uXXXXXX`, path e.g. `smegshots` (relative to the box's home directory).
3. The form shows the server's public SSH key and the command that installs it. Run it on any computer;
   it asks for the box's password once:
   `echo 'ssh-ed25519 AAAA… smegshots-backup' | ssh -p23 uXXXXXX@uXXXXXX.your-storagebox.de install-ssh-key`
4. Choose an encryption password ("Generate a password" makes a strong one) and **store a copy outside
   the server**.
5. Save, then "Test connection". "Connected. There is no repository yet" is the expected answer.
6. "Back up now". The first run creates the repository and uploads everything; later runs upload only
   what changed.

The server logs in with its own key (`<storage root>/backup/ssh/id_ed25519`, created on first use) and
never with a password. The box's host key is trusted on the first connection and pinned in
`backup/ssh/known_hosts`; if it ever changes, backups fail until that file is removed.

### S3-compatible storage

Endpoint without the bucket, bucket, optional path, access key and secret key. Examples of endpoints:

| Provider | Endpoint | Notes |
|---|---|---|
| Hetzner Object Storage | `fsn1.your-objectstorage.com` (or `nbg1`, `hel1`) | |
| Backblaze B2 | `s3.<region>.backblazeb2.com`, e.g. `s3.eu-central-003.backblazeb2.com` | use an application key; set the bucket's lifecycle to "keep only the last version" |
| IDrive e2 | the endpoint of your region from the e2 console | |
| OVHcloud | `s3.<region>.io.cloud.ovh.net` | a storage class other than Standard is chosen with the option `s3.storage-class=…` |
| Wasabi | `s3.<region>.wasabisys.com` | deleted data is billed for 90 days; prune less often |

Avoid archive tiers (Glacier and similar): restic needs to read its data at any time.

### Other destinations

- **Backblaze B2 (native API)**: bucket, key id, application key. restic recommends the S3 way above.
- **restic REST server**: URL of the repository, optional user and password.
- **Directory on the server**: an absolute path, e.g. a mounted USB disk or NAS share.
- **Other**: any repository string restic accepts (`rclone:remote:path`, `azure:container:/`,
  `gs:bucket:/`, …). Credentials go into "Environment variables" under Advanced, e.g.
  `AZURE_ACCOUNT_NAME=…` and `AZURE_ACCOUNT_KEY=…`; `rclone` needs to be installed and configured for
  the server's user.

"restic options" under Advanced are passed as `-o key=value`, e.g. `s3.bucket-lookup=path`.

## Encryption and secrets

restic encrypts and authenticates everything on the server before upload (AES-256 with Poly1305),
file names and directory structure included. The storage provider only holds ciphertext. A repository cannot be used
without a password.

- Without the encryption password a backup cannot be restored. The server never shows it again after
  saving. Entering a new password in the form does not re-key an existing repository; use
  `restic key passwd` for that and then save the new password here.
- The password, the storage keys and the extra environment variables are stored in the server's
  database (table `backup_settings`) in plain text, readable by whoever can read the database. They are
  handed to restic through its environment, never on the command line, and no API returns them.
- The settings are as powerful as a shell: restic options and environment variables can make restic
  start other programs (for example `sftp.command`), which then run as the server's user. Only people
  you would give that access should be admins.

## Schedule, keep rules, checks

- **Schedule**: a time of day in the server's time zone, on every day or on chosen weekdays. A run the
  server was switched off for is made up five minutes after the next start. Only one backup or check
  runs at a time; a scheduled run that finds one still running is skipped.
- **Keep**: after each backup `restic forget` keeps the last N snapshots and one per day, week, month and
  year for the given counts; everything else is removed. With "prune" on, the data only those snapshots
  used is deleted from the storage right away. All fields empty keeps every snapshot.
- **Integrity check**: `restic check` after the scheduled backup of one weekday, optionally downloading
  and verifying a random share of the stored data. "Check now" runs it at once.
- **Cancel** stops a running backup. What was uploaded stays, and the next run continues from there.
- Files that cannot be read do not stop a backup: the snapshot is made and the result names the problem.

Runs appear in the "Jobs" list. The last result, the next run and the size in the storage are kept in
the database, so they survive a restart.

## Restore

On any machine with restic. The examples use a Storage Box; take the repository string for other
destinations from restic's documentation.

```bash
export RESTIC_REPOSITORY='sftp://uXXXXXX@uXXXXXX.your-storagebox.de:23/smegshots'
export RESTIC_PASSWORD='the encryption password'
restic snapshots                      # asks for the box's password unless your own SSH key is installed
```

The server's SSH key is not part of the backup. Log in with the box's password or install a key of your
own first.

**Single files:**

```bash
restic restore latest --target /tmp/restore --include '/var/lib/smegshots/data/originals/<user id>/2026/05'
# or browse every snapshot as a directory tree:
restic mount /mnt/restic
```

**The whole server**, onto a fresh installation that is stopped (`systemctl stop smegshots`):

```bash
# 1. Files, back to their original paths
restic restore latest --target /
chown -R smegshots:smegshots /var/lib/smegshots/data

# 2. Database, into an empty one (a fresh installation that was started once already made tables)
sudo -u postgres dropdb --if-exists smegshots
sudo -u postgres createdb -O smegshots smegshots
pg_restore --no-owner --role=smegshots -U smegshots -h localhost -d smegshots \
    /var/lib/smegshots/data/backup/database/smegshots.dump

# 3. Only if thumbnails and previews were left out: have them generated again after the start
psql -U smegshots -h localhost -d smegshots -c 'update assets set has_thumbnail = false'

systemctl start smegshots
```

Step 3 makes the "Generate missing thumbnails" job, which runs a minute after every start, rebuild all
of them; with many photos that takes hours. Read-only libraries that were not in the backup must be back
at their old paths.

The restored database contains the backup settings, so backups continue to the same repository. For
SFTP the new installation creates a new SSH key: install its public key at the destination again.

Try a restore to a scratch directory once after setting the backup up, and from time to time after.
