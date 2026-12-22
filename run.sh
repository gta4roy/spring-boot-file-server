#!/usr/bin/env bash
# Foreground server (java -jar). Used by Docker/Kubernetes as PID 1.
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

if [[ -z "${JAR}" || ! -f "${JAR}" ]]; then
  echo "Jar not found. Run ./setup.sh first." >&2
  exit 1
fi

# docker -e / entrypoint must win over an empty JMX_HOSTNAME= in config/.env.
_JMX_HOSTNAME_PRESET="${JMX_HOSTNAME:-}"

if [[ -f config/.env ]]; then
  set -a
  # shellcheck disable=SC1091
  source config/.env
  set +a
fi

if [[ -z "${JMX_HOSTNAME:-}" ]]; then
  JMX_HOSTNAME="${_JMX_HOSTNAME_PRESET:-${POD_IP:-127.0.0.1}}"
fi
unset _JMX_HOSTNAME_PRESET

HOST="${APP_HOST:-0.0.0.0}"
PORT="${APP_PORT:-8080}"
JMX_ARGS="$(jmx_java_opts)"
GC_ARGS="$(gc_java_opts)"

# shellcheck disable=SC2086
exec java --enable-native-access=ALL-UNNAMED ${JAVA_OPTS:-} ${GC_ARGS} ${JMX_ARGS} \
  -jar "${JAR}" \
  --server.address="${HOST}" --server.port="${PORT}"
