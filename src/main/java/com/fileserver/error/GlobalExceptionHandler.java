package com.fileserver.error;

import com.fileserver.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps every failure onto the OpenAPI {@code ErrorResponse} schema.
 * Stack traces and internal paths stay in the log, never in the JSON body.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ErrorResponse> handleApp(AppException ex, HttpServletRequest request) {
        String requestId = RequestIdFilter.current(request);
        log.warn(
                "requestId={} code={} status={} detail={}",
                requestId,
                ex.getCode(),
                ex.getStatus(),
                ex.getLogDetail());
        return body(ex.getStatus(), ex.getCode().name(), ex.getMessage(), requestId);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleTooLarge(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        String requestId = RequestIdFilter.current(request);
        log.warn("requestId={} code=PAYLOAD_TOO_LARGE detail={}", requestId, ex.getMessage());
        return body(
                413,
                ErrorCode.PAYLOAD_TOO_LARGE.name(),
                "Uploaded file exceeds the maximum allowed size.",
                requestId);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ErrorResponse> handleMissingPart(
            MissingServletRequestPartException ex, HttpServletRequest request) {
        String requestId = RequestIdFilter.current(request);
        return body(400, ErrorCode.BAD_REQUEST.name(), "Missing required file parameter.", requestId);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaType(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        String requestId = RequestIdFilter.current(request);
        return body(
                415,
                ErrorCode.UNSUPPORTED_MEDIA_TYPE.name(),
                "Request must use multipart/form-data for file upload.",
                requestId);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(
            NoResourceFoundException ex, HttpServletRequest request) {
        String requestId = RequestIdFilter.current(request);
        return body(
                404, ErrorCode.FILE_NOT_FOUND.name(), "The requested resource was not found.", requestId);
    }

    @ExceptionHandler(IOException.class)
    public ResponseEntity<ErrorResponse> handleIo(IOException ex, HttpServletRequest request) {
        if (isNoSpace(ex)) {
            String requestId = RequestIdFilter.current(request);
            log.warn("requestId={} insufficient storage: {}", requestId, ex.getMessage());
            return body(
                    507,
                    ErrorCode.INSUFFICIENT_STORAGE.name(),
                    "Insufficient storage capacity to complete the upload.",
                    requestId);
        }
        return handleUnexpected(ex, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        String requestId = RequestIdFilter.current(request);
        log.error("requestId={} unexpected error", requestId, ex);
        return body(
                500,
                ErrorCode.INTERNAL_ERROR.name(),
                "An unexpected error occurred while processing the request.",
                requestId);
    }

    public static boolean isNoSpace(Throwable ex) {
        while (ex != null) {
            String message = ex.getMessage();
            if (message != null && message.toLowerCase().contains("no space left on device")) {
                return true;
            }
            ex = ex.getCause();
        }
        return false;
    }

    private static ResponseEntity<ErrorResponse> body(
            int status, String code, String message, String requestId) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .header(RequestIdFilter.HEADER, requestId)
                .body(new ErrorResponse(code, message, requestId));
    }
}
