package com.fileserver.service;

import com.fileserver.api.FileListResponse;
import com.fileserver.api.FileMetadataResponse;
import com.fileserver.config.AppProperties;
import com.fileserver.encryption.EncryptionService;
import com.fileserver.error.AppException;
import com.fileserver.error.ErrorCode;
import com.fileserver.model.FileMetadata;
import com.fileserver.repository.MetadataRepository;
import com.fileserver.storage.FileStorage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Orchestrates upload / list / delete / download.
 *
 * <p>Upload flow:
 * <ol>
 *   <li>Validate filename and optional {@code encrypt} flag.</li>
 *   <li>Allocate a UUID used as both public id and physical stored name.</li>
 *   <li>Stream the upload into {@code TEMP_DIR} (encrypting with AES-256-GCM when requested).</li>
 *   <li>Atomically move the temp file into {@code STORAGE_DIR}.</li>
 *   <li>Insert the metadata row. If that fails, delete the stored file so nothing is orphaned.</li>
 * </ol>
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    private final AppProperties properties;
    private final FileStorage storage;
    private final MetadataRepository repository;
    private final EncryptionService encryption;

    public FileService(
            AppProperties properties,
            FileStorage storage,
            MetadataRepository repository,
            EncryptionService encryption) {
        this.properties = properties;
        this.storage = storage;
        this.repository = repository;
        this.encryption = encryption;
    }

    public FileMetadata upload(MultipartFile upload, boolean encrypt) {
        String originalFilename = normalizeFilename(upload.getOriginalFilename());
        String contentType = upload.getContentType();
        if (contentType == null || contentType.isBlank()) {
            contentType = "application/octet-stream";
        }

        if (encrypt && !properties.isEncryptionEnabled()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Encryption is disabled on this server.", 400);
        }

        String fileId = UUID.randomUUID().toString();
        String storedFilename = fileId;
        Path tempPath = null;
        boolean finalized = false;

        try (InputStream in = upload.getInputStream()) {
            FileStorage.WriteResult written;
            if (encrypt) {
                written = storage.writeStreamToTemp(in, properties.maxFileSizeBytes(), encryption::encrypt);
            } else {
                written = storage.writeStreamToTemp(in, properties.maxFileSizeBytes(), null);
            }
            tempPath = written.tempPath();
            Path finalPath = storage.finalizeUpload(tempPath, storedFilename);
            finalized = true;
            tempPath = null;

            FileMetadata metadata = new FileMetadata(
                    fileId,
                    originalFilename,
                    storedFilename,
                    written.plaintextBytes(),
                    contentType,
                    encrypt,
                    finalPath.toString(),
                    FileMetadata.utcNowIso());

            try {
                repository.save(metadata);
            } catch (RuntimeException ex) {
                storage.deleteStored(storedFilename);
                throw ex;
            }

            log.info("Stored file id={} encrypted={} size={}", fileId, encrypt, written.plaintextBytes());
            return metadata;
        } catch (AppException ex) {
            if (tempPath != null && !finalized) {
                storage.safeDelete(tempPath);
            }
            throw ex;
        } catch (IOException ex) {
            if (tempPath != null && !finalized) {
                storage.safeDelete(tempPath);
            }
            throw FileStorage.wrapIo(ex, "upload");
        }
    }

    public FileListResponse listFiles(int limit, int offset) {
        MetadataRepository.Page page = repository.listFiles(limit, offset);
        List<FileMetadataResponse> files = page.files().stream().map(FileMetadata::toApi).toList();
        return new FileListResponse(page.total(), limit, offset, files);
    }

    /**
     * Delete physical content first, then metadata, so a successful 204 never
     * leaves a metadata row pointing at a missing file under normal operation.
     */
    public void deleteFile(String fileId) {
        FileMetadata metadata = repository
                .getById(fileId)
                .orElseThrow(() -> new AppException(
                        ErrorCode.FILE_NOT_FOUND, "The requested file does not exist.", 404));
        storage.deleteStoredStrict(metadata.getStoredFilename());
        boolean removed = repository.delete(fileId);
        if (!removed) {
            throw new AppException(ErrorCode.FILE_NOT_FOUND, "The requested file does not exist.", 404);
        }
        log.info("Deleted file id={}", fileId);
    }

    /**
     * Prepare a download. Unencrypted files are streamed from disk. Encrypted
     * files are decrypted into a temp file (GCM tag verified) and that temp
     * path is returned for streaming; the caller must delete it afterwards.
     */
    public FileDownload getDownload(String fileId) {
        FileMetadata metadata = repository
                .getById(fileId)
                .orElseThrow(() -> new AppException(
                        ErrorCode.FILE_NOT_FOUND, "The requested file does not exist.", 404));

        if (!metadata.isEncrypted()) {
            Path path = storage.resolveStored(metadata.getStoredFilename());
            return new FileDownload(metadata, path, false);
        }

        if (!encryption.canDecrypt()) {
            throw new AppException(
                    ErrorCode.INTERNAL_ERROR,
                    "An unexpected error occurred while processing the request.",
                    500,
                    "encrypted file requested but no key configured");
        }

        Path stored = storage.resolveStored(metadata.getStoredFilename());
        Path decrypted = storage.createTempPath("decrypt-");
        try (InputStream in = Files.newInputStream(stored);
                OutputStream out = Files.newOutputStream(decrypted)) {
            encryption.decrypt(in, out);
        } catch (IOException ex) {
            storage.safeDelete(decrypted);
            throw FileStorage.wrapIo(ex, "decrypt to temp");
        } catch (RuntimeException ex) {
            storage.safeDelete(decrypted);
            throw ex;
        }
        return new FileDownload(metadata, decrypted, true);
    }

    static String normalizeFilename(String filename) {
        String raw = filename == null ? "" : filename.trim();
        if (raw.isEmpty()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Uploaded filename must not be empty.", 400);
        }
        String replaced = raw.replace('\\', '/');
        int slash = replaced.lastIndexOf('/');
        String basename = slash >= 0 ? replaced.substring(slash + 1).trim() : replaced;
        if (basename.isEmpty() || ".".equals(basename) || "..".equals(basename)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Uploaded filename must not be empty.", 400);
        }
        if (basename.length() > 255) {
            basename = basename.substring(0, 255);
        }
        return basename;
    }

    /**
     * @param deleteAfterSend when true, {@code path} is a temp plaintext file
     */
    public record FileDownload(FileMetadata metadata, Path path, boolean deleteAfterSend) {
    }
}
