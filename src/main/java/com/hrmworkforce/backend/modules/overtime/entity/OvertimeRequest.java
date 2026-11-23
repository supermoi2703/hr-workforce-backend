package com.hrmworkforce.backend.modules.overtime.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeCloseReason;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeKind;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.enums.PunchIssue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Phiếu làm thêm giờ (ot-kpi.md mục 1.1). Khung giờ là thời điểm đầy đủ, được qua nửa đêm; cả phiếu tính cho work_date.
 Phút trả (thường / đêm), loại ngày và vấn đề lần chấm do OvertimeSettlementService ghi.
 */
@Getter
@Setter
@Entity
@Table(name = "overtime_requests")
public class OvertimeRequest extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "project_id")
    private UUID projectId;

    @Column(name = "task_id")
    private UUID taskId;

    @Column(name = "task_key", length = 24)
    private String taskKey;

    @Column(name = "task_title", length = 300)
    private String taskTitle;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private OvertimeKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private OvertimeStatus status;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "requested_by_employee_id", nullable = false)
    private UUID requestedByEmployeeId;

    @Column(name = "approval_request_id")
    private UUID approvalRequestId;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "response_note", length = 500)
    private String responseNote;

    @Enumerated(EnumType.STRING)
    @Column(name = "close_reason", length = 20)
    private OvertimeCloseReason closeReason;

    @Column(name = "paid_minutes_normal", nullable = false)
    private int paidMinutesNormal;

    @Column(name = "paid_minutes_night", nullable = false)
    private int paidMinutesNight;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_type", length = 12)
    private DayType dayType;

    @Enumerated(EnumType.STRING)
    @Column(name = "punch_issue", length = 20)
    private PunchIssue punchIssue;

    @Column(name = "settled_at")
    private Instant settledAt;

    // Số phút theo khung đăng ký (dùng cho trần ngày / tháng / năm khi chưa tính giờ thật).
    public int plannedMinutes() {
        return (int) Duration.between(startAt, endAt).toMinutes();
    }

    // Phút dùng cho trần: phiếu đã tính xong lấy giờ thật, còn lại lấy khung đăng ký.
    public int countedMinutes() {
        return status == OvertimeStatus.SETTLED ? paidMinutesNormal + paidMinutesNight : plannedMinutes();
    }

    public boolean overlaps(Instant from, Instant to) {
        return startAt.isBefore(to) && from.isBefore(endAt);
    }
}
