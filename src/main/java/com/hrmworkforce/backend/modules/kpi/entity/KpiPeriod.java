package com.hrmworkforce.backend.modules.kpi.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Kỳ KPI của cả công ty trong một tháng (ot-kpi.md mục 2.1), trùng kỳ lương. periodMonth là ngày 1 của tháng.
 Người chuyển trạng thái là users.id (HR, hoặc null khi hệ thống tự chuyển).
 */
@Getter
@Setter
@Entity
@Table(name = "kpi_periods")
public class KpiPeriod extends BaseEntity {

    @Column(name = "period_month", nullable = false)
    private LocalDate periodMonth;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private KpiPeriodStatus status;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    @Column(name = "rating_started_at")
    private Instant ratingStartedAt;

    @Column(name = "rating_started_by")
    private UUID ratingStartedBy;

    @Column(name = "review_started_at")
    private Instant reviewStartedAt;

    @Column(name = "review_started_by")
    private UUID reviewStartedBy;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "locked_by")
    private UUID lockedBy;

    @Column(name = "unlocked_at")
    private Instant unlockedAt;

    @Column(name = "unlocked_by")
    private UUID unlockedBy;

    @Column(name = "unlock_reason", length = 500)
    private String unlockReason;

    @Column(name = "computed_at")
    private Instant computedAt;
}
