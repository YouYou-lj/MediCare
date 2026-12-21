#!/usr/bin/env bash
# MediCare one-command local start: prepare .env and the Flyway MySQL driver,
# then build and start the full stack with Docker Compose.
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
cd "$ROOT"

if ! command -v docker >/dev/null 2>&1; then
  echo "Docker is not installed or not on PATH." >&2
  exit 1
fi
if ! docker compose version >/dev/null 2>&1; then
  echo "Docker Compose v2 is required (docker compose)." >&2
  exit 1
fi

gen_secret() {
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex 16
  else
    od -An -N16 -tx1 /dev/urandom | tr -d ' \n'
  fi
}

if [ ! -f .env ]; then
  cp .env.example .env
  chmod 600 .env
  echo "Created .env from .env.example."
fi

for key in MYSQL_ROOT_PASSWORD MYSQL_APP_PASSWORD MYSQL_MIGRATE_PASSWORD; do
  if ! grep -qE "^${key}=.+" .env; then
    printf '%s=%s\n' "$key" "$(gen_secret)" >> .env
    echo "Generated $key in .env."
  fi
done

DRIVER_VERSION="8.3.0"
DRIVER_SHA="94e7fa815370cdcefed915db7f53f88445fac110f8c3818392b992ec9ee6d295"
DRIVER_DIR="$ROOT/.data/drivers"
DRIVER_JAR="$DRIVER_DIR/mysql-connector-j-${DRIVER_VERSION}.jar"

sha256_of() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | awk '{print $1}'
  else
    sha256sum "$1" | awk '{print $1}'
  fi
}

if [ ! -f "$DRIVER_JAR" ] || [ "$(sha256_of "$DRIVER_JAR")" != "$DRIVER_SHA" ]; then
  mkdir -p "$DRIVER_DIR"
  TMP_JAR="$DRIVER_JAR.tmp"
  echo "Downloading MySQL JDBC driver ${DRIVER_VERSION} for the Flyway migration..."
  if ! curl -fL --retry 3 --connect-timeout 15 \
      "https://maven.aliyun.com/repository/public/com/mysql/mysql-connector-j/${DRIVER_VERSION}/mysql-connector-j-${DRIVER_VERSION}.jar" \
      -o "$TMP_JAR"; then
    curl -fL --retry 3 --connect-timeout 15 \
      "https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/${DRIVER_VERSION}/mysql-connector-j-${DRIVER_VERSION}.jar" \
      -o "$TMP_JAR"
  fi
  if [ "$(sha256_of "$TMP_JAR")" != "$DRIVER_SHA" ]; then
    rm -f "$TMP_JAR"
    echo "JDBC driver checksum mismatch." >&2
    exit 1
  fi
  mv "$TMP_JAR" "$DRIVER_JAR"
fi

docker compose --profile app up -d --build

echo
echo "MediCare is starting. Open http://127.0.0.1:${MEDICARE_GATEWAY_PORT:-18000}"
echo "Initial account: admin / MediCare@Dev2026"
echo "Check status: docker compose --profile app ps"
