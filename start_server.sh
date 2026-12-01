#!/usr/bin/env bash
# Background startup. Writes server.pid and logs under logs/.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

JAR="${ROOT}/target/file-upload-server-1.0.0.jar"
PID_FILE="${ROOT}/server.pid"
LOG_DIR="${ROOT}/logs"
OUT_LOG="${LOG_DIR}/server.log"

if [[ ! -f "${JAR}" ]]; then
  echo "Jar not found at ${JAR}" >&2
  echo "Run ./setup.sh first." >&2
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

if [[ -f "${PID_FILE}" ]]; then
  existing_pid="$(cat "${PID_FILE}" 2>/dev/null || true)"
  if [[ -n "${existing_pid}" ]] && kill -0 "${existing_pid}" 2>/dev/null; then
    echo "Server already running (pid ${existing_pid}). Stop it with ./stop_server.sh first." >&2
    exit 1
  fi
  rm -f "${PID_FILE}"
fi

mkdir -p "${LOG_DIR}" storage/files storage/temp data

nohup java --enable-native-access=ALL-UNNAMED -jar "${JAR}" \
  --server.address="${HOST}" --server.port="${PORT}" \
  >> "${OUT_LOG}" 2>&1 &
echo $! > "${PID_FILE}"

sleep 0.4
if ! kill -0 "$(cat "${PID_FILE}")" 2>/dev/null; then
  echo "Failed to start server. Check ${OUT_LOG}." >&2
  rm -f "${PID_FILE}"
  exit 1
fi

echo "Server started (pid $(cat "${PID_FILE}")) on ${HOST}:${PORT}"
echo "Log: ${OUT_LOG}"
