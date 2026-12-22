# File Upload and Storage Server (Java / Spring Boot)

Spring Boot REST API implementing the file operations in `openapi.yaml`:

- **POST `/api/v1/files`** — upload a file (optional AES-256-GCM encryption)
- **GET `/api/v1/files`** — list file metadata with `limit` / `offset` pagination
- **DELETE `/api/v1/files/{fileId}`** — delete file content and metadata
- **GET `/api/v1/files/{fileId}/content`** — download file bytes (decrypts when needed)

File **content** lives on the local filesystem. File **metadata** lives in SQLite.
Internal fields (`storage_path`, `stored_filename`, encryption keys) are never returned by the API.

Local URL matches the OpenAPI server entry: `http://localhost:8080`.

## Architecture and request flow

| Layer | Package | Responsibility |
|---|---|---|
| HTTP | `controller` | Parse requests, set status/headers, map responses |
| Orchestration | `service` | Upload/list/delete/download consistency |
| Storage | `storage` | Temp files, size counting, atomic move into `STORAGE_DIR` |
| Metadata | `repository` | SQLite persistence behind `MetadataRepository` |
| Encryption | `encryption` | AES-256-GCM (nonce \|\| ciphertext \|\| tag) |
| Config | `config` | Environment / `config/.env` settings |
| Errors | `error` | `{code, message, requestId}` envelope |

### Upload (`POST /api/v1/files`)

1. Require `multipart/form-data` with a `file` part. `encrypt` defaults to `false`.
2. Reject empty original filenames. Treat the client filename as metadata only.
3. Allocate a UUID used as the public `id` **and** the physical stored name (no path traversal).
4. Stream bytes into `TEMP_DIR`, counting plaintext size against `MAX_FILE_SIZE_MB`.
5. If `encrypt=true`, wrap the stream with AES-256-GCM before writing disk.
6. Atomically move the temp file into `STORAGE_DIR`.
7. Insert the SQLite row. If that insert fails, delete the stored file.
8. Return **201** with public metadata and a `Location` header. Never include `storage_path`.

### List (`GET /api/v1/files`)

Returns `{total, limit, offset, files[]}` only. Default `limit=20`, max `100`, `offset>=0`.

### Delete (`DELETE /api/v1/files/{fileId}`)

Validate UUID → load metadata → delete the physical file → delete the row → **204**.
Unknown ids are **404**.

### Download (`GET /api/v1/files/{fileId}/content`)

Unencrypted files are streamed from disk. Encrypted files are decrypted to a temp file,
the GCM tag is verified, then plaintext is streamed. `Content-Type` is the original MIME
type; `Content-Disposition` uses the original filename.

Encrypted on-disk layout: `nonce (12) || ciphertext || tag (16)`.

## Prerequisites

- **Java 25**
- **Maven 3.8+** (`mvn`)
- `openssl` (or Python 3) to generate `ENCRYPTION_KEY` during setup

## Setup

```bash
cd java_web_file_upload_Server
chmod +x setup.sh run.sh start_server.sh stop_server.sh
./setup.sh
```

`setup.sh` copies `config/.env.example` → `config/.env`, generates a 32-byte AES key,
creates storage directories, and runs `mvn package`.

## Configuration

| Variable | Default | Description |
|---|---|---|
| `APP_HOST` | `0.0.0.0` | Bind address |
| `APP_PORT` | `8080` | Bind port |
| `MAX_FILE_SIZE_MB` | `100` | Max **file** size in MiB |
| `STORAGE_DIR` | `./storage/files` | Final file storage |
| `TEMP_DIR` | `./storage/temp` | Temporary upload/encrypt workspace |
| `METADATA_BACKEND` | `sqlite` | Metadata backend (`sqlite` only) |
| `METADATA_DB` | `./data/files.db` | SQLite database path |
| `ENCRYPTION_ENABLED` | `true` | Allow `encrypt=true` uploads |
| `ENCRYPTION_KEY` | _(required when enabled)_ | 32-byte key as 64 hex chars |
| `JMX_ENABLED` | `true` | Expose JMX for jconsole / jvisualvm |
| `JMX_PORT` | `9010` | JMX listen port (also used as RMI port) |
| `JMX_HOSTNAME` | pod IP / hostname | RMI stub hostname; set to `status.podIP` in Kubernetes |
| `GC_LOG_ENABLED` | `true` | JVM GC logging (`-Xlog:gc*`) on start |
| `GC_LOG_FILE` | `./logs/gc.log` | Rotating GC log path |
| `GC_LOG_STDOUT` | `false` | Also write GC lines to stdout |

Multipart requests are allowed `MAX_FILE_SIZE_MB + 1 MiB` of HTTP overhead. The
application still enforces the logical file-size cap while streaming.

If `ENCRYPTION_ENABLED=false`, requests with `encrypt=true` are rejected with HTTP 400
(they are not silently stored unencrypted). Existing encrypted files can still be
downloaded if a key is present.

Do not commit `config/.env`.

## Run (foreground)

```bash
./run.sh
```

## Run (background)

```bash
./start_server.sh
./stop_server.sh
```

## Package for a host that only has Java

