package com.hrmworkforce.backend.common.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.hrmworkforce.backend.common.exception.ErrorCode;

import java.time.Instant;
import java.util.List;

/**
 * Khung response thống nhất cho mọi API (thành công lẫn lỗi).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        String code,
        String message,
        T data,
        List<FieldErrorResponse> errors,
        Instant timestamp
) {

    private static final String OK_CODE = "OK";
    private static final String OK_MESSAGE = "Success";

    public static <T> ApiResponse<T> ok(T data) {
        return ok(data, OK_MESSAGE);
    }

    public static <T> ApiResponse<T> ok(T data, String message) {
        return new ApiResponse<>(true, OK_CODE, message, data, null, Instant.now());
    }

    public static <T> ApiResponse<T> error(ErrorCode errorCode) {
        return error(errorCode, errorCode.getDefaultMessage(), null);
    }

    public static <T> ApiResponse<T> error(ErrorCode errorCode, String message) {
        return error(errorCode, message, null);
    }

    public static <T> ApiResponse<T> error(ErrorCode errorCode, String message, List<FieldErrorResponse> errors) {
        return new ApiResponse<>(false, errorCode.getCode(), message, null, errors, Instant.now());
    }
}
