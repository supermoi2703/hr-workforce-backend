package com.hrmworkforce.backend.modules.employee.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Thông tin nhạy cảm của nhân viên (1-1 với employees, khóa chính = employee_id). Chỉ HR (employee:sensitive) và chính
 * nhân viên xem. Không đưa vào EmployeeSummary / log; audit chỉ ghi tên trường đổi.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "employee_sensitive_info")
@EntityListeners(AuditingEntityListener.class)
public class EmployeeSensitiveInfo {

    @Id
    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "national_id", length = 12)
    private String nationalId;

    @Column(name = "national_id_issued_on")
    private LocalDate nationalIdIssuedOn;

    @Column(name = "national_id_issued_place", length = 150)
    private String nationalIdIssuedPlace;

    @Column(name = "tax_code", length = 13)
    private String taxCode;

    @Column(name = "social_insurance_no", length = 10)
    private String socialInsuranceNo;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "bank_account_no", length = 30)
    private String bankAccountNo;

    @Column(name = "bank_account_holder", length = 150)
    private String bankAccountHolder;

    @Column(name = "tax_dependents", nullable = false)
    private int taxDependents;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @CreatedBy
    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @LastModifiedBy
    @Column(name = "updated_by")
    private UUID updatedBy;

    /** null = chưa lưu (Spring Data dùng để biết là bản ghi mới, vì khóa chính tự gán). */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public EmployeeSensitiveInfo(UUID employeeId) {
        this.employeeId = employeeId;
    }
}
