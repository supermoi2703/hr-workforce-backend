package com.hrmworkforce.backend.modules.leave.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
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
 Đơn nghỉ (yêu cầu duyệt LEAVE). Nửa ngày chỉ cho đơn một ngày. days = số ngày làm việc thực trong khoảng
 (bỏ thứ Bảy, Chủ nhật, ngày lễ của văn phòng), nửa ngày = 0,5.
 Hủy đơn đã duyệt là yêu cầu LEAVE_CANCEL cùng id đơn; cancelStatus giữ trạng thái của yêu cầu hủy gần nhất.
 */
@Getter
@Setter
@Entity
@Table(name = "leave_requests")
public class LeaveRequest extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "leave_type_code", nullable = false, length = 30)
    private String leaveTypeCode;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "part", nullable = false, length = 10)
    private LeavePart part;

    @Column(name = "days", nullable = false)
    private BigDecimal days;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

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

    public boolean covers(LocalDate day) {
        return !day.isBefore(startDate) && !day.isAfter(endDate);
    }
}
