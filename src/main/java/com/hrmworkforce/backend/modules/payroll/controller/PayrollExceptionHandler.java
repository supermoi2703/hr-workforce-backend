package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.ApiResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Lỗi giải mã và lỗi ràng buộc có thể chứa giá trị lương trong thông báo gốc.
@RestControllerAdvice(basePackageClasses = PayrollController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PayrollExceptionHandler {

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable() {
        return response(ErrorCode.MALFORMED_REQUEST);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrity() {
        return response(ErrorCode.CONFLICT);
    }

    private ResponseEntity<ApiResponse<Void>> response(ErrorCode code) {
        return ResponseEntity.status(code.getHttpStatus()).body(ApiResponse.error(code));
    }
}
