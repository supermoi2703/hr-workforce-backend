package com.hrmworkforce.backend.modules.attendance.enums;

public enum PunchSource {

    // Máy chấm công đặt ở văn phòng (trang /kiosk), nhận diện 1:N.
    KIOSK,

    // Nhân viên tự chấm trên máy của mình (đã đăng nhập), so khớp 1:1 với khuôn mặt của chính mình.
    WEB
}
