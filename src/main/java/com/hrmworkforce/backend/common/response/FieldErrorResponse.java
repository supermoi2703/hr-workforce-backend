package com.hrmworkforce.backend.common.response;

/**
 * Lỗi validation của một field trong request.
 */
public record FieldErrorResponse(String field, String message) {
}
