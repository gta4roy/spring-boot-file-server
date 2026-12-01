package com.fileserver.repository;

import com.fileserver.model.FileMetadata;
import java.util.List;
import java.util.Optional;

/**
 * Replaceable persistence interface for file metadata.
 *
 * <p>The HTTP layer and {@code FileService} depend only on this interface so a
 * future PostgreSQL/Redis implementation can be swapped without touching
 * controllers.
 */
public interface MetadataRepository {

    FileMetadata save(FileMetadata metadata);

    Optional<FileMetadata> getById(String fileId);

    /**
     * @return {@code true} if a row was deleted
     */
    boolean delete(String fileId);

    /**
     * @return page of records plus the total row count (not just the page size)
     */
    Page listFiles(int limit, int offset);

    record Page(List<FileMetadata> files, long total) {
    }
}
