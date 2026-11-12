package com.hrmworkforce.backend.modules.transfer.enums;

import java.util.EnumSet;
import java.util.Set;

/** Trạng thái điều chuyển (khớp ck_employee_transfers_status). */
public enum TransferStatus {
    /** Đang chờ duyệt. */
    PENDING,
    /** Đã duyệt, chờ tới ngày hiệu lực (job hằng ngày đổi hồ sơ). */
    APPROVED,
    /** Hồ sơ đã đổi. Dòng này là lịch sử công tác, giữ vĩnh viễn. */
    APPLIED,
    REJECTED,
    WITHDRAWN,
    /** Hủy sau khi duyệt: HR hủy, nhân viên nghỉ việc, hoặc đơn vị đích không còn dùng tới ngày hiệu lực. */
    CANCELLED;

    /** Đề xuất còn chạy: mỗi nhân viên chỉ có một. */
    public static final Set<TransferStatus> OPEN = EnumSet.of(PENDING, APPROVED);
}
