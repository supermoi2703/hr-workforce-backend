package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.timesheet.entity.AttendanceExplanation;
import com.hrmworkforce.backend.modules.timesheet.enums.ExplanationStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 DTO giải trình công (đặc tả TS-33, TS-34, TS-39, TS-64).
 */
public final class AttendanceExplanationDtos {

    private AttendanceExplanationDtos() {
    }

    /*
     Giờ khai: ít nhất một trong hai, ra phải sau vào, cả hai phải rơi vào đúng ngày công (múi giờ văn phòng).
     attachmentFileId: file minh chứng đã tải lên (của chính người gửi), tùy chọn.
     */
    public record SubmitRequest(@NotNull LocalDate workDate, Instant claimedIn, Instant claimedOut,
                                @NotBlank @Size(max = 1000) String reason, UUID attachmentFileId) {
    }

    // Lý do duyệt / từ chối của HR (bắt buộc).
    public record HrDecisionRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    /*
     route: HR (ngày MISSING_OUT, HR xử lý) hoặc APPROVAL (quản lý trực tiếp qua ApprovalService).
     decisionNote: lý do từ chối / ghi chú duyệt / lý do hủy mới nhất (lấy từ vết); employeeName chỉ có ở hàng chờ HR.
     */
    public record ExplanationResponse(UUID id, UUID employeeId, String employeeName, LocalDate workDate,
                                      Instant claimedIn, Instant claimedOut, String reason, UUID attachmentFileId,
                                      ExplanationStatus status, String route, UUID approvalRequestId,
                                      String appliedAs, String decisionNote, Instant createdAt) {

        public static ExplanationResponse of(AttendanceExplanation e, String employeeName, String decisionNote) {
            return new ExplanationResponse(e.getId(), e.getEmployeeId(), employeeName, e.getWorkDate(),
                    e.getClaimedIn(), e.getClaimedOut(), e.getReason(), e.getAttachmentFileId(), e.getStatus(),
                    e.getApprovalRequestId() == null ? "HR" : "APPROVAL", e.getApprovalRequestId(), e.getAppliedAs(),
                    decisionNote, e.getCreatedAt());
        }
    }
}
