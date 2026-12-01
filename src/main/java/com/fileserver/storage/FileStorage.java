package com.fileserver.storage;

import com.fileserver.config.AppProperties;
import com.fileserver.error.AppException;
import com.fileserver.error.ErrorCode;
import com.fileserver.error.GlobalExceptionHandler;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Filesystem storage with temp-file writes and atomic finalize.
 *
 * <p>Physical names are always server-generated UUIDs. Client filenames are
 * never used as path segments, which prevents path traversal.
 */
@Component
public class FileStorage {

    private static final Logger log = LoggerFactory.getLogger(FileStorage.class);

    private final Path storageDir;
    private final Path tempDir;

    public FileStorage(AppProperties properties) {
        this.storageDir = properties.storagePath();
        this.tempDir = properties.tempPath();
    }

    public void ensureDirectories() {
        try {
            Files.createDirectories(storageDir);
            Files.createDirectories(tempDir);
        } catch (IOException ex) {
            throw wrapIo(ex, "create storage directories");
        }
    }

    public Path createTempPath(String prefix) {
        ensureDirectories();
        return tempDir.resolve(prefix + UUID.randomUUID().toString().replace("-", ""));
    }

    /**
     * Resolve a stored filename under {@code STORAGE_DIR}. Rejects any name that
     * would escape the directory.
     */
    public Path finalPathFor(String storedFilename) {
        if (storedFilename == null
                || storedFilename.isBlank()
                || storedFilename.contains("/")
                || storedFilename.contains("\\")
                || storedFilename.contains("..")
                || storedFilename.equals(".")
                || storedFilename.equals("..")) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Invalid stored filename.", 400);
        }
        Path path = storageDir.resolve(storedFilename).normalize().toAbsolutePath();
        if (!path.getParent().equals(storageDir)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Invalid stored filename.", 400);
        }
        return path;
    }

    /**
     * Stream {@code source} into a new temp file, enforcing {@code maxBytes} on
     * the <em>plaintext</em> size.
     *
     * @param transform if non-null, receives (counted plaintext stream, dest) so
     *     encryption can run without buffering the whole file in the storage layer
     * @return temp path and number of plaintext bytes read
     */
    public WriteResult writeStreamToTemp(
            InputStream source,
            long maxBytes,
            BiConsumer<InputStream, OutputStream> transform) {
        Path tempPath = createTempPath("upload-");
        CountingInputStream counted = new CountingInputStream(source, maxBytes);
        try (OutputStream out = Files.newOutputStream(tempPath)) {
            if (transform == null) {
                counted.transferTo(out);
            } else {
                transform.accept(counted, out);
            }
            out.flush();
            return new WriteResult(tempPath, counted.getCount());
        } catch (AppException ex) {
            safeDelete(tempPath);
            throw ex;
        } catch (IOException ex) {
            safeDelete(tempPath);
            throw wrapIo(ex, "write temp file");
        }
    }

    public Path finalizeUpload(Path tempPath, String storedFilename) {
        Path finalPath = finalPathFor(storedFilename);
        try {
            try {
                Files.move(tempPath, finalPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempPath, finalPath, StandardCopyOption.REPLACE_EXISTING);
            }
            return finalPath;
        } catch (IOException ex) {
            safeDelete(tempPath);
            throw wrapIo(ex, "finalize stored file");
        }
    }

    public Path resolveStored(String storedFilename) {
        Path path = finalPathFor(storedFilename);
        if (!Files.isRegularFile(path)) {
            throw new AppException(
                    ErrorCode.FILE_NOT_FOUND, "The requested file does not exist.", 404);
        }
        return path;
    }

    public void deleteStored(String storedFilename) {
        try {
            Path path = finalPathFor(storedFilename);
            safeDelete(path);
        } catch (AppException ex) {
            if (ex.getCode() != ErrorCode.BAD_REQUEST) {
                throw ex;
            }
        }
    }

    public void deleteStoredStrict(String storedFilename) {
        Path path = finalPathFor(storedFilename);
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw wrapIo(ex, "delete stored file");
        }
    }

    public void safeDelete(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.warn("Failed to delete path {}: {}", path, ex.getMessage());
        }
    }

    public static AppException wrapIo(IOException ex, String action) {
        if (GlobalExceptionHandler.isNoSpace(ex)) {
            return new AppException(
                    ErrorCode.INSUFFICIENT_STORAGE,
                    "Insufficient storage capacity to complete the upload.",
                    507,
                    action + ": " + ex.getMessage(),
                    ex);
        }
        return new AppException(
                ErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred while processing the request.",
                500,
                action + ": " + ex.getMessage(),
                ex);
    }

    public record WriteResult(Path tempPath, long plaintextBytes) {
    }

    /**
     * Counts bytes and rejects payloads above the configured file-size limit.
     */
    static final class CountingInputStream extends InputStream {
        private final InputStream in;
        private final long maxBytes;
        private long count;

        CountingInputStream(InputStream in, long maxBytes) {
            this.in = in;
            this.maxBytes = maxBytes;
        }

        long getCount() {
            return count;
        }

        private void add(int n) {
            if (n <= 0) {
                return;
            }
            count += n;
            if (count > maxBytes) {
                throw new AppException(
                        ErrorCode.PAYLOAD_TOO_LARGE,
                        "Uploaded file exceeds the maximum allowed size.",
                        413);
            }
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) {
                add(1);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            add(n);
            return n;
        }
    }
}
