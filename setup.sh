#!/usr/bin/env bash
# Prepare local config, generate an encryption key if needed, and build with Maven.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

if ! command -v java >/dev/null 2>&1; then
  echo "Java is required (Java 25). Install OpenJDK 25 and retry." >&2
  exit 1
fi

java_ver="$(java -version 2>&1 | head -n 1 || true)"
echo "Using ${java_ver}"

if ! command -v mvn >/dev/null 2>&1; then
  echo "Maven is required. Install Maven 3.8+ and retry." >&2
  exit 1
fi

mkdir -p storage/files storage/temp data logs config

if [[ ! -f config/.env ]]; then
  cp config/.env.example config/.env
  echo "Created config/.env from config/.env.example"
else
  echo "config/.env already exists; leaving it unchanged"
fi

# Replace the placeholder encryption key when the user has not set a real one.
if grep -q 'replace-with-64-hex-characters' config/.env; then
  if command -v openssl >/dev/null 2>&1; then
    key="$(openssl rand -hex 32)"
  else
    key="$(python3 -c 'import secrets; print(secrets.token_hex(32))')"
  fi
  tmp="$(mktemp)"
  sed "s/replace-with-64-hex-characters/${key}/" config/.env > "${tmp}"
  mv "${tmp}" config/.env
  echo "Generated ENCRYPTION_KEY in config/.env"
fi

echo "Building with Maven (Java 25)..."
mvn -q -DskipTests package

echo
echo "Setup complete. Start with:"
echo "  ./run.sh              # foreground (java -jar)"
echo "  ./start_server.sh     # background"
echo "  ./stop_server.sh      # stop background process"
echo "  mvn test              # run automated tests"
