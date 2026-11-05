package com.hrmworkforce.backend.modules.approval.dto;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;

import java.util.List;
import java.util.UUID;

/**
 * Lệnh gửi yêu cầu duyệt (module gốc gọi {@code ApprovalService.submit}). Người tạo = người đang đăng nhập.
 *
 * @param refId              id bản ghi ở module gốc
 * @param title              hiện ở hộp việc cần duyệt, vd "Nghỉ phép 3 ngày (02/11 - 04/11)"
 * @param summary            không bắt buộc; vd lý do
 * @param steps              theo thứ tự duyệt, ít nhất một bước
 * @param watcherEmployeeIds người theo dõi (nhận thông báo, xem được, không duyệt), vd PM
 * @param subjectEmployeeId  người được đề xuất (vd nhân viên được phân bổ / điều chuyển); null = người tạo. Người duyệt
 *                           và chuỗi đẩy lên tính theo người này; người này không bao giờ duyệt đơn về chính mình và
 *                           KHÔNG tự động xem được đơn (muốn thì truyền vào watcherEmployeeIds)
 */
public record SubmitApproval(
        ApprovalType type,
        UUID refId,
        String title,
        String summary,
        List<StepSpec> steps,
        List<UUID> watcherEmployeeIds,
        UUID subjectEmployeeId
) {

    public SubmitApproval {
        steps = steps == null ? List.of() : List.copyOf(steps);
        watcherEmployeeIds = watcherEmployeeIds == null ? List.of() : List.copyOf(watcherEmployeeIds);
    }

    /** Đơn của chính người tạo (đơn nghỉ, đổi giờ...). */
    public SubmitApproval(ApprovalType type, UUID refId, String title, String summary, List<StepSpec> steps,
                          List<UUID> watcherEmployeeIds) {
        this(type, refId, title, summary, steps, watcherEmployeeIds, null);
    }
}
