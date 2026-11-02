package com.hrmworkforce.backend.modules.leave.enums;

// Loại bút toán sổ phép năm. Dấu của days: cộng dương, trừ / tạm giữ âm.
public enum BalanceEntryKind {
    // Cộng phép đầu tháng.
    ACCRUAL,
    // Tạm giữ khi gửi đơn (âm).
    HOLD,
    // Trả phần tạm giữ khi đơn kết thúc (duyệt, từ chối, rút).
    RELEASE,
    // Trừ chính thức khi đơn được duyệt (âm).
    DEDUCT,
    // Hoàn lại khi đơn đã duyệt được hủy.
    REFUND,
    // HR cộng / trừ tay, có ghi chú (phép thâm niên, chuyển phép tồn...).
    ADJUSTMENT
}
