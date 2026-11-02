package com.hrmworkforce.backend.modules.face.enums;

public enum FaceProfileStatus {

    // Đang dùng để nhận diện.
    ACTIVE,

    // Đã gỡ (nhân viên rút đồng ý, HR xóa): embedding đã bị xóa, chỉ giữ dòng để biết lịch sử.
    REVOKED
}
