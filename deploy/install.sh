#!/usr/bin/env bash
# One-time server setup. Run as root on the Arch host:
#   ssh host sudo bash -s < deploy/install.sh
# Idempotent: re-running keeps the existing env file. PostgreSQL is left to you:
# create the database and role, then put the values into /etc/smegshots/env.
# Re-run after changing SMEGSHOTS_STORAGE_ROOT so the systemd write allowance follows it.
set -euo pipefail

for pkg in jre-openjdk ffmpeg; do
    pacman -Qi "$pkg" >/dev/null 2>&1 || { echo "missing package: $pkg (pacman -S --needed jre-openjdk ffmpeg)"; exit 1; }
done
pacman -Qi perl-image-exiftool >/dev/null 2>&1 \
    || echo "note: perl-image-exiftool is not installed; CR3 and some other RAW formats will get no thumbnails"
pacman -Qi restic >/dev/null 2>&1 \
    || echo "note: restic is not installed; the admin's backup needs it (pacman -S --needed restic openssh)"
command -v pg_dump >/dev/null 2>&1 \
    || echo "note: pg_dump is not installed; backups cannot include the database (pacman -S --needed postgresql)"

id -u smegshots >/dev/null 2>&1 || useradd --system --home-dir /var/lib/smegshots --shell /usr/bin/nologin smegshots
install -d -o root -g root -m 755 /opt/smegshots
install -d -o root -g smegshots -m 750 /etc/smegshots
install -d -o smegshots -g smegshots -m 750 /var/lib/smegshots

if [ ! -f /etc/smegshots/env ]; then
    cat > /etc/smegshots/env <<'ENV'
# Fill in the database values, then: systemctl restart smegshots
SMEGSHOTS_DB_URL=jdbc:postgresql://localhost:5432/smegshots
SMEGSHOTS_DB_USER=smegshots
SMEGSHOTS_DB_PASSWORD=change-me
SMEGSHOTS_STORAGE_ROOT=/var/lib/smegshots/data
# Password of the "admin" user created on the first start with an empty database.
SMEGSHOTS_ADMIN_PASSWORD=change-me
SERVER_PORT=8080
# Behind nginx (TLS, client certificates): listen on this machine only, so nothing reaches the
# backend around the proxy. Leave it out to serve plain HTTP on the LAN directly.
#SERVER_ADDRESS=127.0.0.1
ENV
    chown root:smegshots /etc/smegshots/env
    chmod 640 /etc/smegshots/env
    echo "wrote /etc/smegshots/env with placeholders; edit it before starting the service"
fi

cat > /etc/systemd/system/smegshots.service <<'UNIT'
[Unit]
Description=smegshots photo backend and web app
After=network-online.target postgresql.service
Wants=network-online.target

[Service]
User=smegshots
Group=smegshots
EnvironmentFile=/etc/smegshots/env
StateDirectory=smegshots
WorkingDirectory=/var/lib/smegshots
ExecStart=/usr/bin/java -XX:MaxRAMPercentage=50 -jar /opt/smegshots/smegshots.jar
Restart=on-failure
RestartSec=5
TimeoutStopSec=30

NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ProtectHome=true
ProtectKernelTunables=true
ProtectControlGroups=true
RestrictSUIDSGID=true
# Add the storage root here when SMEGSHOTS_STORAGE_ROOT points outside /var/lib/smegshots.
ReadWritePaths=/var/lib/smegshots

[Install]
WantedBy=multi-user.target
UNIT
# ProtectSystem=strict makes everything read-only except ReadWritePaths; allow the configured storage root.
storage_root=$(sed -n 's/^SMEGSHOTS_STORAGE_ROOT=//p' /etc/smegshots/env)
if [ -n "$storage_root" ] && [ "${storage_root#/var/lib/smegshots}" = "$storage_root" ]; then
    install -d -o smegshots -g smegshots -m 750 "$storage_root"
    install -d -m 755 /etc/systemd/system/smegshots.service.d
    cat > /etc/systemd/system/smegshots.service.d/storage.conf <<DROPIN
[Unit]
RequiresMountsFor=${storage_root}

[Service]
ReadWritePaths=${storage_root}
DROPIN
    echo "storage root ${storage_root} made writable for the service"
fi

systemctl daemon-reload
systemctl enable smegshots >/dev/null
echo "setup complete: edit /etc/smegshots/env, then deploy a jar with deploy/deploy.sh user@host"
