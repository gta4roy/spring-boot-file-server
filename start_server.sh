#!/usr/bin/env bash
# Background startup. Writes server.pid and logs under logs/.
# Enables JMX by default so jconsole / jvisualvm can attach (in-pod or remote).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

# shellcheck disable=SC1091
source "${ROOT}/scripts/jmx_opts.sh"
# shellcheck disable=SC1091
source "${ROOT}/scripts/gc_opts.sh"

JAR="${ROOT}/target/file-upload-server-1.0.0.jar"
if [[ ! -f "${JAR}" ]]; then
  JAR=""
  for candidate in "${ROOT}/lib"/file-upload-server-*.jar; do
    if [[ -f "${candidate}" ]]; then
      JAR="${candidate}"
      break
    fi
  done
fi
PID_FILE="${ROOT}/server.pid"
LOG_DIR="${ROOT}/logs"
OUT_LOG="${LOG_DIR}/server.log"

if [[ -z "${JAR}" || ! -f "${JAR}" ]]; then
  echo "Jar not found under target/ or lib/." >&2
  echo "Run ./setup.sh (local) or extract the deploy bundle first." >&2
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
JMX_PORT="${JMX_PORT:-9010}"

# JMX: same listen port and RMI stub port so kubectl port-forward and in-pod
# jconsole/jvisualvm only need one port. Override via JMX_* env vars.
JMX_ARGS="$(jmx_java_opts)"
GC_ARGS="$(gc_java_opts)"

if [[ -f "${PID_FILE}" ]]; then
  existing_pid="$(cat "${PID_FILE}" 2>/dev/null || true)"
  if [[ -n "${existing_pid}" ]] && kill -0 "${existing_pid}" 2>/dev/null; then
    echo "Server already running (pid ${existing_pid}). Stop it with ./stop_server.sh first." >&2
    exit 1
  fi
  rm -f "${PID_FILE}"
fi

mkdir -p "${LOG_DIR}" storage/files storage/temp data

# Extra JVM flags from JAVA_OPTS, then GC logging, then JMX, then the application.
# --enable-native-access is required for sqlite-jdbc on JDK 16+.
# shellcheck disable=SC2086
nohup java --enable-native-access=ALL-UNNAMED ${JAVA_OPTS:-} ${GC_ARGS} ${JMX_ARGS} \
  -jar "${JAR}" \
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
if [[ -n "${JMX_ARGS}" ]]; then
  echo "JMX enabled on ${JMX_PORT} (hostname ${JMX_HOSTNAME:-${POD_IP:-${HOSTNAME:-127.0.0.1}}})"
  echo "  in-pod:     jconsole localhost:${JMX_PORT}"
  echo "  in-pod:     jvisualvm --openjmx localhost:${JMX_PORT}"
  echo "  port-forward: kubectl port-forward <pod> ${JMX_PORT}:${JMX_PORT}"
fi
if [[ -n "${GC_ARGS}" ]]; then
  echo "GC log: ${GC_LOG_FILE:-${ROOT}/logs/gc.log}"
fi
echo "Log: ${OUT_LOG}"
