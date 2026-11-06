package com.hrmworkforce.backend.modules.leave.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.enums.RemoteWorkReason;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Đơn làm từ xa (yêu cầu duyệt WFH): mỗi đơn một ngày làm việc. Trạng thái dùng chung với đơn nghỉ.
 Hủy đơn đã duyệt là yêu cầu WFH_CANCEL cùng id đơn; cancelStatus giữ trạng thái của yêu cầu hủy gần nhất.
 */
@Getter
@Setter
@Entity
@Table(name = "remote_work_requests")
public class RemoteWorkRequest extends BaseEntity {

    private static final BigDecimal HALF = new BigDecimal("0.5");

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "part", nullable = false, length = 10)
    private LeavePart part;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", nullable = false, length = 30)
    private RemoteWorkReason reason;

    @Column(name = "detail", nullable = false, length = 300)
    private String detail;

    @Column(name = "short_notice", nullable = false)
    private boolean shortNotice;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LeaveRequestStatus status;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_status", length = 20)
    private ApprovalStatus cancelStatus;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    // Số ngày tính vào giới hạn: cả ngày = 1, một buổi = 0,5.
    public BigDecimal days() {
        return part == LeavePart.FULL_DAY ? BigDecimal.ONE : HALF;
    }
}
