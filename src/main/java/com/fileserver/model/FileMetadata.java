package com.fileserver.model;

import com.fileserver.api.FileMetadataResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Internal metadata record persisted in SQLite.
 *
 * <p>{@code storagePath} and {@code storedFilename} are never exposed through the API.
 */
public class FileMetadata {

    private final String id;
    private final String originalFilename;
    private final String storedFilename;
    private final long sizeBytes;
    private final String contentType;
    private final boolean encrypted;
    private final String storagePath;
    private final String uploadedAt;

    public FileMetadata(
            String id,
            String originalFilename,
            String storedFilename,
            long sizeBytes,
            String contentType,
            boolean encrypted,
            String storagePath,
            String uploadedAt) {
        this.id = id;
        this.originalFilename = originalFilename;
        this.storedFilename = storedFilename;
        this.sizeBytes = sizeBytes;
        this.contentType = contentType;
        this.encrypted = encrypted;
        this.storagePath = storagePath;
        this.uploadedAt = uploadedAt;
    }

    public static String utcNowIso() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }

    public FileMetadataResponse toApi() {
        return new FileMetadataResponse(id, originalFilename, sizeBytes, contentType, encrypted, uploadedAt);
    }

    public String getId() {
        return id;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getStoredFilename() {
        return storedFilename;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getContentType() {
        return contentType;
    }

    public boolean isEncrypted() {
        return encrypted;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public String getUploadedAt() {
        return uploadedAt;
    }
}
