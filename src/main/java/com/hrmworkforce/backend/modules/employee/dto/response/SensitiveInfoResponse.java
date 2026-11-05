package com.hrmworkforce.backend.modules.employee.dto.response;

import java.time.LocalDate;
import java.util.UUID;

/** @param version null nếu hồ sơ chưa có thông tin nhạy cảm (các trường còn lại trống, taxDependents = 0) */
public record SensitiveInfoResponse(
        UUID employeeId,
        String nationalId,
        LocalDate nationalIdIssuedOn,
        String nationalIdIssuedPlace,
        String taxCode,
        String socialInsuranceNo,
        String bankName,
        String bankAccountNo,
        String bankAccountHolder,
        int taxDependents,
        Long version
) {
}
