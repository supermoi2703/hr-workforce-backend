package com.hrmworkforce.backend.modules.contract.dto;

import com.hrmworkforce.backend.modules.contract.enums.ContractType;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Mức lương áp dụng tại một ngày (payroll.md mục 2).
 *
 * @param lunchAllowance tiền ăn trưa, không tính thuế trong hạn mức
 * @param otherAllowance phụ cấp cố định khác, chịu thuế
 */
public record SalaryTerms(
        BigDecimal baseSalary,
        BigDecimal lunchAllowance,
        BigDecimal otherAllowance,
        BigDecimal insuranceSalary,
        UUID contractId,
        ContractType contractType
) {
}
