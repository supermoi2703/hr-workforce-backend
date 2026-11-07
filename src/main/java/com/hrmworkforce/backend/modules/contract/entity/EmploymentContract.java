package com.hrmworkforce.backend.modules.contract.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/** Hợp đồng lao động. Hợp đồng của một người không chồng lấn (ContractAdminService kiểm tra trong khóa). */
@Getter
@Setter
@Entity
@Table(name = "employment_contracts")
public class EmploymentContract extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "contract_number", nullable = false, length = 50)
    private String contractNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private ContractType type;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    /** Ngày cuối, tính cả ngày đó; null = không thời hạn. */
    @Column(name = "end_date")
    private LocalDate endDate;

    /** employees.employment_type đã theo hợp đồng này chưa. */
    @Column(name = "employment_synced", nullable = false)
    private boolean employmentSynced;
}
