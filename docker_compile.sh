#!/usr/bin/env bash
# Build the Java 27 runtime image and push it to the home-lab registry.
#
# Default registry (HTTP, no Docker Hub):
#   192.168.88.10:5001
#
# Optional:
#   DOCKER_REGISTRY   host:port (http:// prefix is stripped)
#   DOCKER_IMAGE      default: file-upload-server
#   DOCKER_TAG        default: project version from pom.xml (1.0.0)
#   DOCKER_PLATFORM   e.g. linux/amd64  (buildx when set)
#
# The engine must allow this insecure registry, e.g. in /etc/docker/daemon.json:
#   { "insecure-registries": ["192.168.88.10:5001"] }
#
# Usage:
#   ./docker_compile.sh
#   ./docker_compile.sh --no-push
#   ./docker_compile.sh --tag 1.0.1
#
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

SCRIPT_NAME="$(basename "$0")"
IMAGE_NAME="${DOCKER_IMAGE:-file-upload-server}"
IMAGE_TAG="${DOCKER_TAG:-}"
REGISTRY="${DOCKER_REGISTRY:-192.168.88.10:5001}"
PLATFORM="${DOCKER_PLATFORM:-}"
PUSH=1

usage() {
  cat <<EOF
Usage: ./${SCRIPT_NAME} [options]

Build a Java 27 JRE runtime image from the JAR produced by ./package.sh
and push it to the home-lab registry. Does not compile inside Docker.

Options:
  -r, --registry HOST   Registry host:port (default: 192.168.88.10:5001)
  -t, --tag TAG         Image tag (default: pom.xml version)
  -n, --name NAME       Image name (default: ${IMAGE_NAME})
      --platform PLAT   docker buildx platform (e.g. linux/amd64)
      --no-push         Build only; do not docker push
  -h, --help            Show this help

Environment:
  DOCKER_REGISTRY   default 192.168.88.10:5001 (home-lab HTTP registry)
  DOCKER_IMAGE      image name
  DOCKER_TAG        image tag
  DOCKER_PLATFORM   optional buildx platform

Example:
  ./docker_compile.sh
  docker pull 192.168.88.10:5001/file-upload-server:1.0.0
EOF
}

die() {
  echo "Error: $*" >&2
  exit 1
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    -h|--help|help) usage; exit 0 ;;
    -r|--registry) REGISTRY="${2:-}"; shift 2 ;;
    -t|--tag) IMAGE_TAG="${2:-}"; shift 2 ;;
    -n|--name) IMAGE_NAME="${2:-}"; shift 2 ;;
    --platform) PLATFORM="${2:-}"; shift 2 ;;
    --no-push) PUSH=0; shift ;;
    *) die "unknown option: $1 (try --help)" ;;
  esac
done

command -v docker >/dev/null 2>&1 || die "docker is not installed or not on PATH"

if [[ -z "${IMAGE_TAG}" ]]; then
  IMAGE_TAG="$(awk '
    /<parent>/ {in_parent=1}
    /<\/parent>/ {in_parent=0; next}
    !in_parent && /<version>/ {
      gsub(/.*<version>|<\/version>.*/, "")
      print
      exit
    }
  ' "${ROOT}/pom.xml")"
  IMAGE_TAG="${IMAGE_TAG:-1.0.0}"
fi

# Accept http://192.168.88.10:5001 or 192.168.88.10:5001 — Docker tags need host:port.
REGISTRY="${REGISTRY#http://}"
REGISTRY="${REGISTRY#https://}"
REGISTRY="${REGISTRY%/}"
[[ -n "${REGISTRY}" ]] || die "DOCKER_REGISTRY is empty after parsing"
FULL_IMAGE="${REGISTRY}/${IMAGE_NAME}:${IMAGE_TAG}"
LATEST_IMAGE="${REGISTRY}/${IMAGE_NAME}:latest"

find_jar() {
  local candidate
  for candidate in \
    "${ROOT}/target/file-upload-server-${IMAGE_TAG}.jar" \
    "${ROOT}/target/file-upload-server-1.0.0.jar"; do
    if [[ -f "${candidate}" ]]; then
      echo "${candidate}"
      return 0
    fi
  done
  return 1
}

JAR="$(find_jar || true)"
if [[ -z "${JAR}" ]]; then
  echo "==> Fat JAR not found. Running ./package.sh on the host (not in Docker)..."
  "${ROOT}/package.sh"
  JAR="$(find_jar || true)"
fi
[[ -n "${JAR}" && -f "${JAR}" ]] || die "Missing fat JAR under target/. Run ./package.sh first."

echo "==> Building ${FULL_IMAGE}"
echo "    dockerfile: ${ROOT}/Dockerfile"
echo "    jar: ${JAR}"
echo "    java runtime: eclipse-temurin:27-jre"
echo "    jmx port: 9010 (connect VisualVM / jconsole from outside)"

BUILD_CMD=(docker)
if [[ -n "${PLATFORM}" ]]; then
  BUILD_CMD+=(buildx build --platform "${PLATFORM}" --load)
else
  BUILD_CMD+=(build)
fi

JAR_RELATIVE="${JAR#"${ROOT}/"}"

"${BUILD_CMD[@]}" \
  -f "${ROOT}/Dockerfile" \
  --build-arg "JAR_FILE=${JAR_RELATIVE}" \
  -t "${FULL_IMAGE}" \
  -t "${LATEST_IMAGE}" \
  "${ROOT}"

echo "==> Built"
echo "    ${FULL_IMAGE}"
echo "    ${LATEST_IMAGE}"

if [[ "${PUSH}" -eq 0 ]]; then
  echo "Skipping push (--no-push)."
  echo "Run later: docker push ${FULL_IMAGE} && docker push ${LATEST_IMAGE}"
  exit 0
fi

echo "==> Pushing to ${REGISTRY}"
docker push "${FULL_IMAGE}"
docker push "${LATEST_IMAGE}"

echo
echo "==> Image published"
echo "    ${FULL_IMAGE}"
echo
echo "Run locally (map JMX 9010 and set JMX_HOSTNAME to this machine):"
echo "  docker run --rm -p 8080:8080 -p 9010:9010 -e JMX_HOSTNAME=<host-ip> ${FULL_IMAGE}"
echo "Then connect VisualVM / jconsole to <host-ip>:9010"
