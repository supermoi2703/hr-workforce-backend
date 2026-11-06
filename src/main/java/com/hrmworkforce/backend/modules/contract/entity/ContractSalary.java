package com.hrmworkforce.backend.modules.contract.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Một mức lương của hợp đồng, áp dụng từ effectiveFrom tới mức kế tiếp. Mức đã có hiệu lực là bất biến: sai thì thêm
 * mức mới (cùng ngày thì mức tạo sau thắng, xem SalaryTimeline). Số tiền là đồng Việt Nam, không log, không ghi audit.
 */
@Getter
@Setter
@Entity
@Table(name = "contract_salaries")
public class ContractSalary extends BaseEntity {

    @Column(name = "contract_id", nullable = false)
    private UUID contractId;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "base_salary", nullable = false)
    private BigDecimal baseSalary;

    @Column(name = "lunch_allowance", nullable = false)
    private BigDecimal lunchAllowance;

    @Column(name = "other_allowance", nullable = false)
    private BigDecimal otherAllowance;

    @Column(name = "insurance_salary", nullable = false)
    private BigDecimal insuranceSalary;

    @Column(name = "reason", length = 500)
    private String reason;
}
