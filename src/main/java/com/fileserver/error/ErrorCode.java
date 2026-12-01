package com.fileserver.error;

/**
 * Machine-readable error codes from the OpenAPI {@code ErrorResponse} schema.
 */
public enum ErrorCode {
    BAD_REQUEST,
    FILE_NOT_FOUND,
    PAYLOAD_TOO_LARGE,
    UNSUPPORTED_MEDIA_TYPE,
    INTERNAL_ERROR,
    INSUFFICIENT_STORAGE,
    DECRYPTION_FAILED
}
