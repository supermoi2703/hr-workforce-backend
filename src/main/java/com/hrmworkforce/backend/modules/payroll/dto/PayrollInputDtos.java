package com.hrmworkforce.backend.modules.payroll.dto;

import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/*
 DTO khoản nhập lương. month và adjustSourceMonth là chuỗi yyyy-MM. Giá trị và lý do do PayrollInputService kiểm
 (REASON_REQUIRED, VALIDATION_ERROR), DTO không lặp các ngưỡng đó.
 */
public final class PayrollInputDtos {

    private PayrollInputDtos() {
    }

    public record CreateRequest(UUID employeeId, PayrollInputCode code, BigDecimal amount, BigDecimal quantity,
                                String adjustSourceMonth, String reason) {
    }

    public record UpdateRequest(BigDecimal amount, BigDecimal quantity, String adjustSourceMonth, String reason) {
    }

    public record DeleteRequest(String reason) {
    }

    // current false: dòng đã bị thay (supersededBy) hoặc xóa mềm (deletedAt).
    public record InputView(UUID id, String month, UUID employeeId, PayrollInputCode code, BigDecimal amount,
                            BigDecimal quantity, String adjustSourceMonth, String reason, boolean current,
                            UUID supersededBy, Instant createdAt, UUID createdBy, Instant deletedAt, UUID deletedBy,
                            String deleteReason, String employeeCode, String fullName, String createdByName) {
    }
}
