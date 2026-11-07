package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.ApiResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Hai người ghi cùng lúc mà lọt qua kiểm tra version: trả 409 thay vì 500 để giao diện tải lại.
@RestControllerAdvice(basePackages = {"com.hrmworkforce.backend.modules.project.controller",
        "com.hrmworkforce.backend.modules.worklog.controller"})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ProjectExceptionAdvice {

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleStale(ObjectOptimisticLockingFailureException ex) {
        return ResponseEntity.status(ErrorCode.STALE_VERSION.getHttpStatus()).body(ApiResponse.error(ErrorCode.STALE_VERSION));
    }
}
