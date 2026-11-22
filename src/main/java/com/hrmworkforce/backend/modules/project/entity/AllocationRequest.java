package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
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

/**
 * Đề xuất phân bổ (3.4): "từ ngày A đến ngày B, nhân viên dành X% cho dự án". Duyệt xong thì phân bổ của người đó ở dự án
 * trong khoảng ấy bằng đúng X%; ngoài khoảng giữ nguyên. Luật: README module mục 8.
 */
@Getter
@Setter
@Entity
@Table(name = "allocation_requests")
public class AllocationRequest extends BaseEntity {

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    /** Người được phân bổ, {@code employees.id}. */
    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    /** % của đề xuất cũ (trước workload bước 3); đề xuất mới để null, không ai đọc. */
    @Column(name = "percent", updatable = false)
    private Integer percent;

    @Column(name = "from_date", nullable = false, updatable = false)
    private LocalDate fromDate;

    /** Ngày cuối; null = không có ngày kết thúc (dự án chưa có ngày kết thúc). */
    @Column(name = "to_date", updatable = false)
    private LocalDate toDate;

    @Column(name = "note", length = 500, updatable = false)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private AllocationRequestStatus status = AllocationRequestStatus.PENDING;

    /** Người tạo đề xuất; null nếu Admin không có hồ sơ nhân viên. */
    @Column(name = "requested_by_employee_id", updatable = false)
    private UUID requestedByEmployeeId;

    @Column(name = "approval_request_id")
    private UUID approvalRequestId;

    @Column(name = "decided_at")
    private Instant decidedAt;

    public boolean isPending() {
        return status == AllocationRequestStatus.PENDING;
    }

    /** Có ngày chung với [from, to]; {@code to} null = không có ngày kết thúc. */
    public boolean overlaps(LocalDate from, LocalDate to) {
        return (to == null || !fromDate.isAfter(to)) && (toDate == null || !toDate.isBefore(from));
    }
}
