package com.hrmworkforce.backend.modules.timesheet.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Kỳ công của một tháng (bảng timesheet_periods, V20261119_1). Dòng được tạo lười và đổi trạng thái bằng SQL trong
 TimesheetPeriodGuard / TimesheetPeriodService (khóa dòng for share / for update); entity này dùng để đọc danh sách.
 */
@Getter
@Setter
@Entity
@Table(name = "timesheet_periods")
public class TimesheetPeriod extends BaseEntity {

    @Column(name = "period_month", nullable = false, updatable = false)
    private LocalDate periodMonth;

    @Column(name = "start_date", nullable = false, updatable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false, updatable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private PeriodStatus status = PeriodStatus.OPEN;

    @Column(name = "closing_started_at")
    private Instant closingStartedAt;

    @Column(name = "closing_started_by")
    private UUID closingStartedBy;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "locked_by")
    private UUID lockedBy;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "lock_summary", columnDefinition = "jsonb")
    private String lockSummary;
}
