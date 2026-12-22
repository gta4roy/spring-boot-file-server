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
mkdir -p "${STAGING}/scripts"
cp -a "${ROOT}/scripts/jmx_opts.sh" "${STAGING}/scripts/jmx_opts.sh"
cp -a "${ROOT}/start_server.sh" "${STAGING}/start_server.sh"
cp -a "${ROOT}/stop_server.sh" "${STAGING}/stop_server.sh"
cp -a "${ROOT}/run.sh" "${STAGING}/run.sh"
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
- \`JMX_ENABLED\` / \`JMX_PORT\` / \`JMX_HOSTNAME\` (jconsole / jvisualvm)

JMX listens on port 9010 by default (same port for JMX and RMI).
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
