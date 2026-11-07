package com.hrmworkforce.backend.modules.contract.dto;

import com.hrmworkforce.backend.modules.contract.enums.ContractType;

import java.time.LocalDate;
import java.util.UUID;

/** Thông tin hợp đồng trả cho module khác qua ContractQueryService. Cố ý không có số tiền. */
public record ContractSummary(
        UUID id,
        UUID employeeId,
        String contractNumber,
        ContractType type,
        LocalDate startDate,
        LocalDate endDate
) {
}
