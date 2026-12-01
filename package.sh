#!/usr/bin/env bash
# Build a deployable tarball that contains the Spring Boot fat JAR plus
# start/stop scripts. The build machine needs JDK 25 + Maven. The target host
# needs only a Java 25+ runtime (`java` on PATH).
#
# Usage:
#   ./package.sh
#   ./package.sh --output-dir ./dist --name file-upload-server
#
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

SCRIPT_NAME="$(basename "$0")"
OUTPUT_DIR="${ROOT}/dist"
PACKAGE_NAME="file-upload-server"
KEEP_STAGING=0
SKIP_TESTS=1

usage() {
  cat <<EOF
Usage: ./${SCRIPT_NAME} [options]

Build a self-contained deployment tarball. Maven compiles a runnable fat JAR
on this machine; the extracted bundle on the server only needs Java 25+.

Options:
  -o, --output-dir DIR   Where to write the .tar.gz (default: ./dist)
  -n, --name NAME        Package directory/base name (default: ${PACKAGE_NAME})
      --with-tests       Run Maven tests before packaging
      --keep-staging     Keep the staging directory after tarring
  -h, --help             Show this help

Output:
  dist/<name>-<version>-linux-<arch>-jre25.tar.gz

On the deployment host:
  tar -xzf <package>.tar.gz
  cd <package-dir>
  ./start_server.sh
  ./stop_server.sh
EOF
}

die() {
  echo "Error: $*" >&2
  exit 1
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    -h|--help|help) usage; exit 0 ;;
    -o|--output-dir) OUTPUT_DIR="${2:-}"; shift 2 ;;
    -n|--name) PACKAGE_NAME="${2:-}"; shift 2 ;;
    --with-tests) SKIP_TESTS=0; shift ;;
    --keep-staging) KEEP_STAGING=1; shift ;;
    *) die "unknown option: $1 (try --help)" ;;
  esac
done

command -v java >/dev/null 2>&1 || die "Java 25 JDK is required on the build machine"
command -v mvn >/dev/null 2>&1 || die "Maven is required on the build machine"
command -v tar >/dev/null 2>&1 || die "tar is required"

# Project version is the first <version> outside <parent>.
VERSION="$(awk '
  /<parent>/ {in_parent=1}
  /<\/parent>/ {in_parent=0; next}
  !in_parent && /<version>/ {
    gsub(/.*<version>|<\/version>.*/, "")
    print
    exit
  }
' "${ROOT}/pom.xml")"
VERSION="${VERSION:-1.0.0}"
ARCH="$(uname -m)"
BUNDLE_DIR_NAME="${PACKAGE_NAME}-${VERSION}-linux-${ARCH}-jre25"
STAGING_ROOT="${OUTPUT_DIR}/.staging-${BUNDLE_DIR_NAME}"
STAGING="${STAGING_ROOT}/${BUNDLE_DIR_NAME}"
TARBALL="${OUTPUT_DIR}/${BUNDLE_DIR_NAME}.tar.gz"
APP_JAR_NAME="${PACKAGE_NAME}-${VERSION}.jar"
SRC_JAR="${ROOT}/target/${APP_JAR_NAME}"

echo "==> Packaging ${BUNDLE_DIR_NAME}"
echo "    java:  $(java -version 2>&1 | head -n 1)"
echo "    mvn:   $(mvn -v 2>/dev/null | head -n 1)"
echo "    arch:  ${ARCH}"
echo "    out:   ${TARBALL}"

echo "==> Building fat JAR with Maven"
if [[ "${SKIP_TESTS}" -eq 1 ]]; then
  mvn -q -DskipTests package
else
  mvn -q test package
fi
[[ -f "${SRC_JAR}" ]] || die "Maven did not produce ${SRC_JAR}"

rm -rf "${STAGING_ROOT}"
mkdir -p \
  "${STAGING}/lib" \
  "${STAGING}/config" \
  "${STAGING}/data" \
  "${STAGING}/storage/files" \
  "${STAGING}/storage/temp" \
  "${STAGING}/logs" \
  "${OUTPUT_DIR}"

cp -a "${SRC_JAR}" "${STAGING}/lib/${APP_JAR_NAME}"
cp -a "${ROOT}/config/.env.example" "${STAGING}/config/.env.example"
cp -a "${ROOT}/config/.env.example" "${STAGING}/config/.env"
touch "${STAGING}/storage/files/.gitkeep" "${STAGING}/storage/temp/.gitkeep" "${STAGING}/data/.gitkeep"
if [[ -f "${ROOT}/openapi.yaml" ]]; then
  cp -a "${ROOT}/openapi.yaml" "${STAGING}/openapi.yaml"
fi

cat >"${STAGING}/VERSION" <<EOF
${VERSION}
EOF