On a **build** machine (JDK 25 + Maven), produce a tarball with the fat JAR and
start/stop scripts. The **target** host needs only a Java 25+ runtime.

```bash
chmod +x package.sh
./package.sh
```

Output: `dist/file-upload-server-1.0.0-linux-<arch>-jre25.tar.gz`

On the server:

```bash
tar -xzf file-upload-server-1.0.0-linux-x86_64-jre25.tar.gz
cd file-upload-server-1.0.0-linux-x86_64-jre25
./start_server.sh    # generates config/.env encryption key if still a placeholder
./stop_server.sh
```

See `DEPLOY.md` inside the archive. Maven is not required on the runtime host.

## Docker (Java 27) and JMX

The image is **Eclipse Temurin JRE 27**. It does **not** compile the app: it copies
the fat JAR from `./package.sh` and runs it. JMX port **9010** is exposed so you
can attach **VisualVM / jconsole on your machine**.

`start_server.sh` and `run.sh` pass (disable with `JMX_ENABLED=false`):

```
-Dcom.sun.management.jmxremote=true
-Dcom.sun.management.jmxremote.port=9010
-Dcom.sun.management.jmxremote.rmi.port=9010
-Dcom.sun.management.jmxremote.authenticate=false
-Dcom.sun.management.jmxremote.ssl=false
-Dcom.sun.management.jmxremote.local.only=false
-Dcom.sun.management.jmxremote.host=0.0.0.0
-Djava.rmi.server.hostname=<JMX_HOSTNAME or POD_IP>
```

Build the JAR, then the image, and push to **`http://192.168.88.10:5001`**:

```bash
./package.sh
chmod +x docker_compile.sh
./docker_compile.sh
```

(`docker_compile.sh` runs `package.sh` if the JAR is missing.) Because the
registry is HTTP, allow it as insecure on the Docker host and on nodes that pull:

```json
{ "insecure-registries": ["192.168.88.10:5001"] }
```

Run and connect VisualVM from outside:

```bash
docker run --rm -p 8080:8080 -p 9010:9010 \
  -e JMX_HOSTNAME=<this-machine-ip> \
  192.168.88.10:5001/file-upload-server:1.0.0
```

In VisualVM / jconsole: `<this-machine-ip>:9010`

## Kubernetes (`perf-home-lab`)

Manifests are under `k8s/` (namespace, Secret, Deployment, Service).

```bash
kubectl apply -k k8s/
kubectl -n perf-home-lab get pods,svc
```

HTTP API (NodePort **30080**):

```bash
curl -s http://<node-ip>:30080/health
curl -X POST http://<node-ip>:30080/api/v1/files -F "file=@report.pdf"
```

VisualVM from your workstation (JMX listen port is 9010 inside the pod):

```bash
kubectl -n perf-home-lab port-forward svc/file-upload-server 9010:9010
# VisualVM / jconsole → localhost:9010
# If RMI fails, set the pod env JMX_HOSTNAME=127.0.0.1 and restart the pod.
```

Replace the lab encryption key before anything serious:

```bash
kubectl -n perf-home-lab create secret generic file-upload-secrets \
  --from-literal=ENCRYPTION_KEY="$(openssl rand -hex 32)" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl -n perf-home-lab rollout restart deploy/file-upload-server
```

## API examples

Without encryption:

```bash
curl -X POST http://localhost:8080/api/v1/files \
  -F "file=@report.pdf" \
  -F "encrypt=false"
```

With encryption:

```bash
curl -X POST http://localhost:8080/api/v1/files \
  -F "file=@report.pdf" \
  -F "encrypt=true"
```

List files (paginated):

```bash
curl "http://localhost:8080/api/v1/files?limit=20&offset=0"
```

Delete a file:

```bash
curl -X DELETE http://localhost:8080/api/v1/files/<file-id>
```

Download a file (keeps the original filename):

```bash
curl -OJ http://localhost:8080/api/v1/files/<file-id>/content
```

Example **201** body:

```json
{
  "id": "a9e84e21-95d0-4c88-bcb2-52b99b4d8470",
  "name": "report.pdf",
  "size": 1048576,
  "contentType": "application/pdf",
  "encrypted": true,
  "uploadedAt": "2026-11-27T12:30:00Z"
}
```

Example error body:

```json
{
  "code": "FILE_NOT_FOUND",
  "message": "The requested file does not exist.",
  "requestId": "req-76b8f5d2"
}
```

Pass `X-Request-Id` to correlate a client request; otherwise the server generates one.

## Tests

```bash
mvn test
```

Coverage includes plain and encrypted upload, missing file, empty filename, oversize
payload, wrong content type, list/download/delete round-trip, invalid UUIDs, and
encryption globally disabled.

## Storage layout

```
storage/files/<uuid>     # physical content (encrypted or plain)
storage/temp/            # in-flight uploads and decrypt scratch files
data/files.db            # SQLite metadata
```

## Design notes (vs the Python reference)

The Python service used a JSON file for metadata. This Java service uses **SQLite**,
which is what `openapi.yaml` and the original design prompt prefer (transactions,
structured queries, persistence across restarts). The layered split (controller →
service → storage / repository / encryption) matches the Python architecture so the
two implementations stay comparable.

Authentication and authorization are out of scope for API v1.0.0.
