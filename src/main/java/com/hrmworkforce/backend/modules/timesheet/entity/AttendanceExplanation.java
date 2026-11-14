package com.hrmworkforce.backend.modules.timesheet.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.timesheet.enums.ExplanationStatus;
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
 Giải trình công của nhân viên cho một ngày (bảng attendance_explanations, V20261116_1). approvalRequestId null nghĩa
 là ngày MISSING_OUT, đi đường HR (không qua ApprovalService). Duyệt xong (APPROVED, current, chưa bị thay) thì
 DayOverrideSource lấy giờ khai làm nguồn EXPLANATION khi tính lại ngày công.
 */
@Getter
@Setter
@Entity
@Table(name = "attendance_explanations")
public class AttendanceExplanation extends BaseEntity {

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "work_date", nullable = false, updatable = false)
    private LocalDate workDate;

    @Column(name = "claimed_in")
    private Instant claimedIn;

    @Column(name = "claimed_out")
    private Instant claimedOut;

    @Column(name = "reason", nullable = false, length = 1000)
    private String reason;

    @Column(name = "attachment_file_id")
    private UUID attachmentFileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExplanationStatus status;

    @Column(name = "approval_request_id")
    private UUID approvalRequestId;

    // Cách đã áp vào ngày công: RECOMPUTED (null nếu chưa áp).
    @Column(name = "applied_as", length = 20)
    private String appliedAs;

    @Column(name = "is_current", nullable = false)
    private boolean current = true;

    @Column(name = "superseded_by")
    private UUID supersededBy;
}
