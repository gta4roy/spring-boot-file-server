#!/usr/bin/env bash
# Foreground development server (java -jar).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

JAR="${ROOT}/target/file-upload-server-1.0.0.jar"
if [[ ! -f "${JAR}" ]]; then
  echo "Jar not found. Run ./setup.sh first." >&2
  exit 1
fi

if [[ -f config/.env ]]; then
  set -a
  # shellcheck disable=SC1091
  source config/.env
  set +a
fi

HOST="${APP_HOST:-0.0.0.0}"
PORT="${APP_PORT:-8080}"

exec java --enable-native-access=ALL-UNNAMED -jar "${JAR}" \
  --server.address="${HOST}" --server.port="${PORT}"
