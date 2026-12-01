package com.fileserver.config;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Central runtime settings bound from {@code app.*} / environment variables.
 *
 * <p>Validated at startup so a missing encryption key or invalid backend fails
 * fast instead of breaking the first encrypted upload.
 */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** Multipart encoding overhead on top of the logical file-size cap. */
    public static final long REQUEST_OVERHEAD_BYTES = 1024L * 1024L;

    private int maxFileSizeMb = 100;
    private String storageDir = "./storage/files";
    private String tempDir = "./storage/temp";
    private String metadataBackend = "sqlite";
    private String metadataDb = "./data/files.db";
    private boolean encryptionEnabled = true;
    private String encryptionKey = "";

    public int getMaxFileSizeMb() {
        return maxFileSizeMb;
    }

    public void setMaxFileSizeMb(int maxFileSizeMb) {
        this.maxFileSizeMb = maxFileSizeMb;
    }

    public String getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(String storageDir) {
        this.storageDir = storageDir;
    }

    public String getTempDir() {
        return tempDir;
    }

    public void setTempDir(String tempDir) {
        this.tempDir = tempDir;
    }

    public String getMetadataBackend() {
        return metadataBackend;
    }

    public void setMetadataBackend(String metadataBackend) {
        this.metadataBackend = metadataBackend;
    }

    public String getMetadataDb() {
        return metadataDb;
    }

    public void setMetadataDb(String metadataDb) {
        this.metadataDb = metadataDb;
    }

    public boolean isEncryptionEnabled() {
        return encryptionEnabled;
    }

    public void setEncryptionEnabled(boolean encryptionEnabled) {
        this.encryptionEnabled = encryptionEnabled;
    }

    public String getEncryptionKey() {
        return encryptionKey;
    }

    public void setEncryptionKey(String encryptionKey) {
        this.encryptionKey = encryptionKey;
    }

    public long maxFileSizeBytes() {
        if (maxFileSizeMb < 1) {
            throw new IllegalStateException("MAX_FILE_SIZE_MB / app.max-file-size-mb must be >= 1");
        }
        return maxFileSizeMb * 1024L * 1024L;
    }

    public long maxRequestSizeBytes() {
        return maxFileSizeBytes() + REQUEST_OVERHEAD_BYTES;
    }

    public Path storagePath() {
        return Path.of(storageDir).toAbsolutePath().normalize();
    }

    public Path tempPath() {
        return Path.of(tempDir).toAbsolutePath().normalize();
    }

    public Path metadataDbPath() {
        return Path.of(metadataDb).toAbsolutePath().normalize();
    }

    /**
     * Decode the AES-256 key (64 hex chars → 32 bytes). Returns {@code null}
     * when encryption is globally disabled and no key was provided.
     */
    public byte[] encryptionKeyBytes() {
        String raw = encryptionKey == null ? "" : encryptionKey.trim();
        if (!encryptionEnabled && !StringUtils.hasText(raw)) {
            return null;
        }
        if (!StringUtils.hasText(raw) || raw.contains("replace-with")) {
            throw new IllegalStateException(
                    "ENCRYPTION_KEY is required when ENCRYPTION_ENABLED=true "
                            + "(64 hex characters representing 32 bytes). Run ./setup.sh or "
                            + "set ENCRYPTION_KEY=$(openssl rand -hex 32).");
        }
        byte[] key;
        try {
            key = HexFormatHolder.parse(raw);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("ENCRYPTION_KEY must be a valid hex-encoded string", ex);
        }
        if (key.length != 32) {
            throw new IllegalStateException(
                    "ENCRYPTION_KEY must decode to 32 bytes (AES-256), got " + key.length);
        }
        return key;
    }

    public void validate() {
        if (maxFileSizeMb < 1) {
            throw new IllegalStateException("MAX_FILE_SIZE_MB must be >= 1");
        }
        String backend = metadataBackend == null ? "" : metadataBackend.trim().toLowerCase();
        if (!"sqlite".equals(backend)) {
            throw new IllegalStateException(
                    "Invalid METADATA_BACKEND '" + metadataBackend + "'. Supported: sqlite");
        }
        encryptionKeyBytes();
    }

    private static final class HexFormatHolder {
        private HexFormatHolder() {
        }

        static byte[] parse(String hex) {
            return java.util.HexFormat.of().parseHex(hex);
        }
    }
}
