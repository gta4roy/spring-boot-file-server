package com.fileserver.error;

/**
 * Domain error mapped to the OpenAPI error envelope {@code {code, message, requestId}}.
 *
 * <p>{@code logDetail} may contain extra diagnostics for the server log; it is
 * never returned to the client (no keys, paths, or stack traces in API bodies).
 */
public class AppException extends RuntimeException {

    private final ErrorCode code;
    private final int status;
    private final String logDetail;

    public AppException(ErrorCode code, String message, int status) {
        this(code, message, status, message);
    }

    public AppException(ErrorCode code, String message, int status, String logDetail) {
        super(message);
        this.code = code;
        this.status = status;
        this.logDetail = logDetail;
    }

    public AppException(ErrorCode code, String message, int status, String logDetail, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.status = status;
        this.logDetail = logDetail;
    }

    public ErrorCode getCode() {
        return code;
    }

    public int getStatus() {
        return status;
    }

    public String getLogDetail() {
        return logDetail;
    }
}
