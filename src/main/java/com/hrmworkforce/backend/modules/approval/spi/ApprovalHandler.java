package com.hrmworkforce.backend.modules.approval.spi;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;

/**
 * Module nghiệp vụ implement để áp kết quả duyệt vào dữ liệu của mình (trừ phép, ghi phân bổ...).
 * Mỗi {@link ApprovalType} có đúng một handler (thiếu → submit lỗi; trùng → app không khởi động).
 * <p>
 * Các hàm chạy <b>trong cùng transaction</b> với lần duyệt / từ chối / rút: ném exception (vd không đủ phép)
 * thì cả quyết định quay lại, yêu cầu vẫn PENDING và người duyệt nhận lỗi. KHÔNG gửi email / thông báo ở đây —
 * dùng event AFTER_COMMIT ({@code ApprovalCompletedEvent}).
 */
public interface ApprovalHandler {

    ApprovalType type();

    void onApproved(ApprovalOutcome outcome);

    /** Vd trả lại phép đang tạm giữ. */
    default void onRejected(ApprovalOutcome outcome) {
    }

    default void onWithdrawn(ApprovalOutcome outcome) {
    }
}
