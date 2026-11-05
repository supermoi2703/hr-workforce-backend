package com.hrmworkforce.backend.modules.approval.dto;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.enums.ApproverDecision;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.enums.HistoryAction;
import com.hrmworkforce.backend.modules.approval.enums.StepStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTO của bộ máy duyệt (gom một file vì đều nhỏ). */
public final class ApprovalDtos {

    private ApprovalDtos() {
    }

    public record ApproveRequest(@Size(max = 1000) String comment) {
    }

    /** Từ chối bắt buộc có lý do. */
    public record RejectRequest(@NotBlank @Size(max = 1000) String comment) {
    }

    public record WithdrawRequest(@Size(max = 1000) String reason) {
    }

    /**
     * Một dòng ở danh sách (inbox / của tôi / tất cả) — cũng là kết quả trả cho module gốc.
     *
     * @param requesterName     tên hiển thị của tài khoản người tạo; null nếu không tra được
     * @param subjectEmployeeId người được đề xuất (= requesterEmployeeId với đơn của chính người tạo)
     * @param subjectName       họ tên người được đề xuất, chỉ khi khác người tạo (đơn của chính người tạo → null)
     * @param officeId          văn phòng của người được đề xuất lúc gửi
     */
    public record ApprovalSummary(
            UUID id,
            ApprovalType type,
            UUID refId,
            String title,
            String summary,
            ApprovalStatus status,
            Integer currentStepNo,
            String currentStepName,
            UUID requesterUserId,
            String requesterName,
            UUID requesterEmployeeId,
            UUID subjectEmployeeId,
            String subjectName,
            UUID officeId,
            Instant submittedAt,
            Instant completedAt
    ) {
    }

    /** @param displayName tên hiển thị của tài khoản người duyệt; null nếu không tra được */
    public record ApproverResponse(
            UUID userId,
            String displayName,
            UUID employeeId,
            ApproverDecision decision,
            ApproverAssignment assignment,
            String comment,
            Instant decidedAt
    ) {
    }

    public record StepResponse(
            int stepNo,
            String name,
            ApproverRule rule,
            ApprovalMode mode,
            StepStatus status,
            Instant startedAt,
            Instant completedAt,
            List<ApproverResponse> approvers
    ) {
    }

    /**
     * @param actorUserId null = hệ thống (vd đẩy lên cấp trên)
     * @param actorName   tên hiển thị của người thực hiện; null khi là hệ thống hoặc không tra được
     */
    public record HistoryResponse(
            HistoryAction action,
            Integer stepNo,
            UUID actorUserId,
            String actorName,
            String comment,
            Map<String, Object> metadata,
            Instant at
    ) {
    }

    public record ApprovalDetail(
            ApprovalSummary request,
            List<StepResponse> steps,
            List<UUID> watcherUserIds,
            List<HistoryResponse> timeline
    ) {
    }
}
