package com.fileserver.repository;

import com.fileserver.error.AppException;
import com.fileserver.error.ErrorCode;
import com.fileserver.model.FileMetadata;
import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * SQLite-backed metadata store. File <em>bytes</em> never go in this database —
 * only the fields required by the OpenAPI design (id, original name, stored
 * name, size, content type, encryption flag, internal path, timestamp).
 */
@Repository
public class SqliteFileMetadataRepository implements MetadataRepository {

    private static final Logger log = LoggerFactory.getLogger(SqliteFileMetadataRepository.class);

    private static final RowMapper<FileMetadata> ROW_MAPPER = (rs, rowNum) -> new FileMetadata(
            rs.getString("id"),
            rs.getString("original_filename"),
            rs.getString("stored_filename"),
            rs.getLong("size_bytes"),
            rs.getString("content_type"),
            rs.getInt("encrypted") != 0,
            rs.getString("storage_path"),
            rs.getString("uploaded_at"));

    private final JdbcTemplate jdbc;

    public SqliteFileMetadataRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    void createSchema() {
        jdbc.execute(
                """
                CREATE TABLE IF NOT EXISTS file_metadata (
                  id TEXT PRIMARY KEY,
                  original_filename TEXT NOT NULL,
                  stored_filename TEXT NOT NULL,
                  size_bytes INTEGER NOT NULL,
                  content_type TEXT NOT NULL,
                  encrypted INTEGER NOT NULL,
                  storage_path TEXT NOT NULL,
                  uploaded_at TEXT NOT NULL
                )
                """);
        jdbc.execute(
                "CREATE INDEX IF NOT EXISTS idx_file_metadata_uploaded_at ON file_metadata(uploaded_at DESC)");
        log.info("SQLite file_metadata table is ready");
    }

    @Override
    @Transactional
    public FileMetadata save(FileMetadata metadata) {
        try {
            jdbc.update(
                    """
                    INSERT INTO file_metadata (
                      id, original_filename, stored_filename, size_bytes,
                      content_type, encrypted, storage_path, uploaded_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    metadata.getId(),
                    metadata.getOriginalFilename(),
                    metadata.getStoredFilename(),
                    metadata.getSizeBytes(),
                    metadata.getContentType(),
                    metadata.isEncrypted() ? 1 : 0,
                    metadata.getStoragePath(),
                    metadata.getUploadedAt());
            return metadata;
        } catch (DuplicateKeyException ex) {
            throw new AppException(
                    ErrorCode.INTERNAL_ERROR,
                    "An unexpected error occurred while processing the request.",
                    500,
                    "duplicate file id " + metadata.getId(),
                    ex);
        }
    }

    @Override
    public Optional<FileMetadata> getById(String fileId) {
        List<FileMetadata> rows =
                jdbc.query("SELECT * FROM file_metadata WHERE id = ?", ROW_MAPPER, fileId);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(rows.getFirst());
    }

    @Override
    @Transactional
    public boolean delete(String fileId) {
        int n = jdbc.update("DELETE FROM file_metadata WHERE id = ?", fileId);
        return n > 0;
    }

    @Override
    public Page listFiles(int limit, int offset) {
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM file_metadata", Long.class);
        long count = total == null ? 0L : total;
        List<FileMetadata> files = jdbc.query(
                """
                SELECT * FROM file_metadata
                ORDER BY uploaded_at DESC, id DESC
                LIMIT ? OFFSET ?
                """,
                ROW_MAPPER,
                limit,
                offset);
        return new Page(files, count);
    }
}
