package com.hrmworkforce.backend.modules.leave.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/*
 Loại nghỉ (docs/policies/leave.md mục 1). Mã cố định (ANNUAL, PERSONAL_PAID, SICK, UNPAID), seed trong migration;
 giao diện dịch tên theo mã.
 */
@Getter
@Setter
@Entity
@Table(name = "leave_types")
public class LeaveType {

    public static final String ANNUAL = "ANNUAL";

    @Id
    @Column(name = "code", length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "paid", nullable = false)
    private boolean paid;

    @Column(name = "deducts_balance", nullable = false)
    private boolean deductsBalance;

    @Column(name = "notice_required", nullable = false)
    private boolean noticeRequired;

    @Column(name = "backdate_allowed", nullable = false)
    private boolean backdateAllowed;

    @Column(name = "max_days_per_request")
    private BigDecimal maxDaysPerRequest;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active;
}
