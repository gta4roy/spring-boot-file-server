package com.fileserver.error;

/**
 * Public error body matching OpenAPI {@code ErrorResponse}.
 */
public record ErrorResponse(String code, String message, String requestId) {
}
