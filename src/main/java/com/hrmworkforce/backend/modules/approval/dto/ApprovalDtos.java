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

    /** Một dòng ở danh sách (inbox / của tôi / tất cả) — cũng là kết quả trả cho module gốc. */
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
            UUID requesterEmployeeId,
            Instant submittedAt,
            Instant completedAt
    ) {
    }

    public record ApproverResponse(
            UUID userId,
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

    /** @param actorUserId null = hệ thống (vd đẩy lên cấp trên) */
    public record HistoryResponse(
            HistoryAction action,
            Integer stepNo,
            UUID actorUserId,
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
