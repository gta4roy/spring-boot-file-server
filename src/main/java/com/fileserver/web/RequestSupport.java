package com.fileserver.web;

import com.fileserver.error.AppException;
import com.fileserver.error.ErrorCode;
import java.util.UUID;

/**
 * Request parsing helpers aligned with the OpenAPI parameter rules.
 */
public final class RequestSupport {

    private RequestSupport() {
    }

    public static boolean parseEncryptFlag(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String value = raw.trim().toLowerCase();
        if (value.equals("true") || value.equals("1") || value.equals("yes") || value.equals("on")) {
            return true;
        }
        if (value.equals("false") || value.equals("0") || value.equals("no") || value.equals("off")) {
            return false;
        }
        throw new AppException(
                ErrorCode.BAD_REQUEST, "Invalid encryption parameter. Expected a boolean value.", 400);
    }

    public static String parseFileId(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Invalid file ID. Expected a UUID.", 400);
        }
        try {
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException ex) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Invalid file ID. Expected a UUID.", 400, value, ex);
        }
    }

    public static int parseLimit(String raw) {
        return parseInt(raw, "limit", 20, 1, 100);
    }

    public static int parseOffset(String raw) {
        return parseInt(raw, "offset", 0, 0, null);
    }

    private static int parseInt(String raw, String field, int defaultValue, int minimum, Integer maximum) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new AppException(
                    ErrorCode.BAD_REQUEST,
                    "Invalid " + field + " parameter. Expected an integer.",
                    400);
        }
        if (value < minimum) {
            throw new AppException(
                    ErrorCode.BAD_REQUEST,
                    "Invalid " + field + " parameter. Must be >= " + minimum + ".",
                    400);
        }
        if (maximum != null && value > maximum) {
            throw new AppException(
                    ErrorCode.BAD_REQUEST,
                    "Invalid " + field + " parameter. Must be <= " + maximum + ".",
                    400);
        }
        return value;
    }
}
