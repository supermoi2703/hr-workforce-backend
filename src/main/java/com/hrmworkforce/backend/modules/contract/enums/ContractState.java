package com.hrmworkforce.backend.modules.contract.enums;

import java.time.LocalDate;

/** Trạng thái hợp đồng tại một ngày, suy ra từ ngày bắt đầu / kết thúc, không lưu. */
public enum ContractState {
    /** Chưa tới ngày bắt đầu: còn sửa / xóa được. */
    UPCOMING,
    ACTIVE,
    ENDED;

    public static ContractState of(LocalDate startDate, LocalDate endDate, LocalDate today) {
        if (startDate.isAfter(today)) {
            return UPCOMING;
        }
        return endDate != null && endDate.isBefore(today) ? ENDED : ACTIVE;
    }
}