cat >"${STAGING}/BUILD_INFO.txt" <<EOF
package_name=${PACKAGE_NAME}
version=${VERSION}
built_at=$(date -u +%Y-%m-%dT%H:%M:%SZ)
built_on_host=$(hostname)
build_os=$(uname -srm)
build_arch=${ARCH}
java_build=$(java -version 2>&1 | head -n 1)
jar=lib/${APP_JAR_NAME}
runtime_requirement=Java 25+ (JRE or JDK) on PATH
EOF

# Shared helpers embedded in every runtime script.
read -r -d '' RUNTIME_COMMON <<'COMMON' || true
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

APP_JAR=""
for candidate in "${ROOT}/lib"/file-upload-server-*.jar; do
  if [[ -f "${candidate}" ]]; then
    APP_JAR="${candidate}"
    break
  fi
done

die() { echo "Error: $*" >&2; exit 1; }

require_java() {
  command -v java >/dev/null 2>&1 || die \
    "Java 25+ runtime not found. Install a JRE/JDK 25 and ensure 'java' is on PATH."
  local ver
  ver="$(java -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -n 1)"
  if [[ -z "${ver}" ]]; then
    die "Could not parse 'java -version'. Install Java 25+."
  fi
  if [[ "${ver}" -lt 25 ]]; then
    die "Java 25 or newer is required (found major version ${ver})."
  fi
}

load_env() {
  if [[ -f "${ROOT}/config/.env" ]]; then
    set -a
    # shellcheck disable=SC1091
    source "${ROOT}/config/.env"
    set +a
  fi
}

ensure_env_file() {
  mkdir -p "${ROOT}/config"
  if [[ ! -f "${ROOT}/config/.env" ]]; then
    if [[ -f "${ROOT}/config/.env.example" ]]; then
      cp "${ROOT}/config/.env.example" "${ROOT}/config/.env"
      echo "Created config/.env from config/.env.example"
    else
      die "Missing config/.env and config/.env.example"
    fi
  fi
  if grep -q 'replace-with-64-hex-characters' "${ROOT}/config/.env" 2>/dev/null; then
    local key
    if command -v openssl >/dev/null 2>&1; then
      key="$(openssl rand -hex 32)"
    else
      key="$(od -An -tx1 -N32 /dev/urandom | tr -d ' \n')"
    fi
    local tmp
    tmp="$(mktemp)"
    sed "s/replace-with-64-hex-characters/${key}/" "${ROOT}/config/.env" > "${tmp}"
    mv "${tmp}" "${ROOT}/config/.env"
    echo "Generated ENCRYPTION_KEY in config/.env (keep this file private)."
  fi
}

ensure_runtime_dirs() {
  load_env
  mkdir -p \
    "${ROOT}/logs" \
    "${STORAGE_DIR:-${ROOT}/storage/files}" \
    "${TEMP_DIR:-${ROOT}/storage/temp}"
  local db="${METADATA_DB:-${ROOT}/data/files.db}"
  mkdir -p "$(dirname "${db}")"
}
COMMON

cat >"${STAGING}/start_server.sh" <<EOF
#!/usr/bin/env bash
# Background startup. Host requirement: Java 25+ runtime only.
set -euo pipefail

${RUNTIME_COMMON}

require_java
[[ -n "\${APP_JAR}" && -f "\${APP_JAR}" ]] || die "Runnable JAR not found under lib/"

PID_FILE="\${ROOT}/server.pid"
LOG_DIR="\${ROOT}/logs"
OUT_LOG="\${LOG_DIR}/server.log"

ensure_env_file
ensure_runtime_dirs
load_env

HOST="\${APP_HOST:-0.0.0.0}"
PORT="\${APP_PORT:-8080}"

if [[ -f "\${PID_FILE}" ]]; then
  existing_pid="\$(cat "\${PID_FILE}" 2>/dev/null || true)"
  if [[ -n "\${existing_pid}" ]] && kill -0 "\${existing_pid}" 2>/dev/null; then
    echo "Server already running (pid \${existing_pid}). Stop it with ./stop_server.sh first." >&2
    exit 1
  fi
  rm -f "\${PID_FILE}"
fi

nohup java --enable-native-access=ALL-UNNAMED -jar "\${APP_JAR}" \\
  --server.address="\${HOST}" --server.port="\${PORT}" \\
  >> "\${OUT_LOG}" 2>&1 &
echo \$! > "\${PID_FILE}"

sleep 0.5
if ! kill -0 "\$(cat "\${PID_FILE}")" 2>/dev/null; then
  echo "Failed to start server. Check \${OUT_LOG}." >&2
  rm -f "\${PID_FILE}"
  exit 1
fi

echo "Server started (pid \$(cat "\${PID_FILE}")) on \${HOST}:\${PORT}"
echo "Log: \${OUT_LOG}"
EOF

