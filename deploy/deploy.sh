#!/usr/bin/env bash
# Builds the web app and backend, ships the jar over SSH and restarts the service.
#   deploy/deploy.sh user@host            build, upload, restart, wait for health
#   deploy/deploy.sh user@host --no-build reuse the jar from the last build
# Run interactively, sudo on the host asks for your password once; for unattended runs install deploy/sudoers.example.
set -euo pipefail

HOST="${1:?usage: deploy.sh user@host [--no-build]}"
BUILD=true
[ "${2:-}" = "--no-build" ] && BUILD=false

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PORT="${SMEGSHOTS_PORT:-8080}"
REMOTE_TMP=/var/tmp/smegshots.jar.new

if $BUILD; then
    echo "==> building web app"
    (cd "$ROOT/frontend" && npm ci --silent && npm run -s build)
    echo "==> building backend (web app bundled)"
    (cd "$ROOT/backend" && MAVEN_OPTS="${MAVEN_OPTS:-} -Djansi.tmpdir=$HOME/.cache/jansi-tmp" mvn -B -q -DskipTests package)
fi

JAR=$(ls -t "$ROOT"/backend/target/smegshots-backend-*.jar | grep -v -- '-sources\|-javadoc' | head -1)
[ -f "$JAR" ] || { echo "no jar found in backend/target"; exit 1; }

echo "==> uploading $(basename "$JAR") to $HOST"
rsync -az --info=progress2 "$JAR" "$HOST:$REMOTE_TMP"

# Health is checked from this machine against the deploy host; override with SMEGSHOTS_HEALTH_URL.
HEALTH_URL="${SMEGSHOTS_HEALTH_URL:-http://${HOST#*@}:$PORT/actuator/health}"
# Client certificate for the check when nginx requires one (PEM certificate and key).
CURL_CERT=()
if [ -n "${SMEGSHOTS_CLIENT_CERT:-}" ]; then
    CURL_CERT=(--cert "$SMEGSHOTS_CLIENT_CERT" --key "${SMEGSHOTS_CLIENT_KEY:?SMEGSHOTS_CLIENT_KEY is required with SMEGSHOTS_CLIENT_CERT}")
fi

# SSH with a terminal, so sudo on the host can prompt for the password (passwordless sudoers rules also work).
TTY_OPT=()
[ -t 0 ] && TTY_OPT=(-t)

echo "==> installing and restarting"
ssh "${TTY_OPT[@]}" "$HOST" "set -e
sudo /usr/bin/install -o root -g root -m 644 $REMOTE_TMP /opt/smegshots/smegshots.jar
rm -f $REMOTE_TMP
sudo /usr/bin/systemctl restart smegshots"

WAIT_SECONDS="${SMEGSHOTS_HEALTH_WAIT:-30}"
echo "==> waiting for $HEALTH_URL (up to $WAIT_SECONDS s)"
START=$SECONDS
LAST=""
while (( SECONDS - START < WAIT_SECONDS )); do
    BODY="$(curl -s -m 3 "${CURL_CERT[@]}" -w '\n%{http_code} %{errormsg}' "$HEALTH_URL" 2>/dev/null || true)"
    if grep -q '"UP"' <<< "$BODY"; then
        echo
        echo "healthy after $(( SECONDS - START )) s"
        exit 0
    fi
    LAST="$(tail -n 1 <<< "$BODY")"
    printf .
    sleep 2
done
echo
echo "not healthy at $HEALTH_URL after $WAIT_SECONDS s; last attempt: HTTP ${LAST:-no response}"
echo "(000 = no connection, 400 = client certificate missing or rejected, 502 = nginx can't reach the backend)"
echo "last log lines from $HOST:"
ssh "${TTY_OPT[@]}" "$HOST" "sudo /usr/bin/journalctl -u smegshots -n 40 --no-pager"
exit 1
