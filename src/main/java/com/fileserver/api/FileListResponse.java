package com.fileserver.api;

import java.util.List;

/**
 * Paginated list matching OpenAPI {@code FileListResponse}.
 */
public record FileListResponse(long total, int limit, int offset, List<FileMetadataResponse> files) {
}
