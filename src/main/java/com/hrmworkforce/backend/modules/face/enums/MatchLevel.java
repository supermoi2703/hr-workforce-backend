package com.hrmworkforce.backend.modules.face.enums;

/*
 Mức khớp theo docs/06 B1. Ngưỡng là tham số face.match_high / face.match_low (PolicySettings).
 */
public enum MatchLevel {

    // >= match_high: chấm công luôn, lưu ảnh.
    HIGH,

    // Giữa hai ngưỡng: kiosk hỏi "Đây có phải bạn không?"; người chấm xác nhận thì mới lưu.
    MEDIUM,

    // < match_low: không nhận diện được, không lưu ảnh.
    LOW
}
