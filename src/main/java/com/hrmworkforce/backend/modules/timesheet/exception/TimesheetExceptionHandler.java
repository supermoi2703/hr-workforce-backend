package com.hrmworkforce.backend.modules.timesheet.exception;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.Blocker;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/*
 Trả 409 LOCK_BLOCKED_MISSING_OUT kèm danh sách ngày chặn trong data (GlobalExceptionHandler chỉ trả lỗi không có
 data). Ưu tiên cao hơn GlobalExceptionHandler; chỉ bắt đúng LockBlockedException.
 */
@RestControllerAdvice(basePackages = "com.hrmworkforce.backend.modules.timesheet")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TimesheetExceptionHandler {

    @ExceptionHandler(LockBlockedException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleLockBlocked(LockBlockedException ex) {
        List<Blocker> blockers = ex.getBlockers();
        Map<String, Object> data = Map.of("blockers", blockers, "total", ex.getTotal());
        return ResponseEntity.status(ex.getErrorCode().getHttpStatus()).body(new ApiResponse<>(false,
                ex.getErrorCode().getCode(), ex.getMessage(), data, null, Instant.now()));
    }
}
