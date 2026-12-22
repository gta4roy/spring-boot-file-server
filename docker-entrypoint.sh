#!/usr/bin/env bash
# Container entrypoint: prepare config/dirs, then run the JAR in the foreground.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

mkdir -p config storage/files storage/temp data logs

if [[ ! -f config/.env ]]; then
  if [[ -f config/.env.example ]]; then
    cp config/.env.example config/.env
  fi
fi

if [[ -f config/.env ]] && grep -q 'replace-with-64-hex-characters' config/.env 2>/dev/null; then
  if [[ -n "${ENCRYPTION_KEY:-}" && "${ENCRYPTION_KEY}" != "replace-with-64-hex-characters" ]]; then
    tmp="$(mktemp)"
    sed "s/replace-with-64-hex-characters/${ENCRYPTION_KEY}/" config/.env > "${tmp}"
    mv "${tmp}" config/.env
  else
    key="$(od -An -tx1 -N32 /dev/urandom | tr -d ' \n')"
    tmp="$(mktemp)"
    sed "s/replace-with-64-hex-characters/${key}/" config/.env > "${tmp}"
    mv "${tmp}" config/.env
    echo "Generated ENCRYPTION_KEY in config/.env for this container."
  fi
fi

export JMX_ENABLED="${JMX_ENABLED:-true}"
export JMX_PORT="${JMX_PORT:-9010}"
export JMX_RMI_PORT="${JMX_RMI_PORT:-${JMX_PORT}}"

# RMI stubs must advertise the address VisualVM uses to reach this container.
# Never default to the container hostname — clients outside the pod cannot resolve it.
# Prefer docker/k8s -e JMX_HOSTNAME, then POD_IP, then 127.0.0.1 (same-host port-forward).
if [[ -z "${JMX_HOSTNAME:-}" ]]; then
  if [[ -n "${POD_IP:-}" ]]; then
    export JMX_HOSTNAME="${POD_IP}"
  else
    export JMX_HOSTNAME="127.0.0.1"
    echo "JMX_HOSTNAME unset; using 127.0.0.1 (same-host VisualVM / port-forward)."
    echo "From another machine set -e JMX_HOSTNAME=<reachable-host-ip>"
  fi
fi

export GC_LOG_ENABLED="${GC_LOG_ENABLED:-true}"
export GC_LOG_FILE="${GC_LOG_FILE:-${ROOT}/logs/gc.log}"

echo "HTTP :${APP_PORT:-8080}  JMX :${JMX_PORT}  java.rmi.server.hostname=${JMX_HOSTNAME}"
echo "GC log: ${GC_LOG_FILE} (GC_LOG_ENABLED=${GC_LOG_ENABLED})"

exec "${ROOT}/run.sh"