cat >"${STAGING}/stop_server.sh" <<'EOF'
#!/usr/bin/env bash
# Stop the process started by ./start_server.sh.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

PID_FILE="${ROOT}/server.pid"

if [[ ! -f "${PID_FILE}" ]]; then
  echo "No PID file found at ${PID_FILE}. Server does not appear to be running."
  exit 0
fi

pid="$(cat "${PID_FILE}" 2>/dev/null || true)"
if [[ -z "${pid}" ]]; then
  echo "PID file is empty. Removing ${PID_FILE}."
  rm -f "${PID_FILE}"
  exit 0
fi

if ! kill -0 "${pid}" 2>/dev/null; then
  echo "Process ${pid} is not running. Removing stale PID file."
  rm -f "${PID_FILE}"
  exit 0
fi

echo "Stopping server (pid ${pid})..."
kill -TERM "${pid}"

for _ in $(seq 1 20); do
  if ! kill -0 "${pid}" 2>/dev/null; then
    rm -f "${PID_FILE}"
    echo "Server stopped."
    exit 0
  fi
  sleep 0.25
done

echo "Server did not exit after TERM; sending KILL..."
kill -KILL "${pid}" 2>/dev/null || true
rm -f "${PID_FILE}"
echo "Server stopped."
EOF

cat >"${STAGING}/run.sh" <<EOF
#!/usr/bin/env bash
# Foreground server. Host requirement: Java 25+ runtime only.
set -euo pipefail

${RUNTIME_COMMON}

require_java
[[ -n "\${APP_JAR}" && -f "\${APP_JAR}" ]] || die "Runnable JAR not found under lib/"

ensure_env_file
ensure_runtime_dirs
load_env

HOST="\${APP_HOST:-0.0.0.0}"
PORT="\${APP_PORT:-8080}"

exec java --enable-native-access=ALL-UNNAMED -jar "\${APP_JAR}" \\
  --server.address="\${HOST}" --server.port="\${PORT}"
EOF

cat >"${STAGING}/DEPLOY.md" <<EOF
# File Upload Server — Java deployment bundle

Fat JAR plus start/stop scripts. **Runtime on the host: Java 25+ only.**
Maven is not required after this archive is built.

## Host prerequisite

Install a Java 25 (or newer) JRE or JDK and put \`java\` on \`PATH\`.

Ubuntu example:

\`\`\`bash
sudo apt-get update
sudo apt-get install -y openjdk-25-jre-headless
java -version
\`\`\`

## Install and run

\`\`\`bash
tar -xzf ${BUNDLE_DIR_NAME}.tar.gz
cd ${BUNDLE_DIR_NAME}

# Optional: edit config/.env (port, storage, encryption).
# First start generates ENCRYPTION_KEY if the placeholder is still present.

./start_server.sh
curl -s http://127.0.0.1:8080/health

./stop_server.sh
\`\`\`

Foreground (logs on stdout):

\`\`\`bash
./run.sh
\`\`\`

## Layout

\`\`\`
lib/${APP_JAR_NAME}   Spring Boot fat JAR (all dependencies)
config/.env            Runtime settings (not a secret store for production vaults)
storage/files/         Uploaded file content
storage/temp/          Temp upload workspace
data/                  SQLite metadata (files.db created on first run)
logs/                  Background server log
start_server.sh        Start in background
stop_server.sh         Stop background process
run.sh                 Start in foreground
\`\`\`

## Configuration

See \`config/.env\`:

- \`APP_HOST\` / \`APP_PORT\` (default \`0.0.0.0:8080\`)
- \`MAX_FILE_SIZE_MB\`
- \`STORAGE_DIR\` / \`TEMP_DIR\`
- \`METADATA_DB\`
- \`ENCRYPTION_ENABLED\` / \`ENCRYPTION_KEY\`
EOF

chmod +x \
  "${STAGING}/start_server.sh" \
  "${STAGING}/stop_server.sh" \
  "${STAGING}/run.sh"

echo "==> Creating tarball"
tar -C "${STAGING_ROOT}" -czf "${TARBALL}" "${BUNDLE_DIR_NAME}"

if [[ "${KEEP_STAGING}" -eq 0 ]]; then
  rm -rf "${STAGING_ROOT}"
else
  echo "Staging kept at ${STAGING}"
fi

BYTES="$(wc -c <"${TARBALL}" | tr -d ' ')"
echo
echo "==> Package ready"
echo "    ${TARBALL}"
echo "    size: ${BYTES} bytes"
echo
echo "Copy to a host that has Java 25+:"
echo "  scp ${TARBALL} user@server:/opt/"
echo "  ssh user@server 'cd /opt && tar -xzf $(basename "${TARBALL}") && cd ${BUNDLE_DIR_NAME} && ./start_server.sh'"
