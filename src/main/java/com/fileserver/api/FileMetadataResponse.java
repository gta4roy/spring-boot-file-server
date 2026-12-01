package com.fileserver.api;

/**
 * Public file metadata matching OpenAPI {@code FileMetadata}.
 * Internal storage fields are intentionally omitted.
 */
public record FileMetadataResponse(
        String id,
        String name,
        long size,
        String contentType,
        boolean encrypted,
        String uploadedAt) {
}
