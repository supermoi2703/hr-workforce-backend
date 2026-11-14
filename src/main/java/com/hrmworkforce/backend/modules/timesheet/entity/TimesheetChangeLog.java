package com.hrmworkforce.backend.modules.timesheet.entity;

import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Một dòng vết thay đổi bảng công (TS-42, bảng timesheet_change_log). Chỉ thêm: @Immutable, không setter, không
 updated_* / version. Dòng mới chỉ do TimesheetChangeLogService tạo.
 */
@Getter
@Entity
@Immutable
@Table(name = "timesheet_change_log")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TimesheetChangeLog {

    // Tên khớp ck_timesheet_change_log_action.
    public enum Action {
        EXPLAIN_SUBMIT, EXPLAIN_APPROVED, EXPLAIN_REJECTED, EXPLAIN_WITHDRAWN,
        DECISION_SET, DECISION_CHANGED,
        INCIDENT_CREATE, INCIDENT_CANCEL,
        MANUAL_ADJUST, ADJUST_NEXT_PERIOD, LATE_CHANGE_RECORDED
    }

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "work_date", nullable = false, updatable = false)
    private LocalDate workDate;

    @Column(name = "office_id", updatable = false)
    private UUID officeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 30, updatable = false)
    private Action action;

    // null = hệ thống / job.
    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    // JSON object: status, paid_units, first_in, last_out, late_minutes trước và sau (đọc jsonb ra chuỗi).
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_json", columnDefinition = "jsonb", updatable = false)
    private String beforeJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_json", columnDefinition = "jsonb", updatable = false)
    private String afterJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "time_source_before", length = 20, updatable = false)
    private PaidUnitsSource timeSourceBefore;

    @Enumerated(EnumType.STRING)
    @Column(name = "time_source_after", length = 20, updatable = false)
    private PaidUnitsSource timeSourceAfter;

    @Column(name = "reason", length = 1000, updatable = false)
    private String reason;

    // Trỏ dòng nguồn (giải trình, quyết định, sự cố, sửa công, đơn duyệt); không có FK.
    @Column(name = "ref_type", length = 40, updatable = false)
    private String refType;

    @Column(name = "ref_id", updatable = false)
    private UUID refId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public TimesheetChangeLog(UUID employeeId, LocalDate workDate, UUID officeId, Action action, UUID actorUserId,
                              String beforeJson, String afterJson, PaidUnitsSource timeSourceBefore,
                              PaidUnitsSource timeSourceAfter, String reason, String refType, UUID refId,
                              Instant createdAt) {
        this.employeeId = employeeId;
        this.workDate = workDate;
        this.officeId = officeId;
        this.action = action;
        this.actorUserId = actorUserId;
        this.beforeJson = beforeJson;
        this.afterJson = afterJson;
        this.timeSourceBefore = timeSourceBefore;
        this.timeSourceAfter = timeSourceAfter;
        this.reason = reason;
        this.refType = refType;
        this.refId = refId;
        this.createdAt = createdAt;
    }
}
