package com.hrmworkforce.backend.modules.approval.repository;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalRequest;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStep;
import com.hrmworkforce.backend.modules.approval.entity.ApprovalStepApprover;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.Set;
import java.util.UUID;

/** Điều kiện lọc danh sách yêu cầu. Tham số null = không lọc (trả null để bỏ qua khi ghép). */
public final class ApprovalSpecifications {

    private ApprovalSpecifications() {
    }

    public static Specification<ApprovalRequest> type(ApprovalType type) {
        return type == null ? null : (root, query, cb) -> cb.equal(root.get("type"), type);
    }

    public static Specification<ApprovalRequest> status(ApprovalStatus status) {
        return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<ApprovalRequest> officeId(UUID officeId) {
        return officeId == null ? null : (root, query, cb) -> cb.equal(root.get("officeId"), officeId);
    }

    /**
     * Đơn do những nhân viên này tạo HOẶC về những nhân viên này (lọc theo phạm vi dữ liệu); đơn của tài khoản không có
     * hồ sơ (và không về ai) bị loại.
     */
    public static Specification<ApprovalRequest> requesterOrSubjectIn(Set<UUID> employeeIds) {
        return (root, query, cb) -> cb.or(root.get("requesterEmployeeId").in(employeeIds),
                root.get("subjectEmployeeId").in(employeeIds));
    }

    public static Specification<ApprovalRequest> requester(UUID userId) {
        return (root, query, cb) -> cb.equal(root.get("requesterUserId"), userId);
    }

    /** Hộp việc cần duyệt: yêu cầu đang chờ mà người này còn PENDING ở bước HIỆN TẠI. */
    public static Specification<ApprovalRequest> awaitingDecisionOf(UUID userId) {
        return (root, query, cb) -> {
            Subquery<UUID> sub = query.subquery(UUID.class);
            Root<ApprovalStepApprover> approver = sub.from(ApprovalStepApprover.class);
            Join<ApprovalStepApprover, ApprovalStep> step = approver.join("step");
            sub.select(approver.get("id")).where(
                    cb.equal(step.get("request"), root),
                    cb.equal(step.get("stepNo"), root.get("currentStepNo")),
                    cb.equal(approver.get("approverUserId"), userId),
                    cb.equal(approver.get("decision"), ApproverDecision.PENDING));
            return cb.and(cb.equal(root.get("status"), ApprovalStatus.PENDING), cb.exists(sub));
        };
    }
}
