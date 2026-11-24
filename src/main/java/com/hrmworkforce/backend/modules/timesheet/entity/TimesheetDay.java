package com.hrmworkforce.backend.modules.timesheet.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcType;
import org.hibernate.type.descriptor.jdbc.LocalTimeJdbcType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/*
 Kết quả công một ngày. TimesheetService ghi bằng upsert (tính lại được cho tới khi khóa kỳ ở việc 2.6); entity này để
 các phần sau (chốt công, lương) đọc.
 */
@Getter
@Setter
@Entity
@Table(name = "timesheet_days")
public class TimesheetDay extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "office_id")
    private UUID officeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_type", nullable = false, length = 20)
    private DayType dayType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TimesheetStatus status;

    // Giờ trong ngày đọc/ghi thẳng, không đổi múi giờ (hibernate.jdbc.time_zone = UTC sẽ làm lệch 7 tiếng).
    @JdbcType(LocalTimeJdbcType.class)
    @Column(name = "scheduled_start")
    private LocalTime scheduledStart;

    @JdbcType(LocalTimeJdbcType.class)
    @Column(name = "scheduled_end")
    private LocalTime scheduledEnd;

    @Column(name = "first_in")
    private Instant firstIn;

    @Column(name = "last_out")
    private Instant lastOut;

    @Column(name = "late_minutes", nullable = false)
    private int lateMinutes;

    @Column(name = "early_minutes", nullable = false)
    private int earlyMinutes;

    @Column(name = "worked_minutes", nullable = false)
    private int workedMinutes;

    // null = chờ HR quyết (ngày MISSING_OUT chưa quyết).
    @Column(name = "paid_units", precision = 2, scale = 1)
    private BigDecimal paidUnits;

    // Nguồn của paid_units: SCAN, EXPLANATION, HR_DECISION, HR_ADJUST, INCIDENT.
    @Column(name = "paid_units_source", nullable = false, length = 20)
    private String paidUnitsSource = "SCAN";

    @Column(name = "current_adjustment_id")
    private UUID currentAdjustmentId;

    @Column(name = "decision_id")
    private UUID decisionId;

    @Column(name = "incident_id")
    private UUID incidentId;

    // HR cần xem lại: quyết định / sửa công đang thắng đơn nghỉ hoặc WFH duyệt sau, sự cố đã cứu ngày (Q9).
    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;

    // Buổi nghỉ đã duyệt của ngày và loại nghỉ (null nếu không có đơn nghỉ).
    @Enumerated(EnumType.STRING)
    @Column(name = "leave_part", length = 10)
    private LeavePart leavePart;

    @Column(name = "leave_type_code", length = 30)
    private String leaveTypeCode;

    // Buổi WFH đã duyệt của ngày (null nếu không có đơn WFH).
    @Enumerated(EnumType.STRING)
    @Column(name = "remote_part", length = 10)
    private LeavePart remotePart;

    // Có chấm cá nhân mà không có đơn WFH đã duyệt: HR cần rà soát.
    @Column(name = "outside_office", nullable = false)
    private boolean outsideOffice;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;
}
