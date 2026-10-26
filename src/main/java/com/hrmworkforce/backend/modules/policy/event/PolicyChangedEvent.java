package com.hrmworkforce.backend.modules.policy.event;

/** Giá trị chính sách vừa thay đổi → PolicySettings xóa cache khi transaction kết thúc. */
public record PolicyChangedEvent(String policyKey) {
}
