package com.hrmworkforce.backend.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * Danh mục mã lỗi dùng chung cho toàn hệ thống.
 * Mỗi phase/module bổ sung mã lỗi mới vào đây, gom theo nhóm.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // ===== Common =====
    VALIDATION_ERROR("VALIDATION_ERROR", HttpStatus.BAD_REQUEST, "Invalid request data"),
    MALFORMED_REQUEST("MALFORMED_REQUEST", HttpStatus.BAD_REQUEST, "Malformed request body"),
    UNAUTHORIZED("UNAUTHORIZED", HttpStatus.UNAUTHORIZED, "Authentication required or session has expired"),
    FORBIDDEN("FORBIDDEN", HttpStatus.FORBIDDEN, "You do not have permission to perform this action"),
    RESOURCE_NOT_FOUND("RESOURCE_NOT_FOUND", HttpStatus.NOT_FOUND, "Resource not found"),
    METHOD_NOT_ALLOWED("METHOD_NOT_ALLOWED", HttpStatus.METHOD_NOT_ALLOWED, "HTTP method not supported"),
    CONFLICT("CONFLICT", HttpStatus.CONFLICT, "Data conflict"),
    INTERNAL_ERROR("INTERNAL_ERROR", HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred, please try again later"),

    // ===== Auth =====
    TOKEN_EXPIRED("TOKEN_EXPIRED", HttpStatus.UNAUTHORIZED, "Access token has expired"),
    INVALID_TOKEN("INVALID_TOKEN", HttpStatus.UNAUTHORIZED, "Access token is invalid"),

    // ===== User =====
    WEAK_PASSWORD("WEAK_PASSWORD", HttpStatus.BAD_REQUEST,
            "Password must be 8-72 characters and contain at least one letter and one digit");

    private final String code;
    private final HttpStatus httpStatus;
    private final String defaultMessage;
}
